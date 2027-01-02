package knotary.buildlogic

internal val TRIAL_MODULES: List<String> =
    listOf(
        ":lib-parse",
        ":feature-parse",
        ":feature-parse:in-facade",
        ":feature-parse:domain",
        ":shared-parse",
        ":shared-parse:in-facade",
        ":shared-parse:domain",
        ":core-model",
        ":lib-render",
        ":feature-render",
        ":feature-render:in-facade",
        ":feature-render:domain",
        ":feature-render:out-render",
        ":infra-draw",
        ":samples:viewer",
        ":samples:viewer:ui",
        ":bom",
    )

internal val TRIAL_DECLARATIONS: String =
    """
    module(":lib-parse") { packageName("com.example.parse") }
    module(":feature-parse") { packageName("com.example.parse.feature") }
    module(":feature-parse:in-facade") { packageName("com.example.parse.api") }
    module(":core-model") { packageName("com.example.model") }
    module(":lib-render") { packageName("com.example.render") }
    module(":feature-render") { packageName("com.example.render.feature") }
    module(":feature-render:in-facade") { packageName("com.example.render.api") }
    """.trimIndent()

internal fun publishedModules(): List<String> =
    listOf(
        "lib-parse",
        "feature-parse",
        "feature-parse:in-facade",
        "feature-parse:domain",
        "shared-parse",
        "shared-parse:in-facade",
        "shared-parse:domain",
        "core-model",
        "lib-render",
        "feature-render",
        "feature-render:in-facade",
        "feature-render:domain",
        "feature-render:out-render",
        "infra-draw",
    )

internal fun writeTrialLibrary(project: TestProject) {
    writeCoreModel(project = project)
    writeSharedParse(project = project)
    writeFeatureParse(project = project)
    writeLibParse(project = project)
    writeInfraDraw(project = project)
    writeFeatureRender(project = project)
    writeRenderOut(project = project)
    writeLibRender(project = project)
    writeSample(project = project)
    writeBom(project = project)
}

private fun writeCoreModel(project: TestProject) {
    project.write(path = "core-model/build.gradle.kts", text = publishedJvmModule())
    writeKotlin(
        project = project,
        module = "core-model",
        file = "ParseResult",
        text =
            """
            package com.example.model

            public data class ParseResult(val value: String)
            """,
    )
}

private fun writeSharedParse(project: TestProject) {
    project.write(
        path = "shared-parse/build.gradle.kts",
        text = publishedJvmModule(dependencies = """api(project(":shared-parse:in-facade"))"""),
    )
    project.write(
        path = "shared-parse/in-facade/build.gradle.kts",
        text = publishedJvmModule(dependencies = """implementation(project(":shared-parse:domain"))"""),
    )
    project.write(path = "shared-parse/domain/build.gradle.kts", text = publishedJvmModule())
    writeKotlin(
        project = project,
        module = "shared-parse/domain",
        file = "SharedParser",
        text =
            """
            package com.example.parse.shared

            public class SharedParser {
                public fun normalize(text: String): String = text.trim()
            }
            """,
    )
    writeKotlin(
        project = project,
        module = "shared-parse/in-facade",
        file = "SharedParseFacade",
        text =
            """
            package com.example.parse.shared

            public class SharedParseFacade {
                public fun normalize(text: String): String = SharedParser().normalize(text)
            }
            """,
    )
}

private fun writeFeatureParse(project: TestProject) {
    project.write(
        path = "feature-parse/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    api(project(":feature-parse:in-facade"))
                    implementation(project(":feature-parse:domain"))
                    implementation(project(":shared-parse"))
                    """.trimIndent(),
            ),
    )
    project.write(
        path = "feature-parse/in-facade/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    api(project(":core-model"))
                    implementation(project(":feature-parse:domain"))
                    """.trimIndent(),
            ),
    )
    project.write(path = "feature-parse/domain/build.gradle.kts", text = publishedJvmModule())
    writeKotlin(
        project = project,
        module = "feature-parse/domain",
        file = "ParseEngine",
        text =
            """
            package com.example.parse.feature

            public class ParseEngine {
                public fun run(text: String): String = text.uppercase()
            }
            """,
    )
    writeKotlin(
        project = project,
        module = "feature-parse/in-facade",
        file = "ParseEntry",
        text =
            """
            package com.example.parse.api

            import com.example.model.ParseResult
            import com.example.parse.feature.ParseEngine

            public class ParseEntry {
                public fun parse(text: String): ParseResult = ParseResult(ParseEngine().run(text))
            }
            """,
    )
}

private fun writeLibParse(project: TestProject) {
    project.write(
        path = "lib-parse/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    api(project(":feature-parse"))
                    api(project(":core-model"))
                    """.trimIndent(),
            ),
    )
    writeKotlin(
        project = project,
        module = "lib-parse",
        file = "Parse",
        text =
            """
            package com.example.parse

            import com.example.model.ParseResult
            import com.example.parse.api.ParseEntry

            public class Parse {
                public fun parse(text: String): ParseResult = ParseEntry().parse(text)
            }
            """,
    )
}

private fun writeInfraDraw(project: TestProject) {
    project.write(path = "infra-draw/build.gradle.kts", text = publishedJvmModule())
    writeKotlin(
        project = project,
        module = "infra-draw",
        file = "Draw",
        text =
            """
            package com.example.draw

            public class Draw {
                public fun draw(text: String): String = "[${'$'}text]"
            }
            """,
    )
}

private fun writeFeatureRender(project: TestProject) {
    project.write(
        path = "feature-render/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    api(project(":feature-render:in-facade"))
                    implementation(project(":feature-render:domain"))
                    implementation(project(":feature-render:out-render"))
                    implementation(project(":shared-parse"))
                    """.trimIndent(),
            ),
    )
    project.write(
        path = "feature-render/in-facade/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    api(project(":core-model"))
                    implementation(project(":feature-render:domain"))
                    """.trimIndent(),
            ),
    )
    project.write(path = "feature-render/domain/build.gradle.kts", text = publishedJvmModule())
    writeKotlin(
        project = project,
        module = "feature-render/domain",
        file = "RenderEngine",
        text =
            """
            package com.example.render.feature

            public class RenderEngine {
                public fun run(text: String): String = text.reversed()
            }
            """,
    )
    writeKotlin(
        project = project,
        module = "feature-render/in-facade",
        file = "RenderEntry",
        text =
            """
            package com.example.render.api

            import com.example.model.ParseResult
            import com.example.render.feature.RenderEngine

            public class RenderEntry {
                public fun render(text: String): ParseResult = ParseResult(RenderEngine().run(text))
            }
            """,
    )
}

private fun writeRenderOut(project: TestProject) {
    project.write(
        path = "feature-render/out-render/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    implementation(project(":feature-render:domain"))
                    implementation(project(":infra-draw"))
                    """.trimIndent(),
            ),
    )
    writeKotlin(
        project = project,
        module = "feature-render/out-render",
        file = "DrawAdapter",
        text =
            """
            package com.example.render.feature

            import com.example.draw.Draw

            public class DrawAdapter {
                public fun draw(text: String): String = Draw().draw(text)
            }
            """,
    )
}

private fun writeLibRender(project: TestProject) {
    project.write(
        path = "lib-render/build.gradle.kts",
        text =
            publishedJvmModule(
                dependencies =
                    """
                    api(project(":feature-render"))
                    api(project(":core-model"))
                    """.trimIndent(),
            ),
    )
    writeKotlin(
        project = project,
        module = "lib-render",
        file = "Render",
        text =
            """
            package com.example.render

            import com.example.model.ParseResult
            import com.example.render.api.RenderEntry

            public class Render {
                public fun render(text: String): ParseResult = RenderEntry().render(text)
            }
            """,
    )
}

private fun writeSample(project: TestProject) {
    project.write(
        path = "samples/viewer/build.gradle.kts",
        text =
            jvmModule(
                group = "com.example",
                version = "1.0",
                dependencies =
                    """
                    implementation(project(":lib-parse"))
                    implementation(project(":lib-render"))
                    """.trimIndent(),
            ),
    )
    writeKotlin(
        project = project,
        module = "samples/viewer",
        file = "Viewer",
        text =
            """
            package com.example.sample.viewer

            import com.example.parse.Parse
            import com.example.render.Render

            public class Viewer {
                public fun show(text: String): String = Parse().parse(text).value + Render().render(text).value
            }
            """,
    )
    project.write(
        path = "samples/viewer/ui/build.gradle.kts",
        text =
            jvmModule(
                group = "com.example",
                version = "1.0",
                dependencies = """implementation(project(":samples:viewer"))""",
            ),
    )
    writeKotlin(
        project = project,
        module = "samples/viewer/ui",
        file = "ViewerUi",
        text =
            """
            package com.example.sample.viewer.ui

            import com.example.sample.viewer.Viewer

            public class ViewerUi {
                public fun title(): String = Viewer().show("hello")
            }
            """,
    )
}

private fun writeBom(project: TestProject) {
    val artifacts =
        listOf(
            "lib-parse",
            "feature-parse",
            "feature-parse-in-facade",
            "feature-parse-domain-internal",
            "shared-parse-internal",
            "shared-parse-in-facade-internal",
            "shared-parse-domain-internal",
            "core-model",
            "lib-render",
            "feature-render",
            "feature-render-in-facade",
            "feature-render-domain-internal",
            "feature-render-out-render-internal",
            "infra-draw-internal",
        )
    project.write(
        path = "bom/build.gradle.kts",
        text = bom(artifacts = artifacts.map { "com.example:$it:1.0" }),
    )
}

private fun writeKotlin(
    project: TestProject,
    module: String,
    file: String,
    text: String,
) {
    project.write(path = "$module/src/main/kotlin/$file.kt", text = text.trimIndent())
}

private fun publishedJvmModule(dependencies: String = ""): String =
    """
    import org.gradle.api.publish.maven.MavenPublication

    plugins {
        id("org.jetbrains.kotlin.jvm")
        id("maven-publish")
        id("knotary.lint")
    }
    group = "com.example"
    version = "1.0"
    dependencies {
        $dependencies
    }
    publishing {
        publications {
            create<MavenPublication>("maven") {
                from(components["java"])
            }
        }
        repositories {
            maven {
                name = "trial"
                url = uri(rootProject.layout.projectDirectory.dir("repo"))
            }
        }
    }
    """.trimIndent()

internal fun bom(artifacts: List<String>): String =
    """
    plugins { id("java-platform") }
    group = "com.example"
    version = "1.0"
    dependencies {
        constraints {
            ${artifacts.joinToString(separator = "\n") { "api(\"$it\")" }}
        }
    }
    """.trimIndent()

internal fun jvmModule(
    group: String,
    version: String,
    dependencies: String = "",
): String =
    """
    plugins {
        id("org.jetbrains.kotlin.jvm")
        id("knotary.lint")
    }
    group = "$group"
    version = "$version"
    dependencies {
        $dependencies
    }
    """.trimIndent()
