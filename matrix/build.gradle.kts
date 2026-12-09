// The tests that compare the meshers with each other (the port with native Triangle bit for bit, and each binding with
// each native library against the port) and the benchmarks. Not published.
plugins {
    id("triangle.java-conventions")
}

// Benchmark code lives in its own source set (src/bench/java), so `test` does not run it.
val bench: SourceSet = sourceSets.create("bench")

dependencies {
    testImplementation(project(":ports:java8"))
    testImplementation(project(":bindings:jna"))
    testImplementation(project(":bindings:jni"))
    testImplementation(project(":bindings:swig"))
    testImplementation(project(":fixtures"))
    // ExactMatchTest calls the JNA binding's TriangleLibrary directly.
    testImplementation(libs.jna)

    "benchImplementation"(project(":fixtures"))
    "benchRuntimeOnly"(project(":ports:java8"))
    "benchRuntimeOnly"(project(":bindings:jna"))
    "benchRuntimeOnly"(project(":bindings:jni"))
    "benchRuntimeOnly"(project(":bindings:swig"))
    "benchCompileOnly"(libs.jetbrains.annotations)
    // JMH: core annotations/runner on the bench classpath, generator as the
    // annotation processor (emits the BenchmarkList + generated harness classes).
    "benchImplementation"(libs.jmh.core)
    "benchAnnotationProcessor"(libs.jmh.generator.annprocess)
}

// The cells of the test matrix's binding rows: each binding with each backend, in a JVM of its own, since JNI and SWIG
// bind their native methods to the first glue DLL the JVM loads. BindingCellTest learns its cell from system
// properties: the binding, the backend, and for JNA and FFM the backend's DLL from natives, for JNI and SWIG the
// binding's glue linked to the backend. test leaves BindingCellTest out; check runs every cell, and cellTests runs only
// them. JUnit runs a cell's tests one at a time, as C original needs.
tasks.test {
    useJUnitPlatform { excludeTags("cell") }
}

val cellTests = tasks.register("cellTests") {
    group = "verification"
    description = "Tests each binding with each backend, in a JVM of its own."
}

// The system property that names each binding's library.
val libraryProperties = mapOf(
    "jna" to "triangle.matrix.library", "jni" to "triangle.jni.library", "swig" to "triangle.swig.library",
    "ffm" to "triangle.matrix.library",
)

val java25 = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }

// A classpath of the given configurations' dependencies resolved for Java 25, which takes the Java 25 libraries (the
// FFM binding and the Java 25 port) that a Java 8 classpath can't.
fun java25Classpath(name: String, vararg from: Configuration) = configurations.resolvable(name) {
    extendsFrom(*from)
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(
            TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM),
        )
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 25)
    }
}

// The FFM binding needs Java 25, so its cells run the test classes, which target Java 8, on Java 25, with test's
// dependencies and the binding resolved for Java 25.
val ffmCellDependencies = configurations.dependencyScope("ffmCellDependencies")
dependencies {
    "ffmCellDependencies"(project(":bindings:ffm"))
}
val ffmCellClasspath = java25Classpath(
    "ffmCellClasspath",
    configurations.testImplementation.get(), configurations.testRuntimeOnly.get(), ffmCellDependencies.get(),
)

for (backend in BINDING_BACKENDS) {
    fun resolved(name: String, path: String, usage: String) =
        files(resolveNative("$name${camelCase(backend)}", path, usage, backend)).elements.map { it.single().asFile }

    // JNA and FFM load the backend's DLL; JNI and SWIG load their glue linked to the backend.
    val dll = resolved("natives", ":natives", NATIVES_USAGE).map { it.resolve("triangle-$backend.dll") }
    val libraries = mapOf(
        "jna" to dll,
        "jni" to resolved("jni", ":bindings:jni", GLUE_USAGE),
        "swig" to resolved("swig", ":bindings:swig", GLUE_USAGE),
        "ffm" to dll,
    )
    for ((binding, library) in libraries) {
        val property = libraryProperties.getValue(binding)
        val test = tasks.register<Test>("$binding${camelCase(backend)}Test") {
            group = "verification"
            description = "Tests the $binding binding with $backend."
            testClassesDirs = sourceSets.test.get().output.classesDirs
            classpath = sourceSets.test.get().runtimeClasspath
            if (binding == "ffm") {
                javaLauncher = java25
                classpath = sourceSets.test.get().output + ffmCellClasspath.get()
                jvmArgs("--enable-native-access=ALL-UNNAMED")
            }
            useJUnitPlatform { includeTags("cell") }
            systemProperty("triangle.matrix.binding", binding)
            systemProperty("triangle.matrix.backend", backend)
            inputs.file(library).withPropertyName("library")
            jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-D$property=${library.get().path}") })
        }
        cellTests { dependsOn(test) }
    }
}

tasks.check {
    dependsOn(cellTests)
}

// The Java 25 row of the test matrix: the Java 25 port, called from Java 25 code in src/java25Test/java. Its tests hold
// the port to native Triangle bit for bit on ExactMatchTest's cases, and to the Java 8 port through the mesher API, so
// they see test's classes and dependencies. check runs them; -PexactFilter=<text> runs only the exact cases whose name
// contains the text, as for exactTest.
testing {
    suites {
        register<JvmTestSuite>("java25Test") {
            useJUnitJupiter(libs.versions.junit.jupiter)
            dependencies {
                implementation(project(":ports:java25"))
                implementation(sourceSets.test.get().output)
            }
            targets.all {
                testTask.configure {
                    javaLauncher = java25
                    // JNA, which computes the native meshes, loads native code.
                    jvmArgs("--enable-native-access=ALL-UNNAMED")
                    providers.gradleProperty("exactFilter").orNull?.let { systemProperty("triangle.exact.filter", it) }
                }
            }
        }
    }
}
configurations.named("java25TestImplementation") { extendsFrom(configurations.testImplementation.get()) }
configurations.named("java25TestRuntimeOnly") { extendsFrom(configurations.testRuntimeOnly.get()) }
tasks.named<JavaCompile>("compileJava25TestJava") {
    javaCompiler = javaToolchains.compilerFor { languageVersion = JavaLanguageVersion.of(25) }
    options.release = 25
}

tasks.check {
    dependsOn(testing.suites.named("java25Test"))
}

// Runs only ExactMatchTest, which test runs with the rest: the Java port of Triangle against native Triangle, bit for
// bit. -PexactFilter=<text> runs only the cases whose name contains the text.
tasks.register<Test>("exactTest") {
    group = "verification"
    description = "Compares the Java port of Triangle with native Triangle, bit for bit."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("exact") }
    providers.gradleProperty("exactFilter").orNull?.let { systemProperty("triangle.exact.filter", it) }
}

// The benchmarks' Java 25 runs (bench25 and jmh25) add the Java 25 port to the benchmark classes, which target Java 8,
// and run them on Java 25, with their dependencies resolved for Java 25.
val bench25Dependencies = configurations.dependencyScope("bench25Dependencies")
dependencies {
    "bench25Dependencies"(project(":ports:java25"))
}
val bench25Classpath = java25Classpath(
    "bench25Classpath",
    configurations["benchImplementation"], configurations["benchRuntimeOnly"], bench25Dependencies.get(),
)

// Runs a task on Java 25 with the Java 25 port.
fun JavaExec.onJava25() {
    javaLauncher = java25
    classpath = bench.output + bench25Classpath.get()
    // The native bindings load native code.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

// A directory of .poly files given in --args is relative to the root of the repository.
tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "Runs the mesher micro-benchmark (Java vs JNA)."
    mainClass = "com.example.placeholder.triangle.bench.MesherBenchmark"
    classpath = bench.runtimeClasspath
    workingDir = rootDir
}

// bench on Java 25, which adds the Java 25 port's column; takes the same --args.
tasks.register<JavaExec>("bench25") {
    group = "verification"
    description = "Runs the mesher micro-benchmark on Java 25 (Java 8 port, Java 25 port, and JNA)."
    mainClass = "com.example.placeholder.triangle.bench.MesherBenchmark"
    onJava25()
    workingDir = rootDir
}

// Profiles the pure-Java mesher under Java Flight Recorder on the Java 8
// toolchain: loops one scenario (no native runs, no harness noise) and dumps
// matrix/build/jfr/<scenario>.jfr on exit. E.g.:
//   ./gradlew profile --args="ref-rings-q33 30"
// Inspect with a modern JDK's `jfr` tool (`jfr view hot-methods <file>`).
tasks.register<JavaExec>("profile") {
    group = "verification"
    description = "Runs the java-mesher profiling loop under JFR (Java 8)."
    mainClass = "com.example.placeholder.triangle.bench.ProfileDriver"
    classpath = bench.runtimeClasspath
    val jfrDir = layout.buildDirectory.dir("jfr")
    doFirst {
        val scenario = args?.firstOrNull() ?: "ref-rings-q33"
        jfrDir.get().asFile.mkdirs()
        jvmArgs(
            // Without this, samples in compiled code go to the nearest safepoint, not the line that ran.
            "-XX:+UnlockDiagnosticVMOptions",
            "-XX:+DebugNonSafepoints",
            "-XX:FlightRecorderOptions=stackdepth=128",
            "-XX:StartFlightRecording=settings=profile,dumponexit=true," +
                "filename=build/jfr/$scenario.jfr"
        )
    }
}

// Statistically rigorous benchmarks via JMH (proper warmup, forks, variance).
// The forked measurement JVM inherits the task's launcher and JVM arguments, so
// jmh measures on the Java 8 toolchain, like the shipped artifact and the `bench`
// task above, and leaves out the Java 25 port; jmh25 measures on Java 25, the
// Java 25 port included. Pass JMH args through, e.g.:
//   ./gradlew jmh --args="qual -f 1 -prof gc"
// Besides the console output, the results are written as JSON to matrix/build/<task>.json.
fun JavaExec.jmh(vararg options: String) {
    group = "verification"
    mainClass = "org.openjdk.jmh.Main"
    // An argument provider, not args(...): --args replaces args, but these come after it.
    val results = layout.buildDirectory.file("$name.json")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(*options, "-rf", "json", "-rff", results.get().asFile.path)
    })
}

tasks.register<JavaExec>("jmh") {
    description = "Runs the JMH mesher benchmarks (Java, JNA, JNI, and SWIG; size sweep)."
    classpath = bench.runtimeClasspath
    jmh("-e", """MesherJmh\.java25$""")
}

tasks.register<JavaExec>("jmh25") {
    description = "Runs the JMH mesher benchmarks on Java 25 (Java 8 and 25 ports, JNA, JNI, and SWIG)."
    onJava25()
    jmh()
}
