// The tests that compare the meshers with each other (the port with native Triangle bit for bit, and the bindings
// with each other) and the benchmarks. Not published.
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

// A directory of .poly files given in --args is relative to the root of the repository.
tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "Runs the mesher micro-benchmark (Java vs JNA)."
    mainClass = "com.example.placeholder.triangle.bench.MesherBenchmark"
    classpath = bench.runtimeClasspath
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
// The forked measurement JVM inherits this task's launcher, so it measures on
// the Java 8 toolchain, like the shipped artifact and the `bench` task above; set
// javaLauncher here to measure on a newer JVM instead. Pass JMH args through, e.g.:
//   ./gradlew jmh --args="qual -f 1 -prof gc"
// Besides the console output, the results are written as JSON to matrix/build/jmh.json.
tasks.register<JavaExec>("jmh") {
    group = "verification"
    description = "Runs the JMH mesher benchmarks (Java, JNA, JNI, and SWIG; size sweep)."
    mainClass = "org.openjdk.jmh.Main"
    classpath = bench.runtimeClasspath
    // An argument provider, not args(...): --args replaces args, but these come after it.
    val results = layout.buildDirectory.file("jmh.json")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("-rf", "json", "-rff", results.get().asFile.path)
    })
}
