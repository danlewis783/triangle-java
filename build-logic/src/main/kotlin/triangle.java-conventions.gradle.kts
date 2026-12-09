// What every subproject shares: Java 8, JUnit Jupiter with AssertJ, and the nullability annotations.
plugins {
    `java-library`
}

val libs = the<VersionCatalogsExtension>().named("libs")

base {
    archivesName = "triangle-${project.name}"
}

java {
    // The library targets Java 8, so compile, test, and run everything on 8.
    toolchain {
        languageVersion = JavaLanguageVersion.of(8)
    }
}

dependencies {
    // Nullability annotations (class-retention) are needed only to compile.
    compileOnly(libs.findLibrary("jetbrains-annotations").get())
    testImplementation(libs.findLibrary("assertj").get())
}

testing {
    suites {
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.findVersion("junit-jupiter").get().requiredVersion)
        }
    }
}

// Failure capture is on by default for consumers; the suite exercises failing
// paths constantly, so keep it quiet here. FailureCaptureTest re-enables it
// against a temp directory to test the capture itself.
tasks.withType<Test>().configureEach {
    systemProperty("triangle.captureFailures", "false")
}
