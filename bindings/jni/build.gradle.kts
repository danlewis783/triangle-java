// The JNI binding to native Triangle: hand-written glue in src/main/c, built once for each backend the bindings are
// tested against and linked to its static library. The native build's requirements are in build-logic's Msbuild.kt.
plugins {
    id("triangle.triangle-code")
}

dependencies {
    api(project(":api"))
}

// javac writes the header of TriangleJni.java's native methods here.
val jniHeaders = tasks.compileJava.flatMap { it.options.headerOutputDirectory }

// For each backend, builds trianglejni-<backend>.dll, the glue linked to the backend's static library from natives,
// and offers it to the tests in matrix.
val glue = BINDING_BACKENDS.associateWith { backend ->
    val natives = resolveNative("natives${camelCase(backend)}", ":natives", NATIVES_USAGE, backend)
    val nativeDir = layout.buildDirectory.dir("native/jni/$backend")
    val build = tasks.register<Exec>("triangleJni${camelCase(backend)}") {
        group = "build"
        description = "Builds trianglejni-$backend.dll, the JNI binding's glue linked to $backend."
        inputs.dir(jniHeaders)
        msbuildGlue(
            "src/main/c/trianglejni.vcxproj", nativeDir, "trianglejni", backend, files(natives),
            "JniHeaderDir=${jniHeaders.get().asFile.path}",
        )
    }
    val dll = build.map { nativeDir.get().file("trianglejni-$backend.dll").asFile }
    offerNative("glue${camelCase(backend)}", GLUE_USAGE, backend, dll)
    dll
}

// The jar bundles the glue linked to C light, as trianglejni.dll.
tasks.processResources {
    into("win32-x86-64") {
        from(glue.getValue("c-light")) {
            rename { "trianglejni.dll" }
        }
    }
}
