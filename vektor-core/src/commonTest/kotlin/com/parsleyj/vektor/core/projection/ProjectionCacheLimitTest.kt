package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.polyline
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.core.projection.internal.domain.KeptPart
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.persistentListOf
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
    fun `evicting a middle entry retains the leaf through the outer entry`() {
        val leaf = KeptPart(size = 100)
        val middle = KeptPart(size = 200)
        val outer = KeptPart(size = 300)
        val added =
            listOf(
                leaf.keepAround(inside = emptyList()),
                middle.keepAround(inside = listOf(element = leaf)),
                outer.keepAround(inside = listOf(element = middle)),
            )
        val freed = listOf(middle.drop(), leaf.drop(), outer.drop())
        assertEquals(expected = listOf(0L, 0L, 300L), actual = freed)
        assertEquals(expected = added.sum(), actual = freed.sum())
    }

    @Test
    fun `evicting nested entries from leaf to outer retains their bytes`() {
        val leaf = KeptPart(size = 100)
        val middle = KeptPart(size = 200)
        val outer = KeptPart(size = 300)
        val added =
            listOf(
                leaf.keepAround(inside = emptyList()),
                middle.keepAround(inside = listOf(element = leaf)),
                outer.keepAround(inside = listOf(element = middle)),
            )
        val freed = listOf(leaf.drop(), middle.drop(), outer.drop())
        assertEquals(expected = listOf(0L, 0L, 300L), actual = freed)
        assertEquals(expected = added.sum(), actual = freed.sum())
    }

    @Test
    fun `evicting the outer entry first frees only its own bytes`() {
        val leaf = KeptPart(size = 100)
        val middle = KeptPart(size = 200)
        val outer = KeptPart(size = 300)
        val added =
            listOf(
                leaf.keepAround(inside = emptyList()),
                middle.keepAround(inside = listOf(element = leaf)),
                outer.keepAround(inside = listOf(element = middle)),
            )
        val freed = listOf(outer.drop(), middle.drop(), leaf.drop())
        assertEquals(expected = listOf(100L, 100L, 100L), actual = freed)
        assertEquals(expected = added.sum(), actual = freed.sum())
    }

    @Test
    fun `evicting two middle entries retains the leaf through both`() {
        val leaf = KeptPart(size = 100)
        val inner = KeptPart(size = 200)
        val middle = KeptPart(size = 300)
        val outer = KeptPart(size = 400)
        val added =
            listOf(
                leaf.keepAround(inside = emptyList()),
                inner.keepAround(inside = listOf(element = leaf)),
                middle.keepAround(inside = listOf(element = inner)),
                outer.keepAround(inside = listOf(element = middle)),
            )
        val freed = listOf(middle.drop(), inner.drop(), leaf.drop(), outer.drop())
        assertEquals(expected = listOf(0L, 0L, 0L, 400L), actual = freed)
        assertEquals(expected = added.sum(), actual = freed.sum())
    }

    @Test
    fun `keeping a dropped part again transfers its bytes back from its holder`() {
        val leaf = KeptPart(size = 100)
        val outer = KeptPart(size = 200)
        val added =
            mutableListOf(leaf.keepAround(inside = emptyList()), outer.keepAround(inside = listOf(element = leaf)))
        val firstDrop = leaf.drop()
        added.add(element = leaf.keepAround(inside = emptyList()))
        val freed = listOf(firstDrop, outer.drop(), leaf.drop())
        assertEquals(expected = listOf(0L, 100L, 100L), actual = freed)
        assertEquals(expected = added.sum(), actual = freed.sum())
    }

    @Test
    fun `a part can be kept again after its holder is dropped and kept again`() {
        val leaf = KeptPart(size = 100)
        val middle = KeptPart(size = 200)
        val outer = KeptPart(size = 300)
        val added =
            mutableListOf(
                leaf.keepAround(inside = emptyList()),
                middle.keepAround(inside = listOf(element = leaf)),
                outer.keepAround(inside = listOf(element = middle)),
            )
        val middleDrop = middle.drop()
        val leafDrop = leaf.drop()
        added.add(element = middle.keepAround(inside = emptyList()))
        added.add(element = leaf.keepAround(inside = emptyList()))
        val freed = listOf(middleDrop, leafDrop, outer.drop(), middle.drop(), leaf.drop())
        assertEquals(expected = listOf(0L, 0L, 100L, 100L, 100L), actual = freed)
        assertEquals(expected = added.sum(), actual = freed.sum())
    }

    @Test
    fun `versions of an edited document beyond the limit are dropped oldest first`() {
        val cache = ProjectionCache(maxBytes = 3 * LARGE_DOCUMENT_BYTES)
        val versions =
            List(size = 6) { version ->
                largeDocument().restyle(svgId = EDITED_ID) {
                    it.copy(
                        opacity =
                            version / 10f,
                    )
                }
            }
        versions.forEach { projectThrough(cache = cache, doc = it, viewport = null) }

        assertEquals(
            expected = 0,
            actual = missesOf(cache = cache, document = versions.last()),
            message = "the newest version is still there",
        )
        assertTrue(
            actual = missesOf(cache = cache, document = versions.first()) > 0,
            message = "the oldest version is gone",
        )
    }

    @Test
    fun `a part larger than the limit is not kept and pushes nothing out`() {
        val cache = ProjectionCache(maxBytes = LARGE_DOCUMENT_BYTES)
        val small = svgDoc(viewBox = VIEW_BOX) { circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = SIBLING_ID) }
        projectThrough(cache = cache, doc = small, viewport = null)
        val points = List(size = LONG_LINE) { Point(x = it.toFloat(), y = 0f) }.toPersistentList()
        val large = svgDoc(viewBox = VIEW_BOX) { polyline(points = points, style = Style()) }

        assertEquals(expected = ROOT_AND_LEAF, actual = missesOf(cache = cache, document = large))
        assertEquals(
            expected = ROOT_AND_LEAF,
            actual = missesOf(cache = cache, document = large),
            message = "nothing of it was kept",
        )
        assertEquals(expected = 0, actual = missesOf(cache = cache, document = small))
    }

    @Test
    fun `a document of ten thousand elements stays whole by default`() {
        val cache = ProjectionCache()
        val document =
            svgDoc(
                viewBox = VIEW_BOX,
            ) { repeat(times = 10_000) { circle(cx = it.toFloat(), cy = 5f, r = 5f, style = Style()) } }
        projectThrough(cache = cache, doc = document, viewport = null)

        assertEquals(expected = 0, actual = missesOf(cache = cache, document = document))
    }

    @Test
    fun `an edit deep inside many groups computes only the way to it again`() {
        val cache = ProjectionCache()
        val document = svgDoc(viewBox = VIEW_BOX) { nested(depth = DEPTH) { largeDocumentContent(circles = 5_000) } }
        projectThrough(cache = cache, doc = document, viewport = null)

        assertEquals(
            expected = DEPTH + ROOT_AND_LEAF,
            actual =
                missesOf(
                    cache = cache,
                    document =
                        document.restyle(
                            svgId = EDITED_ID,
                        ) {
                            it.copy(opacity = .5f)
                        },
                ),
        )
    }

    @Test
    fun `a document that outlives the entries of its parts still counts whole`() {
        val cache = ProjectionCache(maxBytes = 5 * LARGE_DOCUMENT_BYTES / 2)
        val shown = largeDocument()
        val others = List(size = 5) { largeDocument() }
        projectThrough(cache = cache, doc = shown, viewport = null)
        for (other in others) {
            projectThrough(cache = cache, doc = other, viewport = null)
            projectThrough(cache = cache, doc = shown, viewport = null)
        }

        assertEquals(expected = 0, actual = missesOf(cache = cache, document = shown))
        assertTrue(actual = missesOf(cache = cache, document = others[3]) > 0, message = "no room for a third one")
    }

    @Test
    fun `text and gradient stops count`() {
        val positions = List(size = 1_000) { it.toFloat() }.toPersistentList()
        val stops = List(size = 1_000) { SvgStop(offset = it / 1_000f) }.toPersistentList()
        val contents =
            mapOf(
                "characters" to Build.text(runs = persistentListOf(SvgTextRun.Text(content = "a".repeat(n = 20_000)))),
                "positions" to Build.text(runs = persistentListOf(SvgTextRun.Tspan(xList = positions))),
                "stops" to Build.linearGradient(id = "g", stops = stops),
            )
        for (entry in contents) {
            val what = entry.key
            val cache = ProjectionCache(maxBytes = 3 * LARGE_DOCUMENT_BYTES)
            val versions =
                List(
                    size = 8,
                ) { version ->
                    Build.document(
                        root =
                            Build.svg(
                                viewBox = VIEW_BOX,
                                id = "v$version",
                                children = persistentListOf(entry.value),
                            ),
                    )
                }
            versions.forEach { projectThrough(cache = cache, doc = it, viewport = null) }

            assertEquals(expected = 0, actual = missesOf(cache = cache, document = versions.last()), message = what)
            assertTrue(
                actual = missesOf(cache = cache, document = versions.first()) > 0,
                message = "$what of the oldest version are gone",
            )
        }
    }

    /** The root holds a picture, so it is not here, but every version has definitions of its own. */
    @Test
    fun `the definitions of a document with a picture count`() {
        val cache = ProjectionCache(maxBytes = 3 * LARGE_DOCUMENT_BYTES)
        val picture = ImageRef.Resolved(key = TestPicture, width = 1, height = 1)
        val document =
            svgDoc(viewBox = VIEW_BOX) {
                clipPath(id = "c") { largeDocumentContent(circles = 100) }
                image(href = picture, width = 1f, height = 1f)
                circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = SIBLING_ID)
            }
        val versions =
            List(size = 12) { version ->
                document.restyle(svgId = SIBLING_ID) {
                    it.copy(
                        opacity =
                            version / 20f,
                    )
                }
            }
        versions.forEach { projectThrough(cache = cache, doc = it, viewport = null) }

        assertEquals(expected = 0, actual = missesOf(cache = cache, document = versions.last()))
        assertEquals(
            expected = 1,
            actual = missesOf(cache = cache, document = versions.first()),
            message = "the oldest version is gone",
        )
    }
}

private object TestPicture : ImageRef.CustomKey

private const val DEPTH: Int = 30

/** Just above the counted size of [largeDocument], and below that of the long line. */
private const val LARGE_DOCUMENT_BYTES: Long = 70_000L

private const val LONG_LINE: Int = 10_000

private val VIEW_BOX: Rect = Rect(x = 0f, y = 0f, width = 100f, height = 100f)

private fun missesOf(
    cache: ProjectionCache,
    document: SvgDocument,
): Int {
    cache.resetMisses()
    projectThrough(cache = cache, doc = document, viewport = null)
    return cache.misses
}

private fun largeDocument(): SvgDocument = svgDoc(viewBox = VIEW_BOX) { largeDocumentContent(circles = 100) }

context(_: ContainerScope)
private fun largeDocumentContent(circles: Int) {
    circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = EDITED_ID)
    repeat(times = circles) { circle(cx = it.toFloat(), cy = 50f, r = 5f, style = Style()) }
}

context(_: ContainerScope)
private fun nested(
    depth: Int,
    content: context(ContainerScope) () -> Unit,
) {
    if (depth == 0) {
        content()
    } else {
        g { nested(depth = depth - 1, content = content) }
    }
}
