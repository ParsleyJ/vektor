package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pack: compose-ui (UI-01, and with it LP-01). A project without that pack leaves out this file. */
internal object ComposeUiPackChecks {
    private val composeName = Regex(pattern = """\b(androidx|org\.jetbrains)\.compose\.[\w.]+""")
    private val drawing = listOf("graphics.", "geometry.", "text.", "unit.").map { "androidx.compose.ui.$it" }

    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        files.flatMap { file ->
            val info = ScopeHelpers.classifyFile(file = file) ?: return@flatMap emptyList()
            val allowed =
                info.zone == Zone.IN_PRESENTATION ||
                    info.tier == Tier.APP ||
                    info.tier == Tier.LIB ||
                    info.tier == Tier.SAMPLE ||
                    (info.tier == Tier.INFRA && info.isUiKit)
            if (allowed) {
                return@flatMap emptyList()
            }
            val allowedNames =
                if (info.zone == Zone.OUTBOUND) {
                    drawing
                } else {
                    emptyList()
                }
            // also full names, without an import: other libraries bring more of Compose along than a module names
            val badNames =
                composeName
                    .findAll(input = Blank.strip(source = file.text).replace(oldValue = "`", newValue = ""))
                    .map { it.value }
                    .filterNot { name -> allowedNames.any { name.startsWith(prefix = it) } }
                    .map { Offence(path = ScopeHelpers.relPath(file = file), what = "UI-01 Compose name '$it'") }
                    .toList()
            val badComposables =
                file
                    .functions(includeNested = true)
                    .filter { fn -> fn.annotations.any { it.name == "Composable" } }
                    .map { Offence(path = ScopeHelpers.relPath(file = file), what = "UI-01 @Composable '${it.name}'") }
            badNames + badComposables
        }
}

class ComposeUiPackTest {
    @Test
    fun `LP-01 and UI-01 Compose is restricted to presentation and configured UI kits`() {
        assertNone(
            rule = "UI-01: Compose belongs in :in-presentation, UI kits and :app, only its drawing in :out-*",
            offences = ComposeUiPackChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/pack-compose-ui.md",
        )
    }

    @Test
    fun `TS-03 UI-02 rejects Compose state in domain and core but allows it in presentation`(
        @TempDir dir: File,
    ) {
        val source = "import androidx.compose.runtime.mutableStateOf\nval state = mutableStateOf(0)"
        writeFixture(root = dir, module = "shared-notes/domain", path = "State.kt", content = source)
        writeFixture(root = dir, module = "core-id", path = "State.kt", content = source)
        writeFixture(root = dir, module = "feature-list/in-presentation", path = "State.kt", content = source)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = ComposeUiPackChecks.check(files = files)
        assertEquals(
            expected = setOf("$dir/core-id", "$dir/shared-notes/domain"),
            actual = found.map { it.path.substringBefore(delimiter = "/src/") }.toSet(),
        )
    }

    @Test
    fun `TS-03 UI-01 catches Compose outside presentation, app and UI kits`(
        @TempDir dir: File,
    ) {
        val screen =
            """
            import androidx.compose.runtime.Composable

            @Composable fun Screen() {}
            """.trimIndent()
        for (module in listOf("shared-notes/domain", "plain", "paint", "feature-list/in-presentation")) {
            writeFixture(root = dir, module = module, path = "Screen.kt", content = screen)
        }
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ":paint tier=infra ui-kit\n:plain tier=infra")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        val found = ComposeUiPackChecks.check(files = files)
        assertEquals(
            expected =
                setOf(
                    "UI-01 @Composable 'Screen'",
                    "UI-01 Compose name 'androidx.compose.runtime.Composable'",
                ),
            actual = found.map { it.what }.toSet(),
        )
        assertEquals(
            expected = setOf("$dir/plain", "$dir/shared-notes/domain"),
            actual = found.map { it.path.substringBefore(delimiter = "/src/") }.toSet(),
        )
    }

    /** `ui-skiko` brings parts of `ui.platform` along, and `ui-graphics` the runtime. */
    @Test
    fun `TS-03 UI-01 catches in outbound adapters all of Compose that isn't drawing`(
        @TempDir dir: File,
    ) {
        val drawing =
            """
            import androidx.compose.ui.geometry.Size
            import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
            import androidx.compose.ui.text.TextStyle
            import androidx.compose.ui.unit.Density

            // not androidx.compose.ui.Modifier
            internal val black = androidx.compose.ui.graphics.Color.Black
            internal val style = TextStyle()
            """.trimIndent()
        val rest =
            """
            import androidx.compose.runtime.remember
            import androidx.compose.ui.InternalComposeUiApi
            import androidx.compose.`ui`.Modifier
            import androidx.compose.ui.graphicsLayer
            import androidx.compose.ui.platform.registerSkikoComposeImplementation

            @Composable internal fun Picture() {}
            """.trimIndent()
        writeFixture(root = dir, module = "infra-art/out-raster", path = "Drawing.kt", content = drawing)
        writeFixture(root = dir, module = "infra-art/out-raster", path = "Rest.kt", content = rest)
        writeFixture(root = dir, module = "infra-art/domain", path = "Pure.kt", content = drawing)

        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = ComposeUiPackChecks.check(files = files).groupBy { it.path.substringAfterLast(delimiter = '/') }
        assertEquals(
            expected =
                mapOf(
                    "Pure.kt" to
                        listOf(
                            "geometry.Size",
                            "graphics.drawscope.CanvasDrawScope",
                            "text.TextStyle",
                            "unit.Density",
                            "graphics.Color.Black",
                        ).map { "UI-01 Compose name 'androidx.compose.ui.$it'" },
                    "Rest.kt" to
                        listOf(
                            "runtime.remember",
                            "ui.InternalComposeUiApi",
                            "ui.Modifier",
                            "ui.graphicsLayer",
                            "ui.platform.registerSkikoComposeImplementation",
                        ).map { "UI-01 Compose name 'androidx.compose.$it'" } + "UI-01 @Composable 'Picture'",
                ),
            actual = found.mapValues { offences -> offences.value.map { it.what } },
        )
    }
}
