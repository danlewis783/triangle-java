// The JNI binding to native Triangle: hand-written glue in src/main/c, built with Triangle compiled in. The native
// build's requirements are in build-logic's Msbuild.kt.
plugins {
    id("triangle.triangle-code")
}

dependencies {
    api(project(":api"))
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

tasks.processResources {
    into("win32-x86-64") {
        from(triangleJni) { include("trianglejni.dll") }
    }
}
