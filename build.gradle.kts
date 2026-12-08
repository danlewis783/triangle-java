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
    implementation(libs.jackson.databind)
    // Nullability annotations (class-retention) are needed only to compile.
    compileOnly(libs.jetbrains.annotations)
    implementation(libs.guava)
    implementation(libs.fastutil.core)
    testImplementation(libs.assertj)
    // The bench source set sees the same dependencies as main (e.g. JNA).
    "benchImplementation"(sourceSets.main.get().output)
    "benchImplementation"(libs.jna)
    "benchImplementation"(libs.jackson.databind)
    "benchCompileOnly"(libs.jetbrains.annotations)
    "benchImplementation"(libs.guava)
    "benchImplementation"(libs.fastutil.core)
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

// Failure capture is on by default for consumers; the suite exercises failing
// paths constantly, so keep it quiet here. FailureCaptureTest re-enables it
// against a temp directory to test the capture itself.
tasks.withType<Test>().configureEach {
    systemProperty("triangle.captureFailures", "false")
    jvmArgs("--enable-native-access=ALL-UNNAMED")   // JNA's System.load, JDK 22+
}

tasks.register<JavaExec>("bench") {
    group = "verification"
    description = "Runs the mesher micro-benchmark (Java vs native)."
    mainClass.set("com.example.placeholder.triangle.bench.MesherBenchmark")
    classpath = sourceSets["bench"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(8))
        }
    )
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
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(8))
        }
    )
    doFirst {
        val scenario = args?.firstOrNull() ?: "ref-rings-q33"
        mkdir(layout.buildDirectory.dir("jfr"))
        jvmArgs(
            "-XX:FlightRecorderOptions=stackdepth=128",
            "-XX:StartFlightRecording=settings=profile,dumponexit=true," +
                "filename=build/jfr/$scenario.jfr"
        )
    }
}

// Statistically rigorous benchmarks via JMH (proper warmup, forks, variance).
// The forked measurement JVM inherits this launcher, so we measure on Java 8 to
// match the shipped artifact and the `bench` task above; bump the version here to
// measure on a newer JVM instead. Pass JMH args through, e.g.:
//   ./gradlew jmh --args="qual -f 1 -prof gc"
//   ./gradlew jmh --args="-rf json -rff build/jmh.json"
tasks.register<JavaExec>("jmh") {
    group = "verification"
    description = "Runs the JMH mesher benchmarks (Java vs native, size sweep)."
    mainClass.set("org.openjdk.jmh.Main")
    classpath = sourceSets["bench"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(8))
        }
    )
}

java {
    // Compile and test with 25, but emit Java 8 bytecode via release below, so
    // the artifact stays Java 8. The bench, profile, and jmh tasks run on 8.
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.compilerArgs.add("-Xlint:-options")   // JDK 25 flags release 8 as obsolete
}
