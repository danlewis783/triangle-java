// The pure-Java port of Triangle, rewritten for Java 25: the Java 8 port's algorithms, in the language's newer
// features. A Java 25 library to a consumer.
plugins {
    id("triangle.triangle-code")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    api(project(":api"))
    testImplementation(project(":fixtures"))
}
