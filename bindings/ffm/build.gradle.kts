// The FFM binding to native Triangle: the Foreign Function and Memory API calls a build of Triangle that it loads from
// a file, as the JNA binding can. It needs Java 25, so it is the one published library that is not a Java 8 library.
// It bundles no build of Triangle.
plugins {
    id("triangle.published")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    api(project(":api"))
}

// The tests load C light's DLL from natives. FFM's restricted methods warn unless the JVM lets the code on the
// classpath use them.
val natives = files(resolveNative("nativesCLight", ":natives", NATIVES_USAGE, "c-light"))
tasks.test {
    inputs.files(natives).withPropertyName("natives")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    val library = natives.elements.map { it.single().asFile.resolve("triangle-c-light.dll") }
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dtriangle.ffm.library=${library.get().path}") })
}
