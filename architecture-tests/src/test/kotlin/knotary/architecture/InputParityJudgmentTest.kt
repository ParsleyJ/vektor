package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import knotary.buildlogic.TRIGGER
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** UI-06 input parity: the hover/focus APIs, and the mouse-and-touch test that clears a use. */
internal object InputParityJudgment {
    /** One hover/focus API: the import that brings it, and the pattern that shows its use. */
    private data class HoverApi(
        val member: String,
        val packageName: String,
        val pattern: Regex,
        val word: String,
    )

    private val apis =
        listOf(
            HoverApi(
                member = "hoverable",
                packageName = "androidx.compose.foundation",
                pattern = Regex(pattern = """\bhoverable\s*\("""),
                word = "hoverable",
            ),
            HoverApi(
                member = "collectIsHoveredAsState",
                packageName = "androidx.compose.foundation.interaction",
                pattern = Regex(pattern = """\bcollectIsHoveredAsState\s*\("""),
                word = "collectIsHoveredAsState",
            ),
            HoverApi(
                member = "PointerEventType",
                packageName = "androidx.compose.ui.input.pointer",
                pattern = Regex(pattern = """\bPointerEventType\.(Enter|Exit)\b"""),
                word = "PointerEventType.Enter/Exit",
            ),
            HoverApi(
                member = "onFocusChanged",
                packageName = "androidx.compose.ui.focus",
                pattern = Regex(pattern = """\bonFocusChanged\s*[({]"""),
                word = "onFocusChanged",
            ),
            HoverApi(
                member = "onFocusEvent",
                packageName = "androidx.compose.ui.focus",
                pattern = Regex(pattern = """\bonFocusEvent\s*[({]"""),
                word = "onFocusEvent",
            ),
        )

    /** One hover/focus use: the file, the composable it sits in (null outside any), and the APIs matched. */
    data class Use(
        val file: KoFileDeclaration,
        val target: String?,
        val apis: List<String>,
    )

    /** Every hover/focus use in the production files. */
    fun uses(files: List<KoFileDeclaration>): List<Use> =
        files.filterNot { ScopeHelpers.isTestFile(file = it) }.flatMap { file -> usesIn(file = file) }

    /** The offence a use is. */
    fun offence(use: Use): Offence {
        val apis = use.apis.joinToString(separator = ", ") { api -> "'$api'" }
        val what =
            if (use.target == null) {
                "UI-06 $apis used outside a composable"
            } else {
                "UI-06 '${use.target}' uses $apis (hover or focus)"
            }
        return Offence(path = ScopeHelpers.relPath(file = use.file), what = what)
    }

    /**
     * Whether a test of the same module drives the use's composable with both mouse and touch, all three names in
     * one test function. A use inside a private composable is cleared by a test of its public caller in the same
     * file, which is the name a test can speak. A use outside a composable is cleared by a non-private composable of
     * the module that calls that helper, directly or through other functions.
     */
    fun proven(
        use: Use,
        files: List<KoFileDeclaration>,
    ): Boolean {
        val module = ScopeHelpers.classifyFile(file = use.file)?.path ?: return false
        val names = clearNames(use = use, files = files)
        return files
            .filter { ScopeHelpers.isTestFile(file = it) }
            .filter { ScopeHelpers.classifyFile(file = it)?.path == module }
            .flatMap { test -> testFunctions(test = test) }
            .any { fn ->
                val code = Blank.strip(source = fn.text)
                "performMouseInput" in code &&
                    "performTouchInput" in code &&
                    names.any { name ->
                        Regex(pattern = """\b${Regex.escape(literal = name)}\b""").containsMatchIn(input = code)
                    }
            }
    }

    /** The functions of a test file: its own, and the members of the classes it declares. */
    private fun testFunctions(test: KoFileDeclaration): List<KoFunctionDeclaration> =
        test.functions(includeNested = false, includeLocal = false) +
            test
                .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
                .flatMap { declaration -> declaration.functions(includeNested = true, includeLocal = false) }

    /** The names a test may speak for a use: its composable, or its public callers when that one is private. */
    private fun clearNames(
        use: Use,
        files: List<KoFileDeclaration>,
    ): Set<String> {
        val target = use.target ?: return helperCallers(use = use, files = files)
        val all = composables(file = use.file).associateBy { fn -> fn.name }
        val names = mutableSetOf(target)
        val fn = all[target]
        if (fn != null && ScopeHelpers.isPrivate(declaration = fn)) {
            for (caller in use.file.functions(includeNested = true, includeLocal = false)) {
                if (caller.name != target && !ScopeHelpers.isPrivate(declaration = caller) &&
                    Regex(pattern = """\b${Regex.escape(literal = target)}\b""")
                        .containsMatchIn(input = Blank.strip(source = caller.text))
                ) {
                    names += caller.name
                }
            }
        }
        return names
    }

    /**
     * Non-private composables of the module that reach a function of the use's file holding the hover/focus use,
     * following calls through the other functions of the module.
     */
    private fun helperCallers(
        use: Use,
        files: List<KoFileDeclaration>,
    ): Set<String> {
        val module = ScopeHelpers.classifyFile(file = use.file)?.path ?: return emptySet()
        val matched = matchedApis(file = use.file)
        val helpers =
            use.file
                .functions(includeNested = true, includeLocal = false)
                .filter { fn ->
                    matched.any { api -> api.pattern.containsMatchIn(input = Blank.strip(source = fn.text)) }
                }.map { fn -> fn.name }
                .toSet()
        if (helpers.isEmpty()) {
            return emptySet()
        }
        val moduleFiles =
            files.filter { file ->
                !ScopeHelpers.isTestFile(file = file) && ScopeHelpers.classifyFile(file = file)?.path == module
            }
        val reached = reachedNames(helpers = helpers, files = moduleFiles)
        return moduleFiles
            .flatMap { file -> composables(file = file) }
            .filter { fn -> !ScopeHelpers.isPrivate(declaration = fn) && fn.name in reached }
            .map { fn -> fn.name }
            .toSet()
    }

    /** Every function name that refers, directly or through other functions of [files], to one of [helpers]. */
    private fun reachedNames(
        helpers: Set<String>,
        files: List<KoFileDeclaration>,
    ): Set<String> {
        val bodies = mutableMapOf<String, StringBuilder>()
        for (file in files) {
            for (fn in file.functions(includeNested = true, includeLocal = false)) {
                bodies
                    .getOrPut(key = fn.name) { StringBuilder() }
                    .append(Blank.strip(source = fn.text))
                    .append('\n')
            }
        }
        val reached = helpers.toMutableSet()
        var changed = true
        while (changed) {
            changed = false
            for ((name, body) in bodies) {
                if (name !in reached &&
                    reached.any { helper ->
                        Regex(pattern = """\b${Regex.escape(literal = helper)}\b""").containsMatchIn(input = body)
                    }
                ) {
                    reached += name
                    changed = true
                }
            }
        }
        return reached
    }

    private fun matchedApis(file: KoFileDeclaration): List<HoverApi> =
        apis.filter { api ->
            brings(file = file, api = api) &&
                api.pattern.containsMatchIn(input = Blank.strip(source = file.text))
        }

    /** The uses no proof clears: what the trigger asserts on. */
    fun unproven(files: List<KoFileDeclaration>): List<Offence> =
        uses(files = files).filterNot { proven(use = it, files = files) }.map { offence(use = it) }

    private fun usesIn(file: KoFileDeclaration): List<Use> {
        val code = Blank.strip(source = file.text)
        val matched =
            apis.filter { api -> brings(file = file, api = api) && api.pattern.containsMatchIn(input = code) }
        if (matched.isEmpty()) {
            return emptyList()
        }
        val screens =
            composables(file = file).filter { fn ->
                matched.any { api -> api.pattern.containsMatchIn(input = Blank.strip(source = fn.text)) }
            }
        return if (screens.isEmpty()) {
            listOf(element = Use(file = file, target = null, apis = matched.map { it.word }))
        } else {
            screens.map { fn ->
                val words = matched.filter { api -> api.pattern.containsMatchIn(input = Blank.strip(source = fn.text)) }
                Use(file = file, target = fn.name, apis = words.map { it.word })
            }
        }
    }

    /** The import or fully qualified name that brings [api] into [file]; an aliased import is not seen. */
    private fun brings(
        file: KoFileDeclaration,
        api: HoverApi,
    ): Boolean {
        val fqn = "${api.packageName}.${api.member}"
        return file.imports.any { imp -> !imp.isWildcard && imp.name == fqn } ||
            file.imports.any { imp -> imp.isWildcard && imp.name.removeSuffix(suffix = ".*") == api.packageName } ||
            fqn in Blank.strip(source = file.text)
    }

    private fun composables(file: KoFileDeclaration): List<KoFunctionDeclaration> =
        file
            .functions(includeNested = true, includeLocal = false)
            .filter { fn -> fn.annotations.any { it.name == "Composable" } }
}

class InputParityJudgmentTest {
    @Test
    @Tag(TRIGGER)
    fun `UI-06 hover or focus input needs a mouse and touch test or a verdict`() {
        val files = ScopeHelpers.allProjectFiles()
        assertTrue(actual = files.isNotEmpty(), message = "UI-06 scanned no files")
        assertNone(
            rule = "UI-06: hover or focus input needs a test with mouse and touch, or a verdict",
            offences = InputParityJudgment.unproven(files = files),
            where = ".claude/rules/pack-compose-ui.md",
        )
    }

    @Test
    fun `TS-03 UI-06 flags onFocusChanged and needs a verdict without a test`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Screen.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.focus.onFocusChanged
                @Composable fun NoteScreen() { Modifier.onFocusChanged { } }
                @Composable fun Plain() { }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val uses = InputParityJudgment.uses(files = files)
        assertEquals(expected = 1, actual = uses.size)
        assertEquals(expected = "NoteScreen", actual = uses.single().target)
        val offence = InputParityJudgment.offence(use = uses.single())
        assertTrue(actual = "onFocusChanged" in offence.what, message = offence.what)
        val unproven = InputParityJudgment.unproven(files = files)
        assertEquals(expected = 1, actual = unproven.size)
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "UI-06: verdict", offences = unproven, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        pair =
                            offence.path to
                                Known.Entry(
                                    count = 1,
                                    why = "NoteScreen keeps onFocusChanged, approved by Test 2026-12-30",
                                ),
                    ),
            )
        ledger.assertNone(rule = "UI-06: verdict", offences = listOf(element = offence), where = "rules")
    }

    @Test
    fun `TS-03 UI-06 gates each API on its import, and flags PointerEventType and hoverable`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Pointer.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.input.pointer.PointerEventType
                @Composable fun EnterScreen() { val type = PointerEventType.Enter }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Hover.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.foundation.hoverable
                @Composable fun HoverScreen() { Modifier.hoverable() }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Local.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                @Composable fun LocalScreen() { hoverable() }
                fun hoverable() { }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val uses = InputParityJudgment.uses(files = files)
        assertEquals(expected = setOf("EnterScreen", "HoverScreen"), actual = uses.map { it.target }.toSet())
        assertTrue(actual = uses.none { it.target == "LocalScreen" }, message = "no pointer import, no finding")
    }

    @Test
    fun `TS-03 UI-06 flags the real hoverable import and collectIsHoveredAsState`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Hover.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.ui.Modifier
                import androidx.compose.foundation.hoverable
                @Composable fun HoverScreen() { Modifier.hoverable() }
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-x/in-presentation",
            path = "Tooltip.kt",
            content =
                """
                import androidx.compose.runtime.Composable
                import androidx.compose.foundation.interaction.collectIsHoveredAsState
                @Composable fun TooltipScreen() { val hovered = collectIsHoveredAsState() }
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val uses = InputParityJudgment.uses(files = files)
        assertEquals(expected = setOf("HoverScreen", "TooltipScreen"), actual = uses.map { it.target }.toSet())
    }
}
