pluginManagement {
    // The conventions every subproject applies, and the MSBuild helper of the JNI and SWIG bindings.
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

rootProject.name = "triangle-jvm"

// Published: the API, the ports, and the bindings. Each is a Java 8 library to a consumer, except the Java 25 port
// and the FFM binding, which need Java 25.
include("api")
include("ports:java8", "ports:java25")
include("bindings:jna", "bindings:jni", "bindings:swig", "bindings:ffm")

// Not published: the native libraries the bindings are tested against, the inputs and golden meshes the tests share,
// and the tests and benchmarks that compare the meshers.
include("natives")
include("fixtures")
include("matrix")
