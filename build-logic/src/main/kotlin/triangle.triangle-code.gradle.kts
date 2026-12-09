// A subproject whose jar holds Triangle's code: the Java port, or a binding with its native build of Triangle.
// Triangle's terms go wherever its code does, so the jar carries them under META-INF.
plugins {
    id("triangle.published")
}

tasks.processResources {
    into("META-INF") {
        from(rootDir.resolve("THIRD_PARTY_NOTICES.md"), rootDir.resolve("TRIANGLE_LICENSE.txt"))
    }
}
