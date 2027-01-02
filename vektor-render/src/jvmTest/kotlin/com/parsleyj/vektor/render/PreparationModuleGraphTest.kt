package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.render.internal.di.projectDocument
import com.parsleyj.vektor.render.internal.di.reuseProjection
import com.parsleyj.vektor.render.internal.domain.DocProjectionKey
import com.parsleyj.vektor.render.internal.domain.ProjectDocument
import com.parsleyj.vektor.render.internal.domain.ProjectionStore
import com.parsleyj.vektor.render.internal.domain.ReuseProjection
import com.parsleyj.vektor.render.internal.domain.TreeProjector
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Preparation use cases reach each call's projector and cache.
 */
class PreparationModuleGraphTest {
    @Test
    fun `preparation module binds one of each use case that reaches each call's own projector and cache`() {
        val doc = svgDoc()
        val key = DocProjectionKey(document = doc, resolverToken = Any(), viewport = null)
        val firstTree = ArrayList<Renderable>()
        val secondTree = ArrayList<Renderable>()
        val firstProjector = RecordingProjector(tree = firstTree)
        val secondProjector = RecordingProjector(tree = secondTree)
        val firstCache = InMemoryDocumentProjectionCache()
        val secondCache = InMemoryDocumentProjectionCache()
        val firstProject = projectDocument()
        val secondProject = projectDocument()
        val firstReuse = reuseProjection()
        val secondReuse = reuseProjection()

        val projected =
            secondProject(
                document = doc,
                projector = secondProjector,
                budget = CreationBudget(),
                onIssue = {},
                store = ProjectionStore(cache = secondCache, key = key, dependsOnFonts = false, fontResolver = null),
            )

        assertSame(expected = secondTree, actual = projected)
        assertEquals(expected = 0, actual = firstProjector.calls)
        assertEquals(expected = 1, actual = secondProjector.calls)
        assertNull(actual = firstReuse(cache = firstCache, key = key, fontResolver = null) {})
        assertSame(expected = secondTree, actual = secondReuse(cache = secondCache, key = key, fontResolver = null) {})

        firstProject(
            document = doc,
            projector = firstProjector,
            budget = CreationBudget(),
            onIssue = {},
            store = ProjectionStore(cache = firstCache, key = key, dependsOnFonts = false, fontResolver = null),
        )

        assertEquals(expected = 1, actual = firstProjector.calls)
        assertEquals(expected = 1, actual = secondProjector.calls)
        assertSame(expected = firstTree, actual = firstReuse(cache = firstCache, key = key, fontResolver = null) {})
        assertSame(expected = secondTree, actual = secondReuse(cache = secondCache, key = key, fontResolver = null) {})
    }
}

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
