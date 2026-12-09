// A subproject a consumer depends on: the API, a port, or a binding. Each is published as
// com.example.placeholder:triangle-<name>, a Java 8 library unless the subproject picks another toolchain.
plugins {
    id("triangle.java-conventions")
    `maven-publish`
}

group = "com.example.placeholder"
version = "0.1.0-SNAPSHOT"

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "triangle-${project.name}"
            from(components["java"])
        }
    }
}
