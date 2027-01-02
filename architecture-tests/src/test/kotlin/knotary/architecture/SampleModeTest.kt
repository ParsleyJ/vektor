package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SampleModeTest {
    @Test
    fun `sample source paths identify their sample boundary`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "samples/demo/desktop", path = "Sample.kt", content = "class Sample")
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val file = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files.single()
        val info = ScopeHelpers.classifyFile(file = file)
        assertEquals(expected = "samples/demo", actual = info?.supermodule)
        assertEquals(expected = "desktop", actual = info?.submodule)
    }

    @Test
    fun `cookbook files are samples under samples cookbook in library mode`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "cookbook/domain",
            path = "knotary/app/Sample.kt",
            content = "package knotary.app\nclass Sample",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val file = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files.single()
        val info = ScopeHelpers.classifyFile(file = file)
        assertEquals(expected = Tier.SAMPLE, actual = info?.tier)
        assertEquals(expected = "samples/cookbook", actual = info?.supermodule)
    }

    @Test
    fun `sample still follows Kotlin code rules`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "samples/demo",
            path = "Sample.kt",
            content = "package demo\nfun unwrap(value: String?): String = value!!",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertTrue(actual = GuardrailChecks.checkNoBangBang(files = files).isNotEmpty())
    }

    @Test
    fun `sample and lib root may use compose`(
        @TempDir dir: File,
    ) {
        val source = "package demo\nimport androidx.compose.runtime.Composable\n@Composable fun Screen() {}"
        writeFixture(root = dir, module = "samples/demo", path = "Screen.kt", content = source)
        writeFixture(root = dir, module = "lib-draw", path = "Screen.kt", content = source)
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = ComposeUiPackChecks.check(files = files))
    }

    @Test
    fun `lib root may assemble its features`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "lib-draw",
            path = "knotary/lib/draw/Wiring.kt",
            content = "package knotary.lib.draw\nimport org.koin.core.Koin\nclass Wiring",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = LayerPlacementChecks.checkDi(files = files))
    }

    @Test
    fun `sample packages may have the same type names`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "samples/demo", path = "One.kt", content = "package knotary.one\nclass Entry")
        writeFixture(root = dir, module = "samples/demo", path = "Two.kt", content = "package knotary.two\nclass Entry")
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = EntryPointJudgment.duplicateNames(files = files))
    }

    @Test
    fun `sample named domain is not a domain layer`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "samples/domain",
            path = "Sample.kt",
            content = "package demo\nimport android.app.Activity\nclass Sample",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = LayerPlacementChecks.checkDomainAndCorePurity(files = files))
    }

    @Test
    fun `sample packages may import each other`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "samples/demo",
            path = "One.kt",
            content = "package knotary.one\nimport knotary.two.Two\nclass One",
        )
        writeFixture(
            root = dir,
            module = "samples/demo",
            path = "Two.kt",
            content = "package knotary.two\nimport knotary.one.One\nclass Two",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = PackageGraphChecks.check(files = files))
    }

    @Test
    fun `sample may declare its route`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "samples/demo", path = "Routes.kt", content = "sealed interface AppRoute")
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = AppRouteChecks.check(files = files))
    }

    @Test
    fun `sample may place use cases anywhere`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "samples/demo",
            path = "Sample.kt",
            content = "package demo\nclass Sample { operator fun invoke(): Int = 1 }",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = LayerPlacementChecks.checkUseCasePlacement(files = files))
    }

    @Test
    fun `lib packages use their own canonical base`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "lib-draw",
            path = "knotary/lib/draw/colors/Color.kt",
            content = "package knotary.lib.draw.colors\nclass Color",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = ShapeChecks.checkPackageFormulaAndDepth(files = files))
    }

    @Test
    fun `sample may keep mutable state`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "samples/demo", path = "Sample.kt", content = "package demo\nvar count = 0")
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = MutableStateChecks.check(files = files))
    }

    @Test
    fun `sample may use a native wrapper`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-art/domain",
            path = "knotary/feature/art/domain/NativeCanvas.kt",
            content =
                """
                package knotary.feature.art.domain

                public class NativeCanvas(public val canvas: Any)
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "samples/demo",
            path = "demo/Use.kt",
            content =
                """
                package demo

                import knotary.feature.art.domain.NativeCanvas

                internal fun open(wrapper: NativeCanvas): Any = wrapper.canvas
                """.trimIndent(),
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = NativeWrapperUseChecks.check(files = files))
    }

    @Test
    fun `sample modules named testing are production code`(
        @TempDir dir: File,
    ) {
        for (module in listOf("samples/testing", "samples/demo/testing")) {
            writeFixture(root = dir, module = module, path = "Sample.kt", content = "package demo\nclass Sample")
        }
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": mode=library\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = 2, actual = files.size)
        for (file in files) {
            assertEquals(expected = Tier.SAMPLE, actual = ScopeHelpers.classifyFile(file = file)?.tier)
            assertFalse(actual = ScopeHelpers.isTestFile(file = file), message = ScopeHelpers.relPath(file = file))
        }
    }
}
