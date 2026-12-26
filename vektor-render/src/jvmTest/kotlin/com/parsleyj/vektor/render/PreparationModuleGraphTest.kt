package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.di.renderModule
import com.parsleyj.vektor.render.internal.di.renderNestedSvgModule
import com.parsleyj.vektor.render.internal.di.renderPreparationModule
import com.parsleyj.vektor.render.internal.domain.DocProjectionKey
import com.parsleyj.vektor.render.internal.domain.ProjectDocument
import com.parsleyj.vektor.render.internal.domain.ProjectionStore
import com.parsleyj.vektor.render.internal.domain.ReuseProjection
import com.parsleyj.vektor.render.internal.domain.TreeProjector
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.testsupport.svgDoc
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Graph check for [renderPreparationModule] (ADR-0030): resolves the one
 * stateless [ReuseProjection] and [ProjectDocument] twice each from a fresh
 * container and runs them with per-call projectors and caches, proving each
 * call reaches its own.
 */
class PreparationModuleGraphTest {
    @Test
    fun `preparation module binds one of each use case that reaches each call's own projector and cache`() {
        val koin = koinApplication { modules(renderModule, renderNestedSvgModule, renderPreparationModule) }.koin
        val doc = svgDoc()
        val key = DocProjectionKey(document = doc, resolverToken = Any(), viewport = null)
        val firstTree = ArrayList<Renderable>()
        val secondTree = ArrayList<Renderable>()
        val firstProjector = RecordingProjector(firstTree)
        val secondProjector = RecordingProjector(secondTree)
        val firstCache = InMemoryDocumentProjectionCache()
        val secondCache = InMemoryDocumentProjectionCache()
        val firstProject = koin.get<ProjectDocument>()
        val secondProject = koin.get<ProjectDocument>()
        val firstReuse = koin.get<ReuseProjection>()
        val secondReuse = koin.get<ReuseProjection>()

        assertEquals(1, koin.getAll<ProjectDocument>().size)
        assertEquals(1, koin.getAll<ReuseProjection>().size)
        assertSame(firstProject, secondProject)
        assertSame(firstReuse, secondReuse)

        val projected =
            secondProject(
                doc,
                secondProjector,
                CreationBudget(),
                {},
                ProjectionStore(secondCache, key, dependsOnFonts = false, fontResolver = null),
            )

        assertSame(secondTree, projected)
        assertEquals(0, firstProjector.calls)
        assertEquals(1, secondProjector.calls)
        assertNull(firstReuse(firstCache, key, null) {})
        assertSame(secondTree, secondReuse(secondCache, key, null) {})

        firstProject(
            doc,
            firstProjector,
            CreationBudget(),
            {},
            ProjectionStore(firstCache, key, dependsOnFonts = false, fontResolver = null),
        )

        assertEquals(1, firstProjector.calls)
        assertEquals(1, secondProjector.calls)
        assertSame(firstTree, firstReuse(firstCache, key, null) {})
        assertSame(secondTree, secondReuse(secondCache, key, null) {})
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
