// How the native libraries pass between subprojects. natives offers, for each backend, a directory with the backend's
// DLL, static library, and triangle.h. The JNI and SWIG bindings offer, for each backend in BINDING_BACKENDS, their
// glue DLL linked to that backend's static library. A variant is told apart from the others by its Usage, NATIVES_USAGE
// or GLUE_USAGE, and by the attribute TRIANGLE_BACKEND.

import org.gradle.api.NamedDomainObjectProvider
import org.gradle.api.Project
import org.gradle.api.artifacts.ResolvableConfiguration
import org.gradle.api.attributes.Attribute
import org.gradle.api.attributes.Usage
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.named
import java.io.File

/** The native library a variant is, or is linked to: c-original, c-light, or rust. */
val TRIANGLE_BACKEND: Attribute<String> = Attribute.of("com.example.placeholder.triangle.backend", String::class.java)

/** The Usage of a directory that holds triangle-<backend>.dll, triangle-<backend>.lib, and triangle.h. */
const val NATIVES_USAGE = "triangle-natives"

/** The Usage of a binding's glue DLL: trianglejni-<backend>.dll or triangleswig-<backend>.dll. */
const val GLUE_USAGE = "triangle-glue"

/**
 * The backends the bindings are built and tested against. c-original is not one of them yet: its triangulate()
 * returns no status, and ends the process on bad input.
 */
val BINDING_BACKENDS = listOf("c-light", "rust")

/** [backend] as part of a task or configuration name: CLight for c-light. */
fun camelCase(backend: String): String =
    backend.split('-').joinToString("") { part -> part.replaceFirstChar { it.uppercaseChar() } }

/** Offers [file], which [usage] describes, as [backend]'s to other subprojects, in the configuration [name]. */
fun Project.offerNative(name: String, usage: String, backend: String, file: Provider<File>) {
    configurations.consumable(name) {
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(usage))
            attribute(TRIANGLE_BACKEND, backend)
        }
        outgoing.artifact(file)
    }
}

/**
 * The configuration [name], which resolves to the file that the subproject [path] offers with [usage] as [backend]'s:
 * see [offerNative].
 */
fun Project.resolveNative(
    name: String, path: String, usage: String, backend: String,
): NamedDomainObjectProvider<ResolvableConfiguration> {
    val declared = configurations.dependencyScope("${name}Dependencies")
    dependencies.add(declared.name, dependencies.project(mapOf("path" to path)))
    return configurations.resolvable(name) {
        extendsFrom(declared.get())
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(usage))
            attribute(TRIANGLE_BACKEND, backend)
        }
    }
}
