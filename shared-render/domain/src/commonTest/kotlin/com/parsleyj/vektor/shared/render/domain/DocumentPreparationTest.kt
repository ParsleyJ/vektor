package com.parsleyj.vektor.shared.render.domain

import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.scene.projection.Renderable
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
        val ports = Ports(cached = KeptProjection(tree = ArrayList()))

        val tree = ports.project(store = null)

        assertEquals(expected = listOf("project", "report"), actual = ports.events)
        assertEquals(expected = listOf("project issue", "report issue"), actual = ports.issues)
        assertSame(expected = ports.projected, actual = tree)
        assertSame(expected = ports.projected, actual = ports.reported.single())
    }

    @Test
    fun `a miss looks up then projecting stores before it reports`() {
        val ports = Ports(cached = null)
        val token = ProjectionToken(value = Any())
        val fonts = ProjectionToken(value = Any())
        val key = DocProjectionKey(document = ports.input, resolverToken = token, viewport = null)

        val reused = ports.reuse(key = key, fontResolver = fonts)
        val tree =
            ports.project(
                store =
                    ProjectionStore(
                        cache = ports.cache,
                        key = key,
                        dependsOnFonts = true,
                        fontResolver = fonts,
                        loadIssues = listOf(element = warning(message = "load issue")),
                    ),
            )

        assertNull(actual = reused)
        assertEquals(expected = listOf("get", "project", "put", "report"), actual = ports.events)
        assertEquals(expected = listOf("project issue", "report issue"), actual = ports.issues)
        assertEquals(expected = listOf(element = key), actual = ports.lookups)
        assertEquals(expected = listOf<Any?>(element = fonts), actual = ports.lookupFonts)
        val stored = ports.stores.single()
        assertEquals(expected = key, actual = stored.key)
        assertSame(expected = ports.projected, actual = stored.projection.tree)
        assertEquals(
            expected = listOf("load issue", "project issue"),
            actual = stored.projection.issues.map { it.message },
        )
        assertTrue(actual = stored.projection.dependsOnFonts)
        assertSame(expected = fonts, actual = stored.projection.fontResolver)
        assertSame(expected = ports.projected, actual = tree)
    }

    @Test
    fun `a tree with parts left out for a limit is not kept`() {
        val ports = Ports(cached = null)
        val key = DocProjectionKey(document = ports.input, resolverToken = ProjectionToken(value = Any()), viewport = null)
        ports.budget.admits(elements = 1, parts = 0, issues = IssueSink { })

        val tree =
            ports.project(
                store = ProjectionStore(cache = ports.cache, key = key, dependsOnFonts = false, fontResolver = null),
            )

        assertSame(expected = ports.projected, actual = tree)
        assertEquals(expected = emptyList(), actual = ports.stores)
    }

    @Test
    fun `a hit projects nothing but reports the kept issues and then the dropped effects`() {
        val cached = ArrayList<Renderable>()
        val ports =
            Ports(
                cached = KeptProjection(tree = cached, issues = listOf(element = warning(message = "kept issue"))),
            )
        val key = DocProjectionKey(document = ports.input, resolverToken = ProjectionToken(value = Any()), viewport = null)

        val reused = ports.reuse(key = key, fontResolver = null)

        assertEquals(expected = listOf("get", "report"), actual = ports.events)
        assertEquals(expected = listOf("kept issue", "report issue"), actual = ports.issues)
        assertSame(expected = cached, actual = reused)
        assertSame(expected = cached, actual = ports.reported.single())
        assertEquals(expected = emptyList(), actual = ports.stores)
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
private class Ports(
    private val cached: KeptProjection?,
) {
    val input: SvgDocument = svgDoc()
    val projected: List<Renderable> = ArrayList()
    val budget: CreationBudget = CreationBudget(maxCreatedElements = 0)
    val events: MutableList<String> = mutableListOf()
    val issues: MutableList<String> = mutableListOf()
    val reported: MutableList<List<Renderable>> = mutableListOf()
    val lookups: MutableList<DocProjectionKey> = mutableListOf()
    val lookupFonts: MutableList<ProjectionToken?> = mutableListOf()
    val stores: MutableList<Stored> = mutableListOf()

    val projector: TreeProjector =
        TreeProjector { document, budget, onIssue ->
            events += "project"
            assertSame(expected = input, actual = document)
            assertSame(expected = this.budget, actual = budget)
            onIssue(warning(message = "project issue"))
            projected
        }

    val cache: DocumentProjectionCache =
        object : DocumentProjectionCache {
            override val misses: Int
                get() = 0

            override fun resetMisses() {
                // no misses are counted by this fake
            }

            override fun get(
                key: DocProjectionKey,
                fontResolver: ProjectionToken?,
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
                stores += Stored(key = key, projection = projection)
            }
        }

    private val droppedEffects: DroppedEffectReporter =
        DroppedEffectReporter { tree, onIssue ->
            events += "report"
            reported += tree
            onIssue(warning(message = "report issue"))
        }

    fun issue(issue: SvgIssue) {
        issues += issue.message
    }

    /** Look [key] up in [cache] for [fontResolver] through [ReuseProjection]. */
    fun reuse(
        key: DocProjectionKey,
        fontResolver: ProjectionToken?,
    ): List<Renderable>? =
        ReuseProjection(
            droppedEffects = droppedEffects,
        )(cache = cache, key = key, fontResolver = fontResolver, onIssue = ::issue)

    /** Project [input] through [ProjectDocument], storing into [store] when given. */
    fun project(store: ProjectionStore?): List<Renderable> =
        ProjectDocument(
            droppedEffects = droppedEffects,
        )(document = input, projector = projector, budget = budget, onIssue = ::issue, store = store)
}

private fun warning(message: String): SvgIssue = SvgIssue(severity = Severity.Warning, message = message, source = null)
