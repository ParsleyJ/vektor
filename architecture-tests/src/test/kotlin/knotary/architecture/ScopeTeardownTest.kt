package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Finds class-owned scopes without a matching cancellation in close (CT-09). */
internal object ScopeTeardownChecks {
    /** Reports each owned scope that close does not cancel. */
    fun check(files: List<KoFileDeclaration>): List<Offence> =
        files.flatMap { file ->
            val shadowed =
                file.imports
                    .filterNot { it.name in setOf("kotlinx.coroutines.CoroutineScope", "kotlinx.coroutines.MainScope") }
                    .map { it.alias?.name ?: it.name.substringAfterLast(delimiter = '.') }
                    .toSet()
            val aliases =
                file.imports
                    .filter { it.name in setOf("kotlinx.coroutines.CoroutineScope", "kotlinx.coroutines.MainScope") }
                    .mapNotNull { it.alias?.name }
                    .toList()
            file.classesAndObjects(includeNested = true).flatMap { declaration ->
                val names = (listOf("CoroutineScope", "MainScope") - shadowed) + aliases
                val owned =
                    declaration.properties(includeNested = false).filter { property ->
                        ownsScope(property = property, owner = declaration.text, names = names)
                    }
                val close =
                    declaration.functions(includeNested = false).filter {
                        it.name in setOf("close", "clear") && it.parameters.isEmpty()
                    }
                owned
                    .filterNot { property ->
                        close.any { function ->
                            cancels(property = property, source = function.text)
                        }
                    }.map { property ->
                        Offence(
                            path = ScopeHelpers.relPath(file = file),
                            what = "${declaration.name}.${property.name} is not cancelled",
                        )
                    }
            }
        }

    private fun ownsScope(
        property: KoPropertyDeclaration,
        owner: String,
        names: List<String>,
    ): Boolean {
        val text = Blank.strip(source = property.text)
        val value = text.substringAfter(delimiter = '=', missingDelimiterValue = "")
        val constructors =
            (
                names.map { name -> Regex.escape(literal = name) } +
                    """kotlinx\.coroutines\.(?:CoroutineScope|MainScope)"""
            ).joinToString(separator = "|")
        val propertyName = Regex.escape(literal = property.name)
        val assignment =
            Regex(pattern = """(?:^|[;{}\n])\s*(?:this\s*\.\s*)?$propertyName\s*=\s*(?:$constructors)\s*\(""")
        val delegated =
            Regex(pattern = """\bby\s+lazy(?:\s*\([^)]*\))?\s*\{[^}]*(?:$constructors)\s*\(""")
                .containsMatchIn(input = text)
        return (
            !value.trimStart().startsWith(prefix = "{") &&
                Regex(pattern = """(?<![\w.])(?:$constructors)\s*\(""").findAll(input = value).any { match ->
                    val prefix = value.substring(startIndex = 0, endIndex = match.range.first)
                    prefix.count { it == '(' } == prefix.count { it == ')' }
                }
        ) ||
            assignment.containsMatchIn(input = Blank.strip(source = owner)) || delegated
    }

    private fun cancels(
        property: KoPropertyDeclaration,
        source: String,
    ): Boolean {
        val body = Blank.strip(source = source)
        val name = Regex.escape(literal = property.name)
        val receiver = """(?:this\s*\.\s*)?$name"""
        val direct =
            Regex(
                pattern =
                    """(?<![\w.])$receiver\s*\??\.\s*""" +
                        """(?:coroutineContext\s*(?:\.\s*(?:job\s*\.\s*)?|\[\s*Job\s*]\s*\??\.\s*))?""" +
                        """cancel(?:AndJoin)?\s*\(""",
            ).findAll(input = body)
                .any { call ->
                    call.value.startsWith(prefix = "this") ||
                        !scopeShadowed(
                            prefix = body.substring(startIndex = 0, endIndex = call.range.first),
                            name = name,
                        )
                }
        val initializer = Blank.strip(source = property.value.orEmpty())
        val job =
            Regex(
                pattern = """\bCoroutineScope\s*\(\s*(\w+)\b""",
            ).find(input = initializer)?.groupValues?.get(index = 1)
        val alias =
            Regex(
                pattern = """\bval\s+(\w+)\s*=\s*$receiver\b""",
            ).find(input = body)?.groupValues?.get(index = 1)
        return direct ||
            listOfNotNull(job, alias).any {
                Regex(pattern = """\b${Regex.escape(literal = it)}\s*\??\.\s*cancel(?:AndJoin)?\s*\(""")
                    .containsMatchIn(input = body)
            }
    }

    private fun scopeShadowed(
        prefix: String,
        name: String,
    ): Boolean {
        val scopes = mutableListOf(StringBuilder())
        prefix.forEach { char ->
            when (char) {
                '{' -> scopes.add(element = StringBuilder())

                '}' ->
                    if (scopes.size > 1) {
                        scopes.removeAt(index = scopes.lastIndex)
                    }

                else -> scopes.last().append(char)
            }
        }
        val local = Regex(pattern = """\b(?:val|var)\s+$name\b""")
        val parameter = Regex(pattern = """^\s*(?:\w+\s*,\s*)*$name\s*->""")
        return scopes.any { local.containsMatchIn(input = it) || parameter.containsMatchIn(input = it) }
    }
}

class ScopeTeardownTest {
    @Test
    fun `CT-09 check names ownership shapes left to review`() {
        val rules = locateRepoRoot().resolve(relative = ".claude/rules/kotlin-contracts.md").readText()
        val section = rules.substringAfter(delimiter = "### CT-09").substringBefore(delimiter = "## Talkative")
        assertTrue(actual = "anonymous objects" in section && "top-level" in section && "delegation" in section)
    }

    @Test
    fun `CT-09 detects scopes within property initializers and assignments`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Owners.kt",
            content =
                """
                package planted
                class One { private val scope by lazy(LazyThreadSafetyMode.NONE) { MainScope() } }
                class Two { private val scope by lazy { kotlinx.coroutines.MainScope() } }
                class Three { private val scope = if (ui) MainScope() else CoroutineScope(io) }
                class Four { private val scope = given ?: CoroutineScope(SupervisorJob()) }
                class Five { private val scope = SupervisorJob().let { CoroutineScope(it + io) } }
                class Six { private val scope: CoroutineScope; init { scope = kotlinx.coroutines.MainScope() } }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 6, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `CT-09 does not treat named arguments as assignments`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Screen.kt",
            content =
                "package planted\nclass Screen(private val scope: CoroutineScope) " +
                    "{ private val engine = Engine(scope = CoroutineScope(io)) }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `CT-09 accepts context job and local scope alias cancellation`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Owners.kt",
            content =
                """
                package planted
                class Alias {
                    private val scope = MainScope()
                    fun close() { val current = scope; current?.cancel() }
                }
                class Context {
                    private val scope = MainScope()
                    fun close() { scope.coroutineContext[Job]?.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `CT-09 accepts nullable scopes and their own jobs`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Owners.kt",
            content =
                """
                package planted
                class Restarted {
                    private var scope: CoroutineScope? = null
                    fun start() { scope = CoroutineScope(io) }
                    fun close() { scope?.cancel(); scope = null }
                }
                class ByJob {
                    private val job = SupervisorJob()
                    private val scope = CoroutineScope(job + io)
                    fun close() { job.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `CT-09 accepts clear as teardown`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Session.kt",
            content =
                "package planted\nclass Session { private val scope = MainScope(); " +
                    "fun clear() { scope.cancel() } }",
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `CT-09 owned scopes are cancelled in close`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.isNotEmpty())
        assertNone(
            rule = "CT-09: An owned coroutine scope is cancelled in close",
            offences = ScopeTeardownChecks.check(files = files),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `TS-03 CT-09 flags an owned scope without teardown and passes a cancelled scope`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "ScopeOwners.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope = CoroutineScope(context)
                }
                class Closed : AutoCloseable {
                    private val scope = MainScope()
                    override fun close() { scope.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 finds a scope constructor imported under an alias`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Alias.kt",
            content =
                """
                package planted
                import kotlinx.coroutines.MainScope as newScope
                class Leaky { private val scope = newScope() }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 leaves a different imported MainScope alone`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Different.kt",
            content =
                """
                package planted
                import other.MainScope
                class Different { private val value = MainScope() }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 does not mistake a different owners scope for its own`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "DifferentOwner.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope = MainScope()
                    fun close() { other.scope.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 does not count a close overload as cleanup`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Overload.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope = MainScope()
                    fun close(other: Boolean) { scope.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 ignores a local scope shadowing the owned property`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Shadow.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope = MainScope()
                    fun close() { val scope = MainScope(); scope.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 finds a property assigned an owned scope in init`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Assigned.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope: CoroutineScope
                    init { scope = MainScope() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 leaves a lambda that creates scopes alone`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Factory.kt",
            content =
                """
                package planted
                class Factory { private val createScope = { MainScope() } }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 finds a lazily created owned scope`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Lazy.kt",
            content =
                """
                package planted
                class Leaky { private val scope by lazy { MainScope() } }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 1, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 leaves an unrelated constructor aliased to MainScope alone`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "AliasShadow.kt",
            content =
                """
                package planted
                import other.ScopeFactory as MainScope
                class Different { private val value = MainScope() }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 accepts cancellation of the owned coroutine context`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Context.kt",
            content =
                """
                package planted
                class Closed {
                    private val scope = MainScope()
                    fun close() { scope.coroutineContext.cancel() }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 sees qualified constructors in platform and JVM source sets but not comments`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "shared-notes/out-store", path = "Marker.kt", content = "package planted")
        val source =
            """
            package planted
            // val ignored = kotlinx.coroutines.MainScope()
            class Leaky {
                private val text = "val scope = kotlinx.coroutines.MainScope()"
                private val scope = kotlinx.coroutines.MainScope()
                fun close() { println("scope.cancel()") }
            }
            """.trimIndent()
        val sets = listOf("commonMain", "androidMain", "desktopMain", "iosMain", "main")
        sets.forEach { sourceSet ->
            dir
                .resolve(relative = "shared-notes/out-store/src/$sourceSet/kotlin/Owner.kt")
                .apply { parentFile.mkdirs() }
                .writeText(text = source)
        }
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = sets.size, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 checks actual owners and leaves expect declarations alone`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Owner.kt",
            content = "package planted\nexpect class Owner { fun close() }",
        )
        dir
            .resolve(relative = "shared-notes/out-store/src/androidMain/kotlin/Owner.kt")
            .apply { parentFile.mkdirs() }
            .writeText(
                text =
                    """
                    package planted
                    actual class Owner {
                        private val scope = MainScope()
                        actual fun close() { scope.cancel() }
                    }
                    """.trimIndent(),
            )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(expected = 0, actual = ScopeTeardownChecks.check(files = files).size)
    }

    @Test
    fun `TS-03 CT-09 resolves lambda parameters and later local declarations at each call`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/out-store",
            path = "Binding.kt",
            content =
                """
                package planted
                class Leaky {
                    private val scope = MainScope()
                    fun close() { listOf(MainScope()).forEach { scope -> scope.cancel() } }
                }
                class Closed {
                    private val scope = MainScope()
                    fun close() { scope.cancel(); val scope = MainScope(); println(scope) }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = files.isNotEmpty())
        assertEquals(
            expected = listOf(element = "Leaky.scope is not cancelled"),
            actual = ScopeTeardownChecks.check(files = files).map { it.what },
        )
    }
}
