package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.polyline
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The memo is limited in bytes, not only in entries. The entry of the root holds
 * the whole document, new after every edit, so an animated document of a
 * thousand elements would fill the memory of an app in half a minute.
 */
class ProjectionCacheLimitTest {
    @Test
    fun `versions of an edited document beyond the limit are dropped oldest first`() {
        val cache = ProjectionCache(maxBytes = 3 * LARGE_DOCUMENT_BYTES)
        val versions = List(6) { version -> largeDocument().restyle(EDITED_ID) { it.copy(opacity = version / 10f) } }
        versions.forEach { projectThrough(cache, it, viewport = null) }

        assertEquals(0, missesOf(cache, versions.last()), "the newest version is still there")
        assertTrue(missesOf(cache, versions.first()) > 0, "the oldest version is gone")
    }

    @Test
    fun `a part larger than the limit is not kept and pushes nothing out`() {
        val cache = ProjectionCache(maxBytes = LARGE_DOCUMENT_BYTES)
        val small = svgDoc(viewBox = VIEW_BOX) { circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = SIBLING_ID) }
        projectThrough(cache, small, viewport = null)
        val points = List(LONG_LINE) { Point(it.toFloat(), 0f) }.toPersistentList()
        val large = svgDoc(viewBox = VIEW_BOX) { polyline(points = points, style = Style()) }

        assertEquals(ROOT_AND_LEAF, missesOf(cache, large))
        assertEquals(ROOT_AND_LEAF, missesOf(cache, large), "nothing of it was kept")
        assertEquals(0, missesOf(cache, small))
    }

    @Test
    fun `a document of ten thousand elements stays whole by default`() {
        val cache = ProjectionCache()
        val document = svgDoc(viewBox = VIEW_BOX) { repeat(10_000) { circle(cx = it.toFloat(), cy = 5f, r = 5f, style = Style()) } }
        projectThrough(cache, document, viewport = null)

        assertEquals(0, missesOf(cache, document))
    }
}

/** Above the counted size of [largeDocument] with its parts, and below that of the long line. */
private const val LARGE_DOCUMENT_BYTES: Long = 150_000L

private const val LONG_LINE: Int = 10_000

private val VIEW_BOX: Rect = Rect(0f, 0f, 100f, 100f)

private fun missesOf(
    cache: ProjectionCache,
    document: SvgDocument,
): Int {
    cache.resetMisses()
    projectThrough(cache, document, viewport = null)
    return cache.misses
}

private fun largeDocument(): SvgDocument =
    svgDoc(viewBox = VIEW_BOX) {
        circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = EDITED_ID)
        repeat(100) { circle(cx = it.toFloat(), cy = 50f, r = 5f, style = Style()) }
    }
