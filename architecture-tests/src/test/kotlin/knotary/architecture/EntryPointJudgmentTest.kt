package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** FP-04's sentence: two sibling entry-point subpackages declaring the same simple name need a verdict. */
internal object EntryPointJudgment {
    /** A non-private top-level type and the entry point its package belongs to. */
    private data class Declared(
        val name: String,
        val entryPoint: String,
    )

    /** Every simple name declared in two or more sibling entry-point subpackages of one module. */
    fun duplicateNames(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filterNot { ScopeHelpers.isTestFile(file = it) }
            .groupBy { ScopeHelpers.classifyFile(file = it) }
            .flatMap { (module, moduleFiles) -> duplicates(module = module, files = moduleFiles) }
            .sortedBy { it.path }

    private fun duplicates(
        module: SourceModuleInfo?,
        files: List<KoFileDeclaration>,
    ): List<Offence> {
        if (module == null || module.tier == Tier.UNKNOWN || module.tier == Tier.SAMPLE) {
            return emptyList()
        }
        return files
            .flatMap { file -> declared(file = file, module = module) }
            .groupBy(keySelector = { it.name }, valueTransform = { it.entryPoint })
            .mapValues { (_, points) -> points.toSet() }
            .filterValues { it.size > 1 }
            .map { (name, points) ->
                val joined = points.sorted().joinToString()
                Offence(
                    path = module.path,
                    what = "FP-04 entry points $joined declare the same simple type name '$name'",
                )
            }
    }

    /** The non-private top-level types of [file], each with its entry point; none when the package has no role. */
    private fun declared(
        file: KoFileDeclaration,
        module: SourceModuleInfo,
    ): List<Declared> {
        val point = entryPoint(file = file, module = module) ?: return emptyList()
        val types =
            file.classes(includeNested = false).map { it.name to ScopeHelpers.isPrivate(declaration = it) } +
                file.interfaces(includeNested = false).map { it.name to ScopeHelpers.isPrivate(declaration = it) } +
                file.objects(includeNested = false).map { it.name to ScopeHelpers.isPrivate(declaration = it) } +
                file.typeAliases.map { it.name to ScopeHelpers.isPrivate(declaration = it) }
        return types.filterNot { (_, hidden) -> hidden }.map { (name, _) -> Declared(name = name, entryPoint = point) }
    }

    /** The top-level subpackage of [file] below the module's canonical package, when it is an entry point. */
    private fun entryPoint(
        file: KoFileDeclaration,
        module: SourceModuleInfo,
    ): String? {
        val packageName = file.packagee?.name?.replace(oldValue = "`", newValue = "") ?: return null
        val top =
            packageName
                .removePrefix(prefix = module.canonicalPackage)
                .removePrefix(prefix = ".")
                .substringBefore(delimiter = '.')
        return when {
            top.isEmpty() -> null
            module.zone in ScopeHelpers.adapterZones && top == ScopeHelpers.DI_PACKAGE -> null
            top == module.frontDoor -> null
            top in module.foundation -> null
            else -> top
        }
    }
}

class EntryPointJudgmentTest {
    @Test
    fun `TS-03 FP-04 flags a simple name declared in two sibling entry points`(
        @TempDir dir: File,
    ) {
        dir.resolve(relative = ModuleDeclarations.PATH).apply { parentFile.mkdirs() }.writeText(
            text = ":core-draw foundation=shared front-door=diagram",
        )
        plant(dir = dir, pkg = "text", type = "Shape")
        plant(dir = dir, pkg = "layout", type = "Shape")
        plant(dir = dir, pkg = "layout", type = "Pure")
        plant(dir = dir, pkg = "", type = "Shape")
        plant(dir = dir, pkg = "shared", type = "Shape")
        plant(dir = dir, pkg = "diagram", type = "Shape")
        plant(dir = dir, pkg = "style", type = "Shape", visibility = "private ")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        val found = EntryPointJudgment.duplicateNames(files = files)
        assertEquals(expected = 1, actual = found.size)
        assertEquals(expected = ":core-draw", actual = found.single().path)
        assertTrue(actual = "Shape" in found.single().what, message = found.single().what)
        assertTrue(
            actual = "text" in found.single().what && "layout" in found.single().what,
            message = found.single().what,
        )
        assertFailsWith<AssertionError> {
            Known.NONE.assertNone(rule = "FP-04: verdict", offences = found, where = "rules")
        }
        val ledger =
            Known(
                entries =
                    mapOf(
                        pair =
                            ":core-draw" to
                                Known.Entry(count = 1, why = "Shape is declared twice, approved by Test 2026-12-30"),
                    ),
            )
        ledger.assertNone(rule = "FP-04: verdict", offences = found, where = "rules")
    }

    @Test
    fun `TS-03 FP-04 leaves the same simple name in different modules alone`(
        @TempDir dir: File,
    ) {
        plant(dir = dir, pkg = "text", type = "Shape", module = "core-draw")
        plant(dir = dir, pkg = "layout", type = "Shape", module = "core-paint")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(expected = emptyList(), actual = EntryPointJudgment.duplicateNames(files = files))
    }
}

/** A top-level type [type] in the subpackage [pkg] of [module], under the root package `knotary`. */
private fun plant(
    dir: File,
    pkg: String,
    type: String,
    module: String = "core-draw",
    visibility: String = "internal ",
) {
    val base = "core." + module.removePrefix(prefix = "core-").replace(oldValue = "-", newValue = "")
    val suffix =
        if (pkg.isEmpty()) {
            ""
        } else {
            ".$pkg"
        }
    val packageName = "knotary.$base$suffix"
    writeFixture(
        root = dir,
        module = module,
        path = "${packageName.replace(oldChar = '.', newChar = '/')}/$type.kt",
        content = "package $packageName\n\n${visibility}class $type\n",
    )
}
