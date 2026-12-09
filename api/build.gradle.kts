// The facade: the mesher interface, the input and output types, the factory and decorators, and the contracts.
plugins {
    id("triangle.published")
}

dependencies {
    testImplementation(project(":fixtures"))
    // The decorator and failure-capture tests drive real meshers, which TriangleMeshers finds on the classpath.
    testRuntimeOnly(project(":ports:java8"))
    testRuntimeOnly(project(":bindings:jna"))
}
