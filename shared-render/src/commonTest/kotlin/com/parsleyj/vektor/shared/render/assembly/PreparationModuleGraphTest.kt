package com.parsleyj.vektor.shared.render.assembly

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.render.inbound.facade.DocProjectionKey
import com.parsleyj.vektor.shared.render.inbound.facade.DocumentPreparation
import com.parsleyj.vektor.shared.render.inbound.facade.DroppedEffectReporter
import com.parsleyj.vektor.shared.render.inbound.facade.ProjectionStore
import com.parsleyj.vektor.shared.render.inbound.facade.TreeProjector
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import com.parsleyj.vektor.scene.ProjectionToken

/**
 * Preparation use cases reach each call's projector and cache.
 */
class PreparationModuleGraphTest {
    @Test
    fun `preparation module binds one of each use case that reaches each call's own projector and cache`() {
        val doc = svgDoc()
        val key = DocProjectionKey(document = doc, resolverToken = ProjectionToken(value = Any()), viewport = null)
        val firstTree = ArrayList<Renderable>()
        val secondTree = ArrayList<Renderable>()
        val firstProjector = RecordingProjector(tree = firstTree)
        val secondProjector = RecordingProjector(tree = secondTree)
        val firstCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val secondCache = RenderAssembly.inMemoryDocumentProjectionCache()
        val firstProject: DocumentPreparation = RenderAssembly.documentPreparation(droppedEffects = NoDroppedEffects)
        val secondProject: DocumentPreparation = RenderAssembly.documentPreparation(droppedEffects = NoDroppedEffects)

        val projected =
            secondProject.projectDocument(
                document = doc,
                projector = secondProjector,
                budget = CreationBudget(),
                onIssue = {},
                store = ProjectionStore(cache = secondCache, key = key, dependsOnFonts = false, fontResolver = null),
            )

        assertSame(expected = secondTree, actual = projected)
        assertEquals(expected = 0, actual = firstProjector.calls)
        assertEquals(expected = 1, actual = secondProjector.calls)
        assertNull(actual = firstProject.reuseProjection(cache = firstCache, key = key, fontResolver = null) {})
        assertSame(
            expected = secondTree,
            actual = secondProject.reuseProjection(cache = secondCache, key = key, fontResolver = null) {},
        )

        firstProject.projectDocument(
            document = doc,
            projector = firstProjector,
            budget = CreationBudget(),
            onIssue = {},
            store = ProjectionStore(cache = firstCache, key = key, dependsOnFonts = false, fontResolver = null),
        )

        assertEquals(expected = 1, actual = firstProjector.calls)
        assertEquals(expected = 1, actual = secondProjector.calls)
        assertSame(expected = firstTree, actual = firstProject.reuseProjection(cache = firstCache, key = key, fontResolver = null) {})
        assertSame(
            expected = secondTree,
            actual = secondProject.reuseProjection(cache = secondCache, key = key, fontResolver = null) {},
        )
    }
}

private val NoDroppedEffects: DroppedEffectReporter = DroppedEffectReporter { _, _ -> }

/** Counts project calls and answers each with [tree]. */
private class RecordingProjector(
    private val tree: List<Renderable>,
) : TreeProjector {
    var calls: Int = 0

    override fun project(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
    ): List<Renderable> {
        calls++
        return tree
    }
}
