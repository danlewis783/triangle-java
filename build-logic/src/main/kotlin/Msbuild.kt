// Native builds with MSBuild: the C libraries of the natives subproject, and the JNI and SWIG bindings' glue (adapted
// from triangle-callers), which is built once for each backend and linked to its static library from natives. The JNA
// binding needs no glue: it loads the vendored triangle.dll in its resources, or a library it is given.
//
// Besides the JDK, they need:
//   - the Triangle checkout on its light branch, with the original-fixes branch, which natives expects at
//     ../triangle-c beside this repository; -PtriangleDir=<path> names another, relative to this repository's root;
//   - Visual Studio or its Build Tools with the x64 C++ compiler and a Windows SDK, which vswhere finds;
//   - SWIG on the PATH, for the SWIG binding.
// The bindings bundle the glue linked to C light in their jar under win32-x86-64/, where NativeLibraryLoader finds it.

import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.FileCollection
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Exec
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.kotlin.dsl.getByType
import org.gradle.process.CommandLineArgumentProvider
import java.io.File

/** The Triangle checkout the native builds compile: `-PtriangleDir`, by default `../triangle-c`. */
fun Project.triangleDir(): File =
    rootDir.resolve(providers.gradleProperty("triangleDir").getOrElse("../triangle-c")).normalize()

/**
 * Makes this task build the glue project [vcxproj] for Release and x64 into [nativeDir], as `[target]-[backend].dll`
 * linked to [backend]'s static library. [natives] is the backend's directory from the natives subproject, which holds
 * the static library and its triangle.h.
 *
 * MSBuild gets NativeDir, TargetName, TriangleBackend, TriangleIncludeDir (the directory of triangle.h), TriangleLib
 * (the static library), JdkHome (for jni.h), and each of [properties], which has the form Name=value.
 */
fun Exec.msbuildGlue(
    vcxproj: String,
    nativeDir: Provider<Directory>,
    target: String,
    backend: String,
    natives: FileCollection,
    vararg properties: String,
) {
    val toolchain = project.extensions.getByType<JavaPluginExtension>().toolchain
    val jdk = project.extensions.getByType<JavaToolchainService>().compilerFor(toolchain).get()
        .metadata.installationPath.asFile

    inputs.dir(project.file(vcxproj).parentFile)
    inputs.files(natives).withPropertyName("natives")
    inputs.property("jdk", jdk.path)
    outputs.dir(nativeDir)

    args(
        vcxproj, "-p:Configuration=Release", "-p:Platform=x64", "-p:NativeDir=${nativeDir.get().asFile.path}",
        "-p:TargetName=$target-$backend", "-p:TriangleBackend=$backend", "-p:JdkHome=${jdk.path}",
    )
    args(properties.map { "-p:$it" })
    // The natives directory is known once the configuration is resolved, when the task runs.
    argumentProviders.add(CommandLineArgumentProvider {
        val dir = natives.singleFile
        listOf("-p:TriangleIncludeDir=${dir.path}", "-p:TriangleLib=${dir.resolve("triangle-$backend.lib").path}")
    })
    runMsbuild()
}

/**
 * Makes this task run MSBuild: that of the newest Visual Studio installation with the x64 C++ compiler, quietly, and
 * without leaving worker processes behind. The caller adds the project and its properties as arguments.
 */
fun Exec.runMsbuild() {
    // Without -nodeReuse:false, MSBuild leaves worker processes running after the build.
    args("-nologo", "-verbosity:minimal", "-nodeReuse:false")

    // The Visual Studio installer puts vswhere at this fixed path, and vswhere prints the MSBuild of the newest
    // installation that has the x64 C++ compiler. It runs when the task does, so a computer without Visual Studio
    // can still load this build.
    val msbuild = project.providers.exec {
        commandLine(
            """${System.getenv("ProgramFiles(x86)")}\Microsoft Visual Studio\Installer\vswhere.exe""",
            "-latest", "-products", "*", "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64",
            "-find", """MSBuild\**\Bin\amd64\MSBuild.exe""",
        )
    }.standardOutput.asText.map { it.lineSequence().first().trim() }
    doFirst {
        val path = msbuild.get()
        check(path.isNotEmpty()) { "vswhere found no Visual Studio installation with the x64 C++ compiler." }
        (this as Exec).executable = path
    }
}
