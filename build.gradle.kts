plugins {
    java
}

repositories {
    mavenCentral()
}

// Benchmark code lives in its own source set (src/bench/java): it is not part
// of the published jar (src/main) and is not run during `test` (src/test).
sourceSets {
    create("bench") {
        compileClasspath += sourceSets.main.get().output
        runtimeClasspath += sourceSets.main.get().output
    }
}

dependencies {
    implementation(libs.jna)
    // Nullability annotations (class-retention) are needed only to compile.
    compileOnly(libs.jetbrains.annotations)
    testImplementation(libs.assertj)
    // The bench source set sees the same dependencies as main (e.g. JNA).
    "benchImplementation"(sourceSets.main.get().output)
    "benchImplementation"(libs.jna)
    "benchCompileOnly"(libs.jetbrains.annotations)
    // JMH: core annotations/runner on the bench classpath, generator as the
    // annotation processor (emits the BenchmarkList + generated harness classes).
    "benchImplementation"(libs.jmh.core)
    "benchAnnotationProcessor"(libs.jmh.generator.annprocess)
}

testing {
    suites {
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit.jupiter.get())
        }
    }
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

// Failure capture is on by default for consumers; the suite exercises failing
// paths constantly, so keep it quiet here. FailureCaptureTest re-enables it
// against a temp directory to test the capture itself.
tasks.withType<Test>().configureEach {
    systemProperty("triangle.captureFailures", "false")
}

tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "Runs the mesher micro-benchmark (Java vs JNA)."
    mainClass.set("com.example.placeholder.triangle.bench.MesherBenchmark")
    classpath = sourceSets["bench"].runtimeClasspath
}

// Profiles the pure-Java mesher under Java Flight Recorder on the Java 8
// toolchain: loops one scenario (no native runs, no harness noise) and dumps
// build/jfr/<scenario>.jfr on exit. E.g.:
//   ./gradlew profile --args="ref-rings-q33 30"
// Inspect with a modern JDK's `jfr` tool (`jfr view hot-methods <file>`).
tasks.register<JavaExec>("profile") {
    group = "verification"
    description = "Runs the java-mesher profiling loop under JFR (Java 8)."
    mainClass.set("com.example.placeholder.triangle.bench.ProfileDriver")
    classpath = sourceSets["bench"].runtimeClasspath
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
// Besides the console output, the results are written as JSON to build/jmh.json.
tasks.register<JavaExec>("jmh") {
    group = "verification"
    description = "Runs the JMH mesher benchmarks (Java, JNA, JNI, and SWIG; size sweep)."
    mainClass.set("org.openjdk.jmh.Main")
    classpath = sourceSets["bench"].runtimeClasspath
    // An argument provider, not args(...): --args replaces args, but these come after it.
    val results = layout.buildDirectory.file("jmh.json")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("-rf", "json", "-rff", results.get().asFile.path)
    })
}

java {
    // The artifact targets Java 8, so compile, test, and run everything on 8.
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(8))
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Native builds of the JNI and SWIG bindings (adapted from triangle-callers). The JNA binding needs none: it loads
// the vendored src/main/resources/win32-x86-64/triangle.dll.
//
// Besides the JDK, they need:
//   - the Triangle checkout on its light branch, which they expect at ../triangle-c; -PtriangleDir=<path> names
//     another;
//   - Visual Studio or its Build Tools with the x64 C++ compiler and a Windows SDK, which vswhere finds;
//   - SWIG on the PATH.
// Each DLL is bundled in the jar under win32-x86-64/, where NativeLibraryLoader finds it.
// ---------------------------------------------------------------------------------------------------------------------

val triangleDir = file(providers.gradleProperty("triangleDir").getOrElse("../triangle-c"))

// The Visual Studio installer puts vswhere at this fixed path, and vswhere prints the MSBuild of the newest
// installation that has the x64 C++ compiler.
val msbuildExe = providers.exec {
    commandLine(
        """${System.getenv("ProgramFiles(x86)")}\Microsoft Visual Studio\Installer\vswhere.exe""",
        "-latest", "-products", "*", "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64",
        "-find", """MSBuild\**\Bin\amd64\MSBuild.exe""",
    )
}.standardOutput.asText.map { it.lineSequence().first().trim() }

/**
 * Makes this task build the MSBuild [project] for Release and x64 into [nativeDir]. MSBuild gets NativeDir,
 * TriangleDir (the Triangle checkout), JdkHome (for jni.h), and each of [properties], which has the form Name=value.
 */
fun Exec.msbuild(project: String, nativeDir: Provider<Directory>, vararg properties: String) {
    val jdk = javaToolchains.compilerFor(java.toolchain).get().metadata.installationPath.asFile

    inputs.dir(file(project).parentFile)
    inputs.files(fileTree(triangleDir) { include("triangle.c", "triangle.h") })
    inputs.property("jdk", jdk.path)
    outputs.dir(nativeDir)

    // Without -nodeReuse:false, MSBuild leaves worker processes running after the build.
    args(
        project, "-nologo", "-verbosity:minimal", "-nodeReuse:false", "-p:Configuration=Release", "-p:Platform=x64",
        "-p:NativeDir=${nativeDir.get().asFile.path}", "-p:TriangleDir=${triangleDir.path}", "-p:JdkHome=${jdk.path}",
    )
    args(properties.map { "-p:$it" })

    // vswhere runs when the task does, so a computer without Visual Studio can still load this build.
    val msbuild = msbuildExe
    doFirst {
        val path = msbuild.get()
        check(path.isNotEmpty()) { "vswhere found no Visual Studio installation with the x64 C++ compiler." }
        (this as Exec).executable = path
    }
}

// Builds trianglejni.dll from src/main/c: the JNI glue, with Triangle compiled in.
val triangleJni = tasks.register<Exec>("triangleJni") {
    group = "build"
    description = "Builds trianglejni.dll, the JNI binding's glue with Triangle compiled in."
    // javac writes the header of TriangleJni.java's native methods here.
    val jniHeaders = tasks.compileJava.flatMap { it.options.headerOutputDirectory }

    inputs.dir(jniHeaders)
    msbuild(
        "src/main/c/trianglejni.vcxproj",
        layout.buildDirectory.dir("native/jni"),
        "JniHeaderDir=${jniHeaders.get().asFile.path}",
    )
}

val swigJavaDir = layout.buildDirectory.dir("generated/sources/swig/java/main")

// Runs SWIG on src/main/swig/TriangleSwig.i, which writes the Java classes and a C wrapper, and builds
// triangleswig.dll from that wrapper, with Triangle compiled in.
val triangleSwig = tasks.register<Exec>("triangleSwig") {
    group = "build"
    description = "Generates the SWIG binding's Java classes and builds triangleswig.dll with Triangle compiled in."
    outputs.dir(swigJavaDir)
    msbuild(
        "src/main/swig/triangleswig.vcxproj",
        layout.buildDirectory.dir("native/swig"),
        "JavaSourceDir=${swigJavaDir.get().asFile.path}",
    )
}

// SwigTriangleMesher compiles against the classes SWIG generates.
sourceSets.main {
    java.srcDir(triangleSwig.map { swigJavaDir.get() })
}

tasks.processResources {
    into("win32-x86-64") {
        from(triangleJni) { include("trianglejni.dll") }
        from(triangleSwig) { include("triangleswig.dll") }
    }
    // Triangle's terms go wherever its code does: the DLLs and the Java port in impl.java.
    into("META-INF") {
        from("THIRD_PARTY_NOTICES.md", "TRIANGLE_LICENSE.txt")
    }
}
