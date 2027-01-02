package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.ModuleDeclarations
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal object ModuleChecks {
    /** Konsist finds a module by its folder. Most checks would pass in silence over a file whose folder has no tier. */
    public fun checkEveryFileHasATier(files: List<KoFileDeclaration>): List<Offence> =
        files
            .filter { (ScopeHelpers.classifyFile(file = it)?.tier ?: Tier.UNKNOWN) == Tier.UNKNOWN }
            .map { Offence(path = ScopeHelpers.relPath(file = it), what = "is in no module with a known tier") }
}

/** What the `knotary { }` block says, and that every file is in one of the modules. */
class DeclaredModulesTest {
    @Test
    fun `FV-04 every production file belongs to a module with a known tier`() {
        assertNone(
            rule =
                "FV-04: A module's folder is its Gradle path, its name or its line in ${ModuleDeclarations.SOURCE} " +
                    "says the tier, and the root project holds no code",
            offences = ModuleChecks.checkEveryFileHasATier(files = ScopeHelpers.productionFiles()),
            where = ".claude/rules/04-verification.md",
        )
    }

    @Test
    fun `FV-04 code in a moved folder or in the root project doesn't go unseen`(
        @TempDir dir: File,
    ) {
        for (module in listOf(".", "lib/moved", "paint", "core-id")) {
            val name = "In${module.filter { it.isLetter() }}"
            writeFixture(root = dir, module = module, path = "$name.kt", content = "class $name")
        }
        dir
            .resolve(relative = ModuleDeclarations.PATH)
            .writeText(text = ":paint tier=infra\n:moved tier=core package=moved.kit")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        assertEquals(
            expected = setOf("In.kt", "Inlibmoved.kt"),
            actual =
                ModuleChecks
                    .checkEveryFileHasATier(files = files)
                    .map { it.path.substringAfterLast(delimiter = "/") }
                    .toSet(),
        )
    }

    /** What lies around `src` says what a file is. Below it a package may have any name. */
    @Test
    fun `FV-04 a package called build or testing hides nothing`(
        @TempDir dir: File,
    ) {
        for (name in listOf("build", "test", "testing", "fontTest")) {
            writeFixture(root = dir, module = "core-id", path = "id/$name/A.kt", content = "package id.$name")
        }
        writeFixture(root = dir, module = "core-id/testing", path = "Helper.kt", content = "package id")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        val built = files.filter { ScopeHelpers.isBuilt(path = ScopeHelpers.relPath(file = it)) }
        assertEquals(expected = emptyList(), actual = built.map { it.name })
        assertTrue(actual = ScopeHelpers.isBuilt(path = "core-id/build/generated/A.kt"))
        val tests = files.filter { ScopeHelpers.isTestFile(file = it) }
        assertEquals(expected = listOf(element = "Helper"), actual = tests.map { it.name })
    }

    @Test
    fun `TS-03 FP-01 the line of the root project names the package that all others start with`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "core-id",
            path = "org/acme/core/id/Id.kt",
            content = "package org.acme.core.id",
        )
        writeFixture(
            root = dir,
            module = "app",
            path = "org/acme/app/Main.kt",
            content = "package org.acme.app\n\nimport org.acme.core.id.Id",
        )
        writeFixture(
            root = dir,
            module = "core-ink",
            path = "knotary/core/ink/Ink.kt",
            content = "package knotary.core.ink",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ": package=org.acme")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        assertEquals(
            expected = listOf(element = "package 'knotary.core.ink' does not match canonical 'org.acme.core.ink'"),
            actual = ShapeChecks.checkPackageFormulaAndDepth(files = files).map { it.what },
        )
    }

    @Test
    fun `TS-03 LB-01 declared package takes the place of the name`(
        @TempDir dir: File,
    ) {
        for (packageName in listOf("paint.kit", "paint.tools")) {
            writeFixture(
                root = dir,
                module = "paint",
                path = "${packageName.replace(oldChar = '.', newChar = '/')}/Brush.kt",
                content = "package $packageName\n\ninternal fun draw() = Unit",
            )
        }
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(text = ":paint tier=infra package=paint.kit")
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files

        assertEquals(
            expected = listOf(element = "package 'paint.tools' does not match canonical 'paint.kit'"),
            actual = ShapeChecks.checkPackageFormulaAndDepth(files = files).map { it.what },
        )
    }

    @Test
    fun `TS-03 LB-01 a published taxonomy-named module works from its declared consumer package`(
        @TempDir dir: File,
    ) {
        val files = plantPublishedTaxonomyNamedLib(dir = dir)

        // the Konsist zone classification still comes from the folder, the canonical package from the declaration
        val presentation = ScopeHelpers.classifyFile(file = files.single { it.name == "Screen" })
        assertEquals(expected = Tier.FEATURE, actual = presentation?.tier)
        assertEquals(expected = Zone.IN_PRESENTATION, actual = presentation?.zone)
        assertEquals(expected = "com.example.lib.compose", actual = presentation?.canonicalPackage)
        val domain = ScopeHelpers.classifyFile(file = files.single { it.name == "Model" })
        assertEquals(expected = Zone.DOMAIN, actual = domain?.zone)
        assertEquals(expected = "com.example.lib.domain", actual = domain?.canonicalPackage)

        assertEquals(
            expected =
                listOf(element = "package 'com.example.lib.wrong' does not match canonical 'com.example.lib.compose'"),
            actual = ShapeChecks.checkPackageFormulaAndDepth(files = files).map { it.what },
        )
    }

    @Test
    fun `TS-03 LB-01 FP-04 works from a declared consumer package`(
        @TempDir dir: File,
    ) {
        val files = plantPublishedTaxonomyNamedLib(dir = dir)

        assertEquals(
            expected = listOf(element = "FP-04 Pie.kt: 'pie' uses the entry point 'slice'"),
            actual = PackageGraphChecks.check(files = files).map { it.what },
        )
    }

    @Test
    fun `TS-03 LB-01 library mode lets public modules declare packages and makes internal modules keep FP-01`(
        @TempDir dir: File,
    ) {
        val files = plantLibraryModePackages(dir = dir)

        assertEquals(
            expected =
                mapOf(
                    "Color" to "com.example.lib.color",
                    "Display" to "com.example.lib",
                    "Model" to "org.acme.feature.display.domain",
                    "NotesAssembly" to "org.acme.shared.notes.assembly",
                    "Screen" to "com.example.lib.compose",
                    "Wrong" to "org.acme.feature.display.domain",
                ),
            actual = files.associate { it.name to ScopeHelpers.classifyFile(file = it)?.canonicalPackage },
        )
        // the declared package of a public supermodule does not leak onto its internal submodule, which keeps FP-01
        assertEquals(
            expected =
                listOf(
                    element =
                        "package 'com.example.lib.domain' does not match canonical " +
                            "'org.acme.feature.display.domain'",
                ),
            actual = ShapeChecks.checkPackageFormulaAndDepth(files = files).map { it.what },
        )
    }

    /**
     * A published feature with a declared consumer package, a nested `:in-presentation` with its own, a nested
     * `:domain` deriving from its supermodule's, and a published core: the files sit in the declared packages, plus
     * a planted wrong package and two entry points that import each other.
     */
    private fun plantPublishedTaxonomyNamedLib(dir: File): List<KoFileDeclaration> {
        writeFixture(
            root = dir,
            module = "feature-display",
            path = "com/example/lib/Display.kt",
            content = "package com.example.lib\n\npublic class Display",
        )
        writeFixture(
            root = dir,
            module = "feature-display/in-presentation",
            path = "com/example/lib/compose/Screen.kt",
            content = "package com.example.lib.compose\n\npublic class Screen",
        )
        writeFixture(
            root = dir,
            module = "feature-display/domain",
            path = "com/example/lib/domain/Model.kt",
            content = "package com.example.lib.domain\n\npublic class Model",
        )
        writeFixture(
            root = dir,
            module = "core-color",
            path = "com/example/lib/color/Color.kt",
            content = "package com.example.lib.color\n\npublic class Color",
        )
        writeFixture(
            root = dir,
            module = "feature-display/in-presentation",
            path = "com/example/lib/wrong/Wrong.kt",
            content = "package com.example.lib.wrong\n\npublic class Wrong",
        )
        writeFixture(
            root = dir,
            module = "feature-display/in-presentation",
            path = "com/example/lib/compose/pie/Pie.kt",
            content =
                "package com.example.lib.compose.pie\n" +
                    "\n" +
                    "import com.example.lib.compose.slice.Slice\n" +
                    "\n" +
                    "public class Pie",
        )
        writeFixture(
            root = dir,
            module = "feature-display/in-presentation",
            path = "com/example/lib/compose/slice/Slice.kt",
            content = "package com.example.lib.compose.slice\n\npublic class Slice",
        )
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(
            text =
                ": package=org.acme\n" +
                    ":feature-display published package=com.example.lib\n" +
                    ":feature-display:in-presentation published package=com.example.lib.compose\n" +
                    ":core-color published package=com.example.lib.color\n",
        )
        return Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
    }

    /** A public feature, its public `:in-presentation`, internal `:domain` and shared, and a public core. */
    private fun plantLibraryModePackages(dir: File): List<KoFileDeclaration> {
        val sources =
            listOf(
                LibraryPackageSource(
                    module = "feature-display",
                    path = "com/example/lib/Display.kt",
                    content = "package com.example.lib\n\npublic class Display",
                ),
                LibraryPackageSource(
                    module = "feature-display/in-presentation",
                    path = "com/example/lib/compose/Screen.kt",
                    content = "package com.example.lib.compose\n\npublic class Screen",
                ),
                LibraryPackageSource(
                    module = "feature-display/domain",
                    path = "org/acme/feature/display/domain/Model.kt",
                    content = "package org.acme.feature.display.domain\n\ninternal class Model",
                ),
                LibraryPackageSource(
                    module = "feature-display/domain",
                    path = "com/example/lib/domain/Wrong.kt",
                    content = "package com.example.lib.domain\n\ninternal class Wrong",
                ),
                LibraryPackageSource(
                    module = "shared-notes",
                    path = "org/acme/shared/notes/assembly/NotesAssembly.kt",
                    content = "package org.acme.shared.notes.assembly\n\ninternal class NotesAssembly",
                ),
                LibraryPackageSource(
                    module = "core-color",
                    path = "com/example/lib/color/Color.kt",
                    content = "package com.example.lib.color\n\npublic class Color",
                ),
            )
        sources.forEach {
            writeFixture(root = dir, module = it.module, path = it.path, content = it.content)
        }
        dir.resolve(relative = ModuleDeclarations.PATH).writeText(
            text =
                """
                : package=org.acme mode=library
                :feature-display package=com.example.lib
                :feature-display:in-presentation package=com.example.lib.compose
                :feature-display:domain package=com.example.lib.domain
                :shared-notes package=com.example.shared.notes
                :core-color package=com.example.lib.color
                """.trimIndent(),
        )
        return Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
    }
}

private data class LibraryPackageSource(
    val module: String,
    val path: String,
    val content: String,
)
