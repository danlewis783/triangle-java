// The pure-Java port of Triangle, on Java 8.
plugins {
    id("triangle.triangle-code")
}

dependencies {
    api(project(":api"))
    testImplementation(project(":fixtures"))
}
