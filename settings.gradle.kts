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

// Published, and so a Java 8 library to a consumer: the API, the ports, and the bindings.
include("api")
include("ports:java8")
include("bindings:jna", "bindings:jni", "bindings:swig")

// Not published: the native libraries the bindings are tested against, the inputs and golden meshes the tests share,
// and the tests and benchmarks that compare the meshers.
include("natives")
include("fixtures")
include("matrix")
