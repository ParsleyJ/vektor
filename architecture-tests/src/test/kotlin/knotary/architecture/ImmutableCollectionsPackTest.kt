package knotary.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import knotary.buildlogic.rules.IMMUTABLE_COLLECTIONS_PACK
import knotary.buildlogic.rules.immutableCollectionsEnabled
import knotary.buildlogic.rules.knotaryRules
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

/** Pack: immutable-collections (IC-01). A project without that pack leaves out this file. */
internal object ImmutableCollectionsPackChecks {
    public fun check(
        files: List<KoFileDeclaration>,
        enabled: Boolean,
    ): List<Offence> =
        LayerPlacementChecks.checkDomainAndCorePurity(files = files, immutableCollections = enabled) +
            LayerPlacementChecks.checkFacadeBoundaries(files = files, immutableCollections = enabled)
}

class ImmutableCollectionsPackTest {
    @Test
    fun `IC-01 immutable collections are allowed in domain, core and facade when the pack is selected`(
        @TempDir dir: File,
    ) {
        plantImmutableImports(root = dir)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertNone(
            rule = "IC-01: kotlinx.collections.immutable types are allowed only when the pack is selected",
            offences = ImmutableCollectionsPackChecks.check(files = files, enabled = true),
            where = ".claude/rules/pack-immutable-collections.md",
        )
    }

    @Test
    fun `TS-03 IC-01 immutable collections stay banned in domain, core and facade when the pack is off`(
        @TempDir dir: File,
    ) {
        plantImmutableImports(root = dir)
        val files = Konsist.scopeFromExternalDirectory(absolutePath = dir.absolutePath).files
        assertEquals(
            expected =
                setOf(
                    "LP-03 forbidden import 'kotlinx.collections.immutable.ImmutableList'",
                    "LP-04 forbidden import 'kotlinx.collections.immutable.ImmutableList'",
                    "BP-01 third-party import 'kotlinx.collections.immutable.ImmutableList' leaked in :in-facade",
                ),
            actual = ImmutableCollectionsPackChecks.check(files = files, enabled = false).map { it.what }.toSet(),
        )
    }

    @Test
    fun `IC-01 keeping the pack in the rule registry switches it on`() {
        assertEquals(expected = true, actual = immutableCollectionsEnabled())
        assertEquals(
            expected = false,
            actual = immutableCollectionsEnabled(packs = knotaryRules - IMMUTABLE_COLLECTIONS_PACK),
        )
    }

    private fun plantImmutableImports(root: File) {
        writeFixture(
            root = root,
            module = "shared-notes/domain",
            path = "knotary/shared/notes/domain/Ids.kt",
            content =
                """
                package knotary.shared.notes.domain

                import kotlinx.collections.immutable.ImmutableList

                internal val ids: ImmutableList<String> = TODO()
                """.trimIndent(),
        )
        writeFixture(
            root = root,
            module = "core-id",
            path = "knotary/core/id/Ids.kt",
            content =
                """
                package knotary.core.id

                import kotlinx.collections.immutable.ImmutableList

                internal val ids: ImmutableList<String> = TODO()
                """.trimIndent(),
        )
        writeFixture(
            root = root,
            module = "shared-notes/in-facade",
            path = "knotary/shared/notes/inbound/facade/IdsFacade.kt",
            content =
                """
                package knotary.shared.notes.inbound.facade

                import kotlinx.collections.immutable.ImmutableList

                public interface IdsFacade {
                    public fun ids(): ImmutableList<String>
                }
                """.trimIndent(),
        )
    }
}
