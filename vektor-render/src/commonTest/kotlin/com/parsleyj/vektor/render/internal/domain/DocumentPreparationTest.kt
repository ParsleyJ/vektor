package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** [ReuseProjection] and [ProjectDocument] over plain fake ports: no decoder, pipeline or platform involved. */
class DocumentPreparationTest {
    @Test
    fun `projecting without a store projects then reports and never touches the cache`() {
        val ports = FakePorts(cached = KeptProjection(ArrayList()))

        val tree = ports.project(store = null)

        assertEquals(listOf("project", "report"), ports.events)
        assertEquals(listOf("project issue", "report issue"), ports.issues)
        assertSame(ports.projected, tree)
        assertSame(ports.projected, ports.reported.single())
    }

    @Test
    fun `a miss looks up then projecting stores before it reports`() {
        val ports = FakePorts(cached = null)
        val token = Any()
        val fonts = Any()
        val key = DocProjectionKey(document = ports.input, resolverToken = token, viewport = null)

        val reused = ports.reuse(key, fonts)
        val tree =
            ports.project(
                ProjectionStore(ports.cache, key, dependsOnFonts = true, fontResolver = fonts, loadIssues = listOf(warning("load issue"))),
            )

        assertNull(reused)
        assertEquals(listOf("get", "project", "put", "report"), ports.events)
        assertEquals(listOf("project issue", "report issue"), ports.issues)
        assertEquals(listOf(key), ports.lookups)
        assertEquals(listOf<Any?>(fonts), ports.lookupFonts)
        val stored = ports.stores.single()
        assertEquals(key, stored.key)
        assertSame(ports.projected, stored.projection.tree)
        assertEquals(listOf("load issue", "project issue"), stored.projection.issues.map { it.message })
        assertTrue(stored.projection.dependsOnFonts)
        assertSame(fonts, stored.projection.fontResolver)
        assertSame(ports.projected, tree)
    }

    @Test
    fun `a tree with parts left out for a limit is not kept`() {
        val ports = FakePorts(cached = null)
        val key = DocProjectionKey(document = ports.input, resolverToken = Any(), viewport = null)
        ports.budget.admits(elements = 1, parts = 0, IssueSink { })

        val tree = ports.project(ProjectionStore(ports.cache, key, dependsOnFonts = false, fontResolver = null))

        assertSame(ports.projected, tree)
        assertEquals(emptyList(), ports.stores)
    }

    @Test
    fun `a hit projects nothing but reports the kept issues and then the dropped effects`() {
        val cached = ArrayList<Renderable>()
        val ports = FakePorts(cached = KeptProjection(cached, issues = listOf(warning("kept issue"))))
        val key = DocProjectionKey(document = ports.input, resolverToken = Any(), viewport = null)

        val reused = ports.reuse(key, fontResolver = null)

        assertEquals(listOf("get", "report"), ports.events)
        assertEquals(listOf("kept issue", "report issue"), ports.issues)
        assertSame(cached, reused)
        assertSame(cached, ports.reported.single())
        assertEquals(emptyList(), ports.stores)
    }
}

/** One recorded [DocumentProjectionCache.put]. */
private class Stored(
    val key: DocProjectionKey,
    val projection: KeptProjection,
)

/**
 * Every port of [ReuseProjection] and [ProjectDocument] as a fake writing to
 * one shared event log. The cache answers every lookup with [cached].
 */
private class FakePorts(
    private val cached: KeptProjection?,
) {
    val input: SvgDocument = svgDoc()
    val projected: List<Renderable> = ArrayList()
    val budget: CreationBudget = CreationBudget(0)
    val events: MutableList<String> = mutableListOf()
    val issues: MutableList<String> = mutableListOf()
    val reported: MutableList<List<Renderable>> = mutableListOf()
    val lookups: MutableList<DocProjectionKey> = mutableListOf()
    val lookupFonts: MutableList<Any?> = mutableListOf()
    val stores: MutableList<Stored> = mutableListOf()

    val projector: TreeProjector =
        TreeProjector { document, budget, onIssue ->
            events += "project"
            assertSame(input, document)
            assertSame(this.budget, budget)
            onIssue(warning("project issue"))
            projected
        }

    val cache: DocumentProjectionCache =
        object : DocumentProjectionCache {
            override fun get(
                key: DocProjectionKey,
                fontResolver: Any?,
            ): KeptProjection? {
                events += "get"
                lookups += key
                lookupFonts += fontResolver
                return cached
            }

            override fun put(
                key: DocProjectionKey,
                projection: KeptProjection,
                drawn: SvgDocument,
            ) {
                events += "put"
                stores += Stored(key, projection)
            }
        }

    private val droppedEffects: DroppedEffectReporter =
        DroppedEffectReporter { tree, onIssue ->
            events += "report"
            reported += tree
            onIssue(warning("report issue"))
        }

    fun issue(issue: SvgIssue) {
        issues += issue.message
    }

    /** Look [key] up in [cache] for [fontResolver] through [ReuseProjection]. */
    fun reuse(
        key: DocProjectionKey,
        fontResolver: Any?,
    ): List<Renderable>? = ReuseProjection(droppedEffects)(cache, key, fontResolver, ::issue)

    /** Project [input] through [ProjectDocument], storing into [store] when given. */
    fun project(store: ProjectionStore?): List<Renderable> = ProjectDocument(droppedEffects)(input, projector, budget, ::issue, store)
}

private fun warning(message: String): SvgIssue = SvgIssue(Severity.Warning, message, null)
