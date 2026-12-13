plugins {
    alias(libs.plugins.kotlinJvm) apply false
}

// link-check.sh runs already-compiled probe classes against the library jars
// listed here, so each probe records the runtime classpath it resolved.
subprojects {
    plugins.withId("java") {
        val runtimeClasspath: FileCollection = configurations.getByName("runtimeClasspath")
        val output: Provider<RegularFile> = layout.buildDirectory.file("runtime-classpath.txt")
        tasks.register("writeRuntimeClasspath") {
            inputs.files(runtimeClasspath)
            outputs.file(output)
            doLast {
                output.get().asFile.writeText(runtimeClasspath.files.joinToString(File.pathSeparator))
            }
        }
    }
}
