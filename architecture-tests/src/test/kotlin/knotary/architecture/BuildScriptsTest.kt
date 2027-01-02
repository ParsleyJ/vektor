package knotary.architecture

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The rules for `*.kts` files, also those of build-logic. Konsist doesn't read them. */
internal object BuildScriptChecks {
    /** `group:name:version` in any string but a program's arguments. A path of modules has no dot, a time no letter. */
    private val COORDINATES: Regex =
        listOf(
            """[A-Za-z][\w.-]*:[^":\s]+:(\d+([.@:-][^"]*)?|\+|latest\.\w+|[\[(\]][^"]*)""",
            """[A-Za-z][\w-]*\.[\w.-]+:[^":\s]+:\$(?!\{libs\.)[^"]*""",
        ).joinToString(separator = "|", prefix = """(?<![aA]rgs?\s?\([^()]{0,200})"(""", postfix = """)"""").toRegex()
    private val VERSION: Regex =
        listOf(
            """\b(version|strictly|prefer)\s*\(?\s*(version\s*=\s*)?"[^"]+"""",
            """\bkotlin\s*\([^(),]+,[^(),"]*"[^"]+"""",
        ).joinToString(separator = "|").toRegex()

    public fun checkNoInlineGradleVersions(repoRoot: File): List<Offence> =
        scripts(repoRoot = repoRoot).filter { it.name.endsWith(suffix = ".gradle.kts") }.flatMap { file ->
            val code = Blank.strip(source = file.readText(), keepStrings = true)
            val versions =
                if (file.name == "settings.gradle.kts") {
                    emptySequence() // its own plugins can't take theirs from the catalog
                } else {
                    VERSION.findAll(input = code)
                }
            (COORDINATES.findAll(input = code) + versions).map {
                val msg = "inline version '${it.value}' (pin in gradle/libs.versions.toml)"
                Offence(path = file.relativeTo(base = repoRoot).path, what = msg)
            }
        }

    public fun checkNoSuppression(repoRoot: File): List<Offence> =
        scripts(repoRoot = repoRoot).flatMap { file ->
            val path = file.relativeTo(base = repoRoot).path
            GuardrailChecks.suppressionsIn(source = file.readText()).map { Offence(path = path, what = it) }
        }

    /** Without other checkouts of this repository in hidden folders, and without planted offences. */
    public fun scripts(repoRoot: File): List<File> =
        repoRoot
            .walkTopDown()
            .onEnter { !isBuiltOrHidden(folder = it.relativeTo(base = repoRoot).invariantSeparatorsPath) }
            .filter { it.extension == "kts" && "/src/test/resources/" !in it.invariantSeparatorsPath }
            .toList()

    private fun isBuiltOrHidden(folder: String): Boolean =
        folder.substringAfterLast(delimiter = '/').startsWith(char = '.') || ScopeHelpers.isBuilt(path = "$folder/")
}

class BuildScriptsTest {
    @Test
    fun `KM-03 zero inline dependency versions in build gradle kts`() {
        assertNone(
            rule = "KM-03: Pin all dependency versions in gradle/libs.versions.toml",
            offences = BuildScriptChecks.checkNoInlineGradleVersions(repoRoot = locateRepoRoot()),
            where = ".claude/rules/gradle-build.md",
        )
    }

    @Test
    fun `FV-04 the checks see the scripts of build-logic too`() {
        val root = locateRepoRoot()
        val seen = BuildScriptChecks.scripts(repoRoot = root).map { it.relativeTo(base = root).invariantSeparatorsPath }
        assertTrue(actual = seen.containsAll(elements = listOf("build.gradle.kts", "build-logic/build.gradle.kts")))
    }

    @Test
    fun `TS-03 GL-05 catches a suppression in every script but planted ones and other checkouts`(
        @TempDir dir: File,
    ) {
        val scripts =
            listOf(
                "settings.gradle.kts",
                "core-a/build.gradle.kts",
                "build-logic/build.gradle.kts",
                "build-logic/src/main/kotlin/own.gradle.kts",
                "build-logic/src/main/kotlin/build/own.gradle.kts",
                "tools/draw.main.kts",
            )
        val others =
            listOf(
                ".claude/worktrees/old/build.gradle.kts",
                "core-a/build/tmp/build.gradle.kts",
                "build-logic/src/test/resources/planted/build.gradle.kts",
            )
        for (path in scripts + others) {
            dir.resolve(relative = path).apply { parentFile.mkdirs() }.writeText(
                text = "// @Suppress(\"a\")\n@file:Suppress(\"UnstableApiUsage\")\nval text = \"@Suppress\"\n",
            )
        }
        val found = BuildScriptChecks.checkNoSuppression(repoRoot = dir)
        assertEquals(
            expected = scripts.map { "$it: Suppress at line 2" }.toSet(),
            actual = found.map { "${it.path}: ${it.what}" }.toSet(),
        )
    }

    @Test
    fun `TS-03 KM-03 catches a version outside the catalog`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = "build.gradle.kts").writeText(text = PLANTED.trimIndent())
        dir.resolve(relative = ".claude/worktrees/old").mkdirs()
        dir.resolve(relative = ".claude/worktrees/old/build.gradle.kts").writeText(text = """id("a") version "7.0"""")

        // no catalog reaches a settings file's own plugins
        dir.resolve(relative = "settings.gradle.kts").writeText(
            text =
                """
                plugins { id("org.acme.settings") version "0.1" }
                buildscript { dependencies { classpath("org.acme:script:0.2") } }
                include("sample:shared:ui", "sample:shared:3d")
                """.trimIndent(),
        )
        val buildSrc = dir.resolve(relative = "build-logic/buildSrc").apply { mkdirs() }
        buildSrc.resolve(relative = "build.gradle.kts").writeText(text = """id("b") version "8.0"""")

        val found = BuildScriptChecks.checkNoInlineGradleVersions(repoRoot = dir)
        assertEquals(
            expected =
                setOf("4.0", "5.0", "5.1", "3.0", "6.0", "6.1", "8.0") +
                    listOf(
                        "paint:1.0",
                        "bom:2.0-rc1",
                        "named:1.1",
                        "quoted:1.2",
                        "added:1.3",
                        "native-\$host:1.4",
                        "any:+",
                        "newest:latest.release",
                        "range:[1.0,2.0)",
                        "dye:23",
                        "script:0.2",
                    ).map { "org.acme:$it" },
            actual =
                found
                    .map { it.what.substringBeforeLast(delimiter = '"').substringAfterLast(delimiter = '"') }
                    .toSet(),
        )
    }

    private companion object {
        const val PLANTED: String =
            """
            plugins { alias(libs.plugins.kotlin) }
            // implementation("org.acme:old:1.0")
            /* id("org.acme.old") version "1.0" */
            version = "2.0"
            dependencies {
                implementation(project(":core-a:in-3d"))
                implementation(kotlin("reflect"))
                implementation("org.acme:from-the-platform")
                api(libs.acme)
                implementation("org.acme:paint:1.0")
                commonMainApi(platform("org.acme:bom:2.0-rc1"))
                implementation(kotlin("test", "4.0"))
                implementation(libs.acme) { version { strictly("5.0"); prefer("5.1") } }
                implementation(dependencyNotation = "org.acme:named:1.1")
                "implementation"("org.acme:quoted:1.2")
                add("implementation", "org.acme:added:1.3")
                implementation("org.acme:native-${'$'}host:1.4")
                implementation("org.acme:native-${'$'}host:${'$'}{libs.versions.acme.get()}")
                implementation("org.acme:any:+")
                implementation("org.acme:newest:latest.release")
                implementation("org.acme:range:[1.0,2.0)")
            }
            val dye = "org.acme:dye:23"
            val noon = "12:30:00"
            plugins { id("org.acme.paint") version "3.0" }
            plugins { id("org.acme.ink").version("6.0") }
            plugins { id(id = "org.acme.wax").version(version = "6.1") }
            tasks.register<JavaExec>("draw") { args("a:b:1", "a:b:2") }
            """
    }
}
