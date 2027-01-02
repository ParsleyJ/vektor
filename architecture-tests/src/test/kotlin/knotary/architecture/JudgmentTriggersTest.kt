package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.TRIGGER
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal object JudgmentTriggers {
    private const val VIEW_MODEL: String = "androidx.lifecycle.ViewModel"
    private const val SCOPE: String = "kotlinx.coroutines.CoroutineScope"

    fun injectedViewModelScopes(files: List<KoFileDeclaration>): List<Offence> {
        val declared =
            files
                .filterNot { file -> ScopeHelpers.isTestFile(file = file) }
                .flatMap { file ->
                    file.classes(includeNested = true, includeLocal = false).map { cls -> cls to file }
                }
        val byName =
            declared
                .mapNotNull { (cls, _) -> cls.fullyQualifiedName?.let { name -> name to cls } }
                .toMap()
        return declared
            .filter { (cls, file) -> isViewModel(cls = cls, file = file, byName = byName, seen = emptySet()) }
            .filter { (cls, file) -> launchesOnInjectedScope(cls = cls, file = file) }
            .map { (cls, file) ->
                Offence(
                    path = ScopeHelpers.relPath(file = file),
                    what = "UI-05 '${cls.name}' launches on an injected scope",
                )
            }
    }

    /** A ViewModel directly, or through a base class the project declares, which may extend one in turn. */
    private fun isViewModel(
        cls: KoClassDeclaration,
        file: KoFileDeclaration,
        byName: Map<String, KoClassDeclaration>,
        seen: Set<String>,
    ): Boolean {
        val names = TypeNames(file = file, declared = emptySet())
        return cls.parents().any { parent ->
            val resolved = names.resolve(word = parent.name.substringBefore(delimiter = '<'))
            when {
                resolved == VIEW_MODEL -> true

                resolved in seen -> false

                else ->
                    byName[resolved]?.let { base ->
                        isViewModel(
                            cls = base,
                            file = base.containingFile,
                            byName = byName,
                            seen = seen + resolved,
                        )
                    } == true
            }
        }
    }

    private fun launchesOnInjectedScope(
        cls: KoClassDeclaration,
        file: KoFileDeclaration,
    ): Boolean {
        val names = TypeNames(file = file, declared = emptySet())
        val scopeNames =
            cls.constructors
                .flatMap { constructor -> constructor.parameters }
                .filter { parameter -> names.resolve(word = parameter.type.text) == SCOPE }
                .map { parameter -> parameter.name }
        val source = Blank.strip(source = cls.text)
        return scopeNames.any { name ->
            val escaped = Regex.escape(literal = name)
            Regex(pattern = """\b$escaped\s*\.\s*(launch|async)\s*[({]""")
                .containsMatchIn(input = source) ||
                Regex(pattern = """\b(launchIn|stateIn|shareIn)\s*\(\s*(\w+\s*=\s*)?$escaped\b""")
                    .containsMatchIn(input = source)
        }
    }

    fun nullableEntryPoints(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filterNot { ScopeHelpers.isTestFile(file = it) }
            .flatMap { file ->
                val zone = ScopeHelpers.classifyFile(file = file)?.zone
                val path = ScopeHelpers.relPath(file = file)
                file
                    .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
                    .filter { ScopeHelpers.isPublic(declaration = it) }
                    .flatMap { declaration ->
                        val functions =
                            declaration
                                .functions(includeNested = false)
                                .filter { function ->
                                    ScopeHelpers.isPublic(declaration = function) &&
                                        function.returnType
                                            ?.text
                                            ?.trim()
                                            ?.endsWith(suffix = "?") == true &&
                                        (
                                            (
                                                zone == Zone.DOMAIN && function.name == "invoke" &&
                                                    function.hasOperatorModifier
                                            ) ||
                                                declaration.name.endsWith(suffix = "Facade")
                                        )
                                }.map { function ->
                                    Offence(
                                        path = path,
                                        what = "K-06 nullable entry point '${declaration.name}.${function.name}'",
                                    )
                                }
                        val properties =
                            if (declaration.name.endsWith(suffix = "Facade")) {
                                declaration
                                    .properties(includeNested = false)
                                    .filter { property ->
                                        ScopeHelpers.isPublic(declaration = property) &&
                                            property.type
                                                ?.text
                                                ?.trim()
                                                ?.endsWith(suffix = "?") == true
                                    }.map { property ->
                                        Offence(
                                            path = path,
                                            what = "K-06 nullable entry point '${declaration.name}.${property.name}'",
                                        )
                                    }
                            } else {
                                emptyList()
                            }
                        functions + properties
                    }
            }
}

class JudgmentTriggersTest {
    @Test
    @Tag(TRIGGER)
    fun `UI-05 a ViewModel launching on an injected scope needs a verdict`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.isNotEmpty(), message = "UI-05 scanned no files")
        assertNone(
            rule = "UI-05: a ViewModel launching on an injected scope needs a verdict",
            offences = JudgmentTriggers.injectedViewModelScopes(files = files),
            where = ".claude/rules/pack-compose-ui.md",
        )
    }

    @Test
    @Tag(TRIGGER)
    fun `K-06 public entry points returning nullable values need a verdict`() {
        val files = ScopeHelpers.productionFiles()
        assertTrue(actual = files.isNotEmpty(), message = "K-06 scanned no files")
        assertNone(
            rule = "K-06: nullable public entry points need a verdict",
            offences = JudgmentTriggers.nullableEntryPoints(files = files),
            where = ".claude/rules/kotlin-contracts.md",
        )
    }

    @Test
    fun `TS-03 K-06 finds nullable public entry points, not nullable internals`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/domain",
            path = "Calls.kt",
            content =
                """
                class Load { operator fun invoke(): String? = null }
                class Clean { operator fun invoke(): String = "" }
                private class Hidden { operator fun invoke(): String? = null }
                class Stream { operator fun invoke(): Flow<String?> = TODO() }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = JudgmentTriggers.nullableEntryPoints(files = files)
        assertEquals(expected = 1, actual = found.size)
    }

    @Test
    fun `TS-03 K-06 a public facade return needs an exact verdict`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-example/in-facade",
            path = "ExampleFacade.kt",
            content =
                """
                interface ExampleFacade {
                    fun find(): String?
                    fun stream(): Flow<String?>
                }
                interface Other { fun find(): String? }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = JudgmentTriggers.nullableEntryPoints(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "K-06: verdict", offences = found, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        pair =
                            found.single().path to
                                Known.Entry(
                                    count = 1,
                                    why = "ExampleFacade.find stays nullable, approved by Test 2026-12-30",
                                ),
                    ),
            )
        ledger.assertNone(rule = "K-06: verdict", offences = found, where = "rules")
    }

    @Test
    fun `TS-03 UI-05 flags a ViewModel launching on an injected scope`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/in-presentation",
            path = "Screen.kt",
            content =
                """
                import androidx.lifecycle.ViewModel
                import kotlinx.coroutines.CoroutineScope
                import kotlinx.coroutines.launch
                class Screen(private val scope: CoroutineScope) : ViewModel() {
                    fun start() { scope.launch { } }
                }
                class Plain(private val scope: CoroutineScope) {
                    fun start() { scope.launch { } }
                }
                class Clean(private val scope: CoroutineScope) : ViewModel()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 1, actual = JudgmentTriggers.injectedViewModelScopes(files = files).size)
    }

    @Test
    fun `TS-03 UI-05 flags launchIn on the injected scope, and a ViewModel with a project base class`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/in-presentation",
            path = "Screen.kt",
            content =
                """
                import androidx.lifecycle.ViewModel
                import kotlinx.coroutines.CoroutineScope
                import kotlinx.coroutines.flow.Flow
                import kotlinx.coroutines.flow.launchIn
                import kotlinx.coroutines.flow.onEach
                import kotlinx.coroutines.flow.shareIn
                import kotlinx.coroutines.flow.stateIn
                open class BaseScreen : ViewModel()
                class LaunchScreen(private val scope: CoroutineScope) : BaseScreen() {
                    fun start(flow: Flow<Int>) { flow.onEach { }.launchIn(scope) }
                }
                class StateScreen(private val scope: CoroutineScope) : ViewModel() {
                    fun start(flow: Flow<Int>) { flow.stateIn(scope) }
                }
                class ShareScreen(private val scope: CoroutineScope) : ViewModel() {
                    fun start(flow: Flow<Int>) { flow.shareIn(scope) }
                }
                class Plain(private val scope: CoroutineScope) {
                    fun start(flow: Flow<Int>) { flow.onEach { }.launchIn(scope) }
                }
                class Clean(private val scope: CoroutineScope) : ViewModel()
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = JudgmentTriggers.injectedViewModelScopes(files = files)
        val names =
            found
                .map { offence ->
                    offence.what.substringAfter(delimiter = '\'').substringBefore(delimiter = '\'')
                }.toSet()
        assertEquals(expected = setOf("LaunchScreen", "StateScreen", "ShareScreen"), actual = names)
    }

    @Test
    fun `TS-03 K-06 flags a nullable property of a public facade, not of other types`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-example/in-facade",
            path = "ExampleFacade.kt",
            content =
                """
                interface ExampleFacade {
                    val current: String?
                    val title: String
                    fun find(): String
                }
                interface Other { val current: String? }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = JudgmentTriggers.nullableEntryPoints(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertTrue(actual = "ExampleFacade.current" in found.single().what, message = found.single().what)
    }

    @Test
    fun `TS-03 UI-05 accepts an exact verdict for async`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-example/in-presentation",
            path = "Screen.kt",
            content =
                """
                import androidx.lifecycle.ViewModel
                import kotlinx.coroutines.CoroutineScope
                class Screen(private val scope: CoroutineScope) : ViewModel() {
                    fun start() { scope.async { } }
                }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = JudgmentTriggers.injectedViewModelScopes(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "UI-05: verdict", offences = found, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        pair =
                            found.single().path to
                                Known.Entry(count = 1, why = "Screen keeps the job, approved by Test 2026-12-30"),
                    ),
            )
        ledger.assertNone(rule = "UI-05: verdict", offences = found, where = "rules")
    }
}
