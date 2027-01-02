package knotary.architecture

import knotary.buildlogic.rules.Cookbook
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * `GV-03`: `docs/cookbook.md` is generated from the samples' KDoc; `WrittenFilesTest` fails when the committed file
 * differs from what the generator renders.
 */
class CookbookTest {
    @Test
    fun `TS-03 GV-03 the cookbook generator takes recipe KDoc in order`(
        @TempDir dir: File,
    ) {
        writeRecipe(
            root = dir,
            module = "cookbook/second",
            heading = "## 2. Second Recipe",
            body = "```text\nval two = 2\n```",
        )
        writeRecipe(
            root = dir,
            module = "cookbook/first",
            heading = "## 1. First Recipe",
            body = "Read the first recipe.",
        )
        writeRecipe(
            root = dir,
            module = "cookbook/first",
            heading = "",
            body = "A plain explanation, not a recipe.",
            name = "NotARecipe.kt",
        )
        writeSettings(root = dir, modules = listOf("first", "second"))

        val expected = Cookbook.expected(root = dir)

        assertEquals(expected = Cookbook.HEADER, actual = expected.lines().first())
        assertTrue(actual = "## 1. First Recipe" in expected, message = expected)
        assertTrue(actual = "## 2. Second Recipe" in expected, message = expected)
        assertTrue(actual = "val two = 2" in expected, message = expected)
        assertTrue(actual = "A plain explanation, not a recipe." !in expected, message = expected)
        assertTrue(
            actual =
                expected.indexOf(string = "## 1. First Recipe") <
                    expected.indexOf(string = "## 2. Second Recipe"),
            message = expected,
        )
    }

    @Test
    fun `TS-03 GV-03 a sample folder that the build does not include fails`(
        @TempDir dir: File,
    ) {
        writeRecipe(root = dir, module = "cookbook/one", heading = "## 1. One", body = "Body.")
        writeSettings(root = dir, modules = listOf(element = "other"))

        val failure = assertFailsWith<IllegalArgumentException> { Cookbook.expected(root = dir) }

        assertTrue(actual = ":cookbook:one" in failure.message.orEmpty(), message = failure.message)
    }

    @Test
    fun `TS-03 GV-03 a sample without a numbered recipe fails`(
        @TempDir dir: File,
    ) {
        writeRecipe(root = dir, module = "cookbook/plain", heading = "", body = "Just code.", name = "Plain.kt")
        writeSettings(root = dir, modules = listOf(element = "plain"))

        val missing = assertFailsWith<IllegalArgumentException> { Cookbook.expected(root = dir) }
        assertTrue(actual = ":cookbook:plain" in missing.message.orEmpty(), message = missing.message)

        File(dir, "cookbook/plain").deleteRecursively()
        writeRecipe(
            root = dir,
            module = "cookbook/numberless",
            heading = "## Keyed pool",
            body = "Body.",
            name = "Pool.kt",
        )
        writeSettings(root = dir, modules = listOf(element = "numberless"))
        val numberless = assertFailsWith<IllegalArgumentException> { Cookbook.expected(root = dir) }
        assertTrue(actual = "## Keyed pool" in numberless.message.orEmpty(), message = numberless.message)
    }

    @Test
    fun `TS-03 GV-03 a sample heading after the first line fails`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "cookbook/late",
            path = "knotary/app/Late.kt",
            content =
                """
                package knotary.app

                /**
                 * An explanation first.
                 *
                 * ## 1. Late Recipe
                 */
                internal object Late
                """.trimIndent(),
        )
        writeSettings(root = dir, modules = listOf(element = "late"))

        val failure = assertFailsWith<IllegalArgumentException> { Cookbook.expected(root = dir) }

        assertTrue(
            actual = "must start with a numbered heading" in failure.message.orEmpty(),
            message = failure.message,
        )
    }

    @Test
    fun `TS-03 GV-03 a kotlin block in the cookbook comes from compiled code`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "cookbook/handwritten",
            path = "knotary/app/Handwritten.kt",
            content =
                """
                package knotary.app

                /**
                 * ## 1. Handwritten
                 *
                 * ```kotlin
                 * val madeUp = true
                 * ```
                 */
                internal object Handwritten
                """.trimIndent(),
        )
        writeSettings(root = dir, modules = listOf(element = "handwritten"))

        val failure = assertFailsWith<IllegalArgumentException> { Cookbook.expected(root = dir) }
        assertTrue(actual = "hand-written Kotlin block" in failure.message.orEmpty(), message = failure.message)

        File(dir, "cookbook/handwritten").deleteRecursively()
        writeRecipe(
            root = dir,
            module = "cookbook/compiled",
            heading = "## 1. Compiled",
            body = "Read the sample.",
            name = "Compiled.kt",
            declaration = "internal object Compiled {\n    const val VALUE: Int = 1\n}",
        )
        writeSettings(root = dir, modules = listOf(element = "compiled"))
        val expected = Cookbook.expected(root = dir)

        assertTrue(
            actual =
                "```kotlin\npackage knotary.app\n\ninternal object Compiled {\n    const val VALUE: Int = 1\n}\n```" in
                    expected,
            message = expected,
        )
    }

    @Test
    fun `TS-03 GV-03 the shared cookbook include regex accepts app and library layouts`() {
        val includes =
            listOf(
                """include(":cookbook:domain")""",
                """include(":samples:cookbook:domain")""",
                """include(":cookbook:${'$'}sample")""",
                """include(":samples:cookbook:${'$'}{it.name}")""",
            )

        assertEquals(
            expected = includes,
            actual = includes.filter { include -> Cookbook.SAMPLE_INCLUDE.containsMatchIn(input = include) },
        )
        assertEquals(
            expected = listOf("domain", "domain", "${'$'}sample", "${'$'}{it.name}"),
            actual =
                includes.map { include ->
                    Cookbook.SAMPLE_INCLUDE
                        .find(input = include)
                        ?.groupValues
                        ?.get(index = 2)
                },
        )
    }

    @Test
    fun `TS-03 GV-03 a library sample that the build does not include fails naming samples cookbook`(
        @TempDir dir: File,
    ) {
        writeRecipe(root = dir, module = "cookbook/one", heading = "## 1. One", body = "Body.")
        dir.resolve(relative = "settings.gradle.kts").writeText(text = """include(":samples:cookbook:other")""" + "\n")

        val failure = assertFailsWith<IllegalArgumentException> { Cookbook.expected(root = dir) }

        assertTrue(actual = ":samples:cookbook:one" in failure.message.orEmpty(), message = failure.message)
    }

    @Test
    fun `TS-03 GV-03 the cookbook writer runs on the library samples layout`(
        @TempDir dir: File,
    ) {
        writeRecipe(
            root = dir,
            module = "cookbook/first",
            heading = "## 1. First Recipe",
            body = "Read the first recipe.",
        )
        writeLibrarySettings(root = dir)

        Class
            .forName("knotary.buildlogic.rules.WriteCookbookKt")
            .getMethod("main", Array<String>::class.java)
            .invoke(null, arrayOf(dir.absolutePath))
        val written = File(dir, "docs/cookbook.md").readText()

        assertEquals(expected = Cookbook.HEADER, actual = written.lines().first())
        assertTrue(actual = "## 1. First Recipe" in written, message = written)
    }

    @Test
    fun `TS-03 GV-03 nested samples are included in app and library layouts`(
        @TempDir dir: File,
    ) {
        writeRecipe(root = dir, module = "cookbook/group/one", heading = "## 1. One", body = "Body.")
        for (prefix in listOf(":cookbook", ":samples:cookbook")) {
            File(dir, "settings.gradle.kts").writeText(text = """include("$prefix:group:one")""")
            assertTrue(actual = "## 1. One" in Cookbook.expected(root = dir))
        }
    }

    private fun writeLibrarySettings(root: File) {
        root.resolve(relative = "settings.gradle.kts").writeText(
            text =
                """
                include(":samples", ":samples:cookbook")
                project(":samples:cookbook").projectDir = file("cookbook")
                file("cookbook").listFiles().orEmpty().filter { it.resolve("build.gradle.kts").isFile }.forEach {
                    include(":samples:cookbook:${'$'}{it.name}")
                    project(":samples:cookbook:${'$'}{it.name}").projectDir = it
                }
                """.trimIndent() + "\n",
        )
    }

    private fun writeSettings(
        root: File,
        modules: List<String>,
    ) {
        root.resolve(relative = "settings.gradle.kts").writeText(
            text = modules.joinToString(separator = "\n") { """include(":cookbook:$it")""" } + "\n",
        )
    }

    private fun writeRecipe(
        root: File,
        module: String,
        heading: String,
        body: String,
        name: String = "Recipe.kt",
        declaration: String = "internal object Marker",
    ) {
        val doc =
            if (heading.isEmpty()) {
                "/**\n * $body\n */"
            } else {
                "/**\n * $heading\n *\n * $body\n */"
            }
        writeFixture(
            root = root,
            module = module,
            path = "knotary/app/$name",
            content = "package knotary.app\n\n$doc\n$declaration\n",
        )
        File(root, module).resolve(relative = "build.gradle.kts").writeText(text = "// sample\n")
    }
}
