// The SWIG binding to native Triangle: classes SWIG generates from src/main/swig, and SWIG's C wrapper, built once for
// each backend the bindings are tested against and linked to its static library. The native build's requirements are
// in build-logic's Msbuild.kt.
plugins {
    id("triangle.triangle-code")
}

dependencies {
    api(project(":api"))
}

val natives = BINDING_BACKENDS.associateWith { backend ->
    files(resolveNative("natives${camelCase(backend)}", ":natives", NATIVES_USAGE, backend))
}

val swigJavaDir = layout.buildDirectory.dir("generated/sources/swig/java/main")
val swigWrapperDir = layout.buildDirectory.dir("generated/sources/swig/c")

// Runs SWIG on src/main/swig/TriangleSwig.i, which writes the Java classes and the C wrapper. It reads C light's
// triangle.h; the other backends' headers declare the same structure and functions.
val swig = tasks.register<Exec>("generateSwig") {
    description = "Generates the SWIG binding's Java classes and its C wrapper."
    val interfaceFile = file("src/main/swig/TriangleSwig.i")
    val header = natives.getValue("c-light")
    val javaDir = swigJavaDir
    val wrapperDir = swigWrapperDir
    val packageDir = swigJavaDir.map { it.dir("com/example/placeholder/triangle/impl/swig") }
    inputs.file(interfaceFile)
    inputs.files(header).withPropertyName("header")
    outputs.dir(javaDir)
    outputs.dir(wrapperDir)
    executable("swig")
    args("-java", "-package", "com.example.placeholder.triangle.impl.swig")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-I${header.singleFile.path}", "-outdir", packageDir.get().asFile.path,
            "-o", wrapperDir.get().file("TriangleSwig_wrap.c").asFile.path, interfaceFile.path,
        )
    })
    // SWIG starts from empty directories, so that a class TriangleSwig.i no longer produces does not linger.
    doFirst {
        for (dir in listOf(javaDir, wrapperDir)) {
            dir.get().asFile.deleteRecursively()
        }
        packageDir.get().asFile.mkdirs()
        wrapperDir.get().asFile.mkdirs()
    }
}

// SwigTriangleMesher compiles against the classes SWIG generates.
sourceSets.main {
    java.srcDir(swig.map { swigJavaDir.get() })
}

// For each backend, builds triangleswig-<backend>.dll from SWIG's wrapper, linked to the backend's static library from
// natives, and offers it to the tests in matrix.
val glue = BINDING_BACKENDS.associateWith { backend ->
    val nativeDir = layout.buildDirectory.dir("native/swig/$backend")
    val wrapper = swig.map { swigWrapperDir.get().file("TriangleSwig_wrap.c").asFile }
    val build = tasks.register<Exec>("triangleSwig${camelCase(backend)}") {
        group = "build"
        description = "Builds triangleswig-$backend.dll, the SWIG binding's glue linked to $backend."
        inputs.file(wrapper)
        msbuildGlue(
            "src/main/swig/triangleswig.vcxproj", nativeDir, "triangleswig", backend, natives.getValue(backend),
            "WrapperSource=${swigWrapperDir.get().file("TriangleSwig_wrap.c").asFile.path}",
        )
    }
    val dll = build.map { nativeDir.get().file("triangleswig-$backend.dll").asFile }
    offerNative("glue${camelCase(backend)}", GLUE_USAGE, backend, dll)
    dll
}

// The jar bundles the glue linked to C light, as triangleswig.dll.
tasks.processResources {
    into("win32-x86-64") {
        from(glue.getValue("c-light")) {
            rename { "triangleswig.dll" }
        }
    }
}
