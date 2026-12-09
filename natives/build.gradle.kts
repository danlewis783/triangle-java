// The three native libraries of Triangle that the bindings will be tested against, each built from its sibling
// checkout and exporting triangulate and trifree through triangle.h's C interface:
//
//   c-original  Triangle 1.6 as Shewchuk wrote it, with only the bug fixes a test run needs: triangulate() returns a
//               status instead of ending the process, and three inputs no longer crash it. The triangle-c commit
//               -PtriangleOriginalRef names, by default the branch original-fixes, taken from Git, so the checkout
//               can stay on light;
//   c-light     the working tree of the triangle-c checkout (-PtriangleDir, by default ../triangle-c);
//   rust        the working tree of the triangle-rust checkout (-PtriangleRustDir, by default ../triangle-rust).
//
// Each goes into build/natives/<backend>: triangle-<backend>.dll, the static library triangle-<backend>.lib, and the
// triangle.h it was built with. Both C libraries and Rust's link the Microsoft runtime statically, so the DLLs need
// no Visual C++ redistributable and the static libraries need /MT.
//
// Besides what the C builds need (see build-logic's Msbuild.kt), this needs Git, and Cargo on the PATH. The tests
// load each DLL and triangulate a few points with it. Other subprojects get each backend's directory through the
// variants build-logic's Natives.kt describes. Not published.
plugins {
    id("triangle.java-conventions")
}

dependencies {
    testImplementation(libs.jna)
}

val triangleDir = triangleDir()
val triangleRustDir = rootDir.resolve(providers.gradleProperty("triangleRustDir").getOrElse("../triangle-rust"))
    .normalize()
val originalRef = providers.gradleProperty("triangleOriginalRef").getOrElse("original-fixes")
val nativesDir = layout.buildDirectory.dir("natives")

/**
 * Registers [name]Build, which builds the C libraries of the triangle-c tree [sourceDir] with MSBuild, and [name],
 * which puts them in build/natives/[backend] with the tree's triangle.h. Returns the second.
 */
fun cLibraries(name: String, backend: String, sourceDir: File, vararg sourceTasks: Any): TaskProvider<Sync> {
    val outDir = layout.buildDirectory.dir("msbuild/$backend/out")
    val objDir = layout.buildDirectory.dir("msbuild/$backend/obj")
    val msbuildProject = file("src/msbuild/triangle-c.proj")
    val build = tasks.register<Exec>("${name}Build") {
        description = "Builds the C libraries of $backend with MSBuild."
        dependsOn(*sourceTasks)
        inputs.file(msbuildProject)
        inputs.files(fileTree(sourceDir) { include("triangle.c", "triangle.h", "triangle.def", "msvc/**") })
        outputs.dir(outDir)
        outputs.dir(objDir)
        args(
            msbuildProject.path, "-maxCpuCount", "-p:Configuration=Release", "-p:Platform=x64",
            "-p:TriangleDir=${sourceDir.path}", "-p:OutDir=${outDir.get().asFile.path}\\",
            "-p:ObjDir=${objDir.get().asFile.path}",
        )
        runMsbuild()
    }
    return tasks.register<Sync>(name) {
        group = "build"
        description = "Builds triangle-$backend.dll and triangle-$backend.lib into build/natives/$backend."
        from(build.map { outDir.get() }) {
            include("triangle.dll", "triangle-static.lib")
            rename { if (it.endsWith(".dll")) "triangle-$backend.dll" else "triangle-$backend.lib" }
        }
        from(sourceDir.resolve("triangle.h"))
        into(nativesDir.map { it.dir(backend) })
    }
}

// The tree of the commit c-original is built from. Resolved when a task needs it, so that a new commit on the
// branch rebuilds the library.
val originalTree = providers.exec {
    commandLine("git", "-C", triangleDir.path, "rev-parse", "--verify", "$originalRef^{tree}")
}.standardOutput.asText.map { it.trim() }

val cOriginalArchive = tasks.register<Exec>("cOriginalArchive") {
    description = "Archives the triangle-c tree at $originalRef, from which c-original is built."
    val archive = layout.buildDirectory.file("c-original.zip")
    inputs.property("tree", originalTree)
    outputs.file(archive)
    executable("git")
    args("-C", triangleDir.path, "archive", "--format=zip", "--output", archive.get().asFile.path)
    val tree = originalTree
    argumentProviders.add(CommandLineArgumentProvider { listOf(tree.get()) })
}

val cOriginalSourceDir = layout.buildDirectory.dir("src/c-original").get().asFile
val cOriginalSource = tasks.register<Sync>("cOriginalSource") {
    description = "Extracts the triangle-c tree at $originalRef, from which c-original is built."
    dependsOn(cOriginalArchive)
    from(zipTree(layout.buildDirectory.file("c-original.zip")))
    into(cOriginalSourceDir)
}

val cOriginal = cLibraries("cOriginal", "c-original", cOriginalSourceDir, cOriginalSource)
val cLight = cLibraries("cLight", "c-light", triangleDir)

val cargoDir = layout.buildDirectory.dir("cargo")
val rustBuild = tasks.register<Exec>("rustBuild") {
    description = "Builds the Rust library with Cargo."
    inputs.files(fileTree(triangleRustDir) {
        include("src/**", "include/**", "build.rs", "Cargo.toml", "Cargo.lock", ".cargo/config.toml")
    })
    outputs.dir(cargoDir)
    // Cargo reads .cargo/config.toml from the working directory, not from the manifest's.
    workingDir(triangleRustDir)
    executable("cargo")
    args("build", "--release", "--locked", "--lib", "--target-dir", cargoDir.get().asFile.path)
    // These replace the project's flags, among them the one that links the runtime statically.
    environment.remove("RUSTFLAGS")
    environment.remove("CARGO_ENCODED_RUSTFLAGS")
}

val rust = tasks.register<Sync>("rust") {
    group = "build"
    description = "Builds triangle-rust.dll and triangle-rust.lib into build/natives/rust."
    // triangle.lib is Cargo's static library; the DLL's import library is triangle.dll.lib.
    from(rustBuild.map { cargoDir.get().dir("release") }) {
        include("triangle.dll", "triangle.lib")
        rename("triangle\\.", "triangle-rust.")
    }
    from(triangleRustDir.resolve("include/triangle.h"))
    into(nativesDir.map { it.dir("rust") })
}

tasks.assemble {
    dependsOn(cOriginal, cLight, rust)
}

// Each backend's directory, for the bindings' glue and the tests of the bindings.
for ((backend, libraries) in listOf("c-original" to cOriginal, "c-light" to cLight, "rust" to rust)) {
    offerNative("natives${camelCase(backend)}", NATIVES_USAGE, backend, libraries.map { it.destinationDir })
}

tasks.test {
    inputs.files(cOriginal, cLight, rust).withPropertyName("natives")
    val dir = nativesDir
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dtriangle.natives.dir=${dir.get().asFile.path}") })
}
