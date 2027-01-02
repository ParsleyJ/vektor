package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoFunctionDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

/** What an adapter's `di` package may declare (LP-06): Koin modules as values, and qualifiers. */
internal object DiPackageShapeChecks {
    private val moduleCall = Regex(pattern = """^module\s*[({]""")
    private val qualifierCall = Regex(pattern = """^(named|qualifier)\s*[<(]""")
    private val qualifierTypes = setOf("Qualifier", "StringQualifier", "TypeQualifier")
    private val expectTypes = qualifierTypes + "Module"

    public fun check(files: List<KoFileDeclaration>): List<Offence> =
        belowDi(files = files) + files.filter { isAdapterDi(file = it) }.flatMap { shapeOf(file = it) }

    private fun shapeOf(file: KoFileDeclaration): List<Offence> {
        val rel = ScopeHelpers.relPath(file = file)
        val types =
            file.classes(includeNested = false).map { "class '${it.name}'" } +
                file.interfaces(includeNested = false).map { "interface '${it.name}'" } +
                file.objects(includeNested = false).map { "object '${it.name}'" } +
                file.typeAliases.map { "typealias '${it.name}'" }
        return types.map { Offence(path = rel, what = "di package declares $it") } +
            file
                .properties(includeNested = false)
                .filterNot { isWiringValue(property = it) }
                .map { Offence(path = rel, what = "di value '${it.name}' is neither module { } nor a qualifier") } +
            file
                .functions(includeNested = false, includeLocal = false)
                .filterNot { isQualifierConstructor(function = it) }
                .map { Offence(path = rel, what = "di function '${it.name}' does not return a qualifier") }
    }

    private fun isAdapterDi(file: KoFileDeclaration): Boolean {
        val di = diPackageOf(file = file) ?: return false
        return file.packagee?.name == di
    }

    /** A module has one `di` package and no packages inside it. */
    private fun belowDi(files: List<KoFileDeclaration>): List<Offence> =
        files.mapNotNull { file ->
            val di = diPackageOf(file = file) ?: return@mapNotNull null
            val name = file.packagee?.name.orEmpty()
            if (name.startsWith(prefix = "$di.")) {
                Offence(
                    path = ScopeHelpers.relPath(file = file),
                    what = "package '$name' is below the di package: a module has one di package, and none inside it",
                )
            } else {
                null
            }
        }

    /** `<module package>.di` of an adapter, none elsewhere. */
    private fun diPackageOf(file: KoFileDeclaration): String? {
        val info = ScopeHelpers.classifyFile(file = file) ?: return null
        return if (info.zone in ScopeHelpers.adapterZones) {
            "${info.canonicalPackage}.${ScopeHelpers.DI_PACKAGE}"
        } else {
            null
        }
    }

    /** A `module { }` or qualifier value, or the `expect val` of one, typed `Module` or a qualifier type. */
    private fun isWiringValue(property: KoPropertyDeclaration): Boolean {
        if (!property.isVal || property.hasGetter) {
            return false
        }
        if (property.hasExpectModifier) {
            return property.type?.text?.substringAfterLast(delimiter = '.') in expectTypes
        }
        val value = property.value?.trim().orEmpty()
        return moduleCall.containsMatchIn(input = value) || qualifierCall.containsMatchIn(input = value)
    }

    private fun isQualifierConstructor(function: KoFunctionDeclaration): Boolean {
        val declared = function.returnType?.text?.substringAfterLast(delimiter = '.')
        val expression =
            if (function.hasExpressionBody) {
                function.body
                    ?.trim()
                    ?.removePrefix(prefix = "=")
                    ?.trim()
                    .orEmpty()
            } else {
                ""
            }
        return if (declared == null) {
            qualifierCall.containsMatchIn(input = expression)
        } else {
            declared in qualifierTypes
        }
    }
}

class DiPackageShapeTest {
    @Test
    fun `TS-03 LP-06 planted di shapes are caught, and the allowed ones pass`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "knotary/feature/notes/outbound/storage/di/StorageModule.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di

                import org.koin.core.module.Module
                import org.koin.core.qualifier.Qualifier
                import org.koin.core.qualifier.named
                import org.koin.dsl.module

                val NotesDb = named("notes-db")
                val storageModule: Module = module(createdAtStart = true) {
                    single(NotesDb) { Any() }
                }
                fun notesTable(name: String) = named("notes-${'$'}name")
                fun draftsTable(name: String): Qualifier = named("drafts-${'$'}name")

                fun storageModule(): Module = module { }
                val plus = storageModule + storageModule
                var later = named("later")
                class Wiring
                object Holder
                interface Port
                typealias Name = String
                fun helper(): Int = 1
                """.trimIndent(),
        )
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "knotary/feature/notes/outbound/storage/Elsewhere.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage

                class Elsewhere
                fun helper(): Int = 1
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    "di function 'helper' does not return a qualifier",
                    "di function 'storageModule' does not return a qualifier",
                    "di package declares class 'Wiring'",
                    "di package declares interface 'Port'",
                    "di package declares object 'Holder'",
                    "di package declares typealias 'Name'",
                    "di value 'later' is neither module { } nor a qualifier",
                    "di value 'plus' is neither module { } nor a qualifier",
                ),
            actual = DiPackageShapeChecks.check(files = files).map { it.what }.sorted(),
        )
    }

    @Test
    fun `LP-06 a di package may hold the expect val of a module or a qualifier, and of nothing else`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "knotary/feature/notes/outbound/storage/di/DriverModule.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di

                import org.koin.core.module.Module
                import org.koin.core.qualifier.Qualifier

                expect val driverModule: Module
                expect val driverName: Qualifier
                expect val driverLabel: String
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected = listOf(element = "di value 'driverLabel' is neither module { } nor a qualifier"),
            actual = DiPackageShapeChecks.check(files = files).map { it.what },
        )
    }

    @Test
    fun `LP-06 a di package has no packages inside it`(
        @TempDir dir: File,
    ) {
        writeFixture(
            root = dir,
            module = "feature-notes/out-storage",
            path = "knotary/feature/notes/outbound/storage/di/glue/Glue.kt",
            content =
                """
                package knotary.feature.notes.outbound.storage.di.glue

                class Glue
                """.trimIndent(),
        )
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                listOf(
                    element =
                        "package 'knotary.feature.notes.outbound.storage.di.glue' is below the di package: " +
                            "a module has one di package, and none inside it",
                ),
            actual = DiPackageShapeChecks.check(files = files).map { it.what },
        )
    }
}
