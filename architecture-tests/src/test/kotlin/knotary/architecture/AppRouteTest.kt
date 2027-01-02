package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

internal object AppRouteChecks {
    /** LP-07: the global AppRoute hierarchy is declared in an app module (`tier(SupermoduleTier.APP)`). */
    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filter { file -> ScopeHelpers.classifyFile(file = file)?.tier !in setOf(Tier.APP, Tier.SAMPLE) }
            .flatMap { file ->
                file
                    .classesAndInterfacesAndObjects(includeNested = true, includeLocal = false)
                    .filter { it.name == "AppRoute" }
                    .map {
                        Offence(path = ScopeHelpers.relPath(file = file), what = "LP-07 AppRoute outside an app module")
                    }
            }
}

class AppRouteTest {
    @Test
    fun `LP-07 global routes live in app`() {
        assertNone(
            rule = "LP-07: AppRoute belongs in an app module",
            offences = AppRouteChecks.check(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/02-layer-placement.md",
        )
    }

    @Test
    fun `TS-03 LP-07 keeps AppRoute in app`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "Routes.kt",
            content = "sealed interface AppRoute",
        )
        writeFixture(root = dir, module = "app", path = "Routes.kt", content = "sealed interface AppRoute")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = AppRouteChecks.check(files = files)
        assertEquals(
            expected = listOf(element = "$dir/feature-list/in-presentation/src/commonMain/kotlin/Routes.kt"),
            actual = found.map { it.path },
        )
        assertEquals(
            expected = listOf(element = "LP-07 AppRoute outside an app module"),
            actual = found.map { it.what },
        )
    }

    @Test
    fun `TS-03 UI-03 keeps AppRoute in app`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "shared-notes/domain",
            path = "Routes.kt",
            content = "sealed interface AppRoute",
        )
        writeFixture(root = dir, module = "app", path = "Routes.kt", content = "sealed interface AppRoute")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = AppRouteChecks.check(files = files)
        assertEquals(
            expected = listOf(element = "$dir/shared-notes/domain/src/commonMain/kotlin/Routes.kt"),
            actual = found.map { it.path },
        )
    }

    @Test
    fun `TS-03 LP-07 allows AppRoute in a declared sample app`(
        @TempDir dir: File,
    ) {
        writeFixture(root = dir, module = "sample", path = "Routes.kt", content = "sealed interface AppRoute")
        writeFixture(
            root = dir,
            module = "feature-list/in-presentation",
            path = "Routes.kt",
            content = "sealed interface AppRoute",
        )
        dir
            .resolve(relative = ModuleDeclarations.PATH)
            .apply { parentFile.mkdirs() }
            .writeText(text = ":sample tier=app sample\n")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = AppRouteChecks.check(files = files)
        assertEquals(
            expected = listOf(element = "$dir/feature-list/in-presentation/src/commonMain/kotlin/Routes.kt"),
            actual = found.map { it.path },
        )
    }
}
