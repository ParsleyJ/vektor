package knotary.buildlogic

import java.io.File

internal fun license(name: String): String = "<licenses><license><name>$name</name></license></licenses>"

/** A local Maven repository and a Gradle project that depends on its planted POMs. */
internal class LicenseFixture(
    private val dir: File,
) {
    private val repo: File = dir.resolve(relative = "maven")

    private fun artifactFolder(
        group: String,
        artifact: String,
        version: String,
    ): File = repo.resolve(relative = "${group.replace(oldValue = ".", newValue = "/")}/$artifact/$version")

    fun artifact(
        artifact: String,
        license: String,
        parent: String? = null,
        withJar: Boolean = true,
        group: String = GROUP,
        version: String = VERSION,
    ) {
        val folder = artifactFolder(group = group, artifact = artifact, version = version)
        folder.mkdirs()
        val parentXml =
            if (parent == null) {
                ""
            } else {
                val parts = parent.split(":")
                "<parent><groupId>${parts[0]}</groupId><artifactId>${parts[1]}</artifactId>" +
                    "<version>${parts[2]}</version></parent>"
            }
        folder
            .resolve(relative = "$artifact-$version.pom")
            .writeText(
                text =
                    """
                    <project xmlns="http://maven.apache.org/POM/4.0.0">
                      <modelVersion>4.0.0</modelVersion>
                      $parentXml
                      <groupId>$group</groupId>
                      <artifactId>$artifact</artifactId>
                      <version>$version</version>
                      $license
                    </project>
                    """.trimIndent(),
            )
        if (withJar) {
            folder.resolve(relative = "$artifact-$version.jar").writeBytes(array = byteArrayOf())
        }
    }

    fun deletePom(artifact: String) {
        artifactFolder(group = GROUP, artifact = artifact, version = VERSION)
            .resolve(relative = "$artifact-$VERSION.pom")
            .delete()
    }

    fun project(
        modules: List<String> = listOf(element = ":app"),
        artifactOnly: Boolean = false,
    ): TestProject {
        val project = TestProject(dir = dir)
        project.write(
            path = "settings.gradle.kts",
            text =
                """
                dependencyResolutionManagement {
                    repositories {
                        maven {
                            url = uri("${repo.path}")
                            ${if (artifactOnly) {
                    "metadataSources { artifact() }"
                } else {
                    ""
                }}
                        }
                        google()
                        mavenCentral()
                    }
                }
                include(${modules.joinToString { "\"$it\"" }})
                """.trimIndent(),
        )
        project.write(path = "build.gradle.kts", text = """plugins { id("knotary.graph") }""")
        return project
    }

    fun depend(
        project: TestProject,
        coordinate: String,
    ) {
        project.write(
            path = "app/build.gradle.kts",
            text =
                """
                val runtimeClasspath = configurations.create("runtimeClasspath") {
                    isCanBeConsumed = false
                    isCanBeResolved = true
                }
                dependencies { add("runtimeClasspath", "$coordinate") }
                """.trimIndent(),
        )
    }

    private companion object {
        const val GROUP = "org.knotary.fixture"
        const val VERSION = "1.0"
    }
}
