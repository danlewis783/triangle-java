// The JNA binding to native Triangle. It loads the vendored src/main/resources/win32-x86-64/triangle.dll.
plugins {
    id("triangle.triangle-code")
}

dependencies {
    api(project(":api"))
    implementation(libs.jna)
}
