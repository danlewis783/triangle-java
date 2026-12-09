// The SWIG binding to native Triangle: classes SWIG generates from src/main/swig, and SWIG's C wrapper built with
// Triangle compiled in. The native build's requirements are in build-logic's Msbuild.kt.
plugins {
    id("triangle.triangle-code")
}

dependencies {
    api(project(":api"))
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
        from(triangleSwig) { include("triangleswig.dll") }
    }
}
