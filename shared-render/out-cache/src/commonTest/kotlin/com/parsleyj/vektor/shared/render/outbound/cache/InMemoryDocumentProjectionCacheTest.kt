package com.parsleyj.vektor.shared.render.outbound.cache

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.SizedImageKey
import com.parsleyj.vektor.shared.render.domain.DocProjectionKey
import com.parsleyj.vektor.shared.render.domain.KeptProjection
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.scene.ProjectionToken

/**
 * Unit tests for [InMemoryDocumentProjectionCache] and [DocProjectionKey].
 *
 * All tests operate directly on the cache data structures with no Compose,
 * no Skiko, and no IO — pure in-memory assertions that compile in commonTest.
 */
class InMemoryDocumentProjectionCacheTest {
    // -------------------------------------------------------------------------
    // U1 — get/put round-trip
    //
    // put(k, KeptProjection(tree)) then get(k) must return the same tree (referential equality
    // for a List).
    // -------------------------------------------------------------------------

    @Test
    fun `U1 get after put returns the stored tree`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val tree: List<Renderable> = emptyList()

        cache.put(key = key, projection = KeptProjection(tree = tree))

        val retrieved = cache.get(key = key)
        assertNotNull(actual = retrieved, message = "get() returned null after put()")
        assertEquals(
            expected = tree,
            actual = retrieved.tree,
            message = "get() returned a different list than was put()",
        )
    }

    @Test
    fun `U1 get after put returns the SAME list instance`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        // Use a distinct non-singleton list so assertSame is meaningful.
        val tree: List<Renderable> = ArrayList()

        cache.put(key = key, projection = KeptProjection(tree = tree))

        val retrieved = cache.get(key = key)
        assertNotNull(actual = retrieved, message = "get() returned null after put()")
        // Reference equality: the cache must hand back the exact same instance.
        assertSame(
            expected = tree,
            actual = retrieved.tree,
            message = "get() should return the SAME list instance that was put()",
        )
    }

    // -------------------------------------------------------------------------
    // U2 — miss counting
    //
    // A fresh cache: get() on an absent key bumps misses; a subsequent get()
    // on a present key (after put) does NOT bump misses.
    // -------------------------------------------------------------------------

    @Test
    fun `U2 a cache miss increments misses by one`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )

        // Miss: key is absent.
        cache.get(key = key)

        assertEquals(
            expected = 1,
            actual = cache.misses,
            message = "misses should be 1 after one cache miss",
        )
    }

    @Test
    fun `U2 a cache hit does not increment misses`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val tree: List<Renderable> = emptyList()

        // Miss: key is absent → misses becomes 1.
        cache.get(key = key)
        // Populate.
        cache.put(key = key, projection = KeptProjection(tree = tree))
        // Hit: key is present → misses must NOT increment.
        cache.get(key = key)

        assertEquals(
            expected = 1,
            actual = cache.misses,
            message = "a cache hit must not increment misses",
        )
    }

    @Test
    fun `U2 resetMisses brings misses back to zero`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )

        // Two misses.
        cache.get(key = key)
        cache.get(key = key)
        // Reset.
        cache.resetMisses()

        assertEquals(
            expected = 0,
            actual = cache.misses,
            message = "misses should be 0 after resetMisses()",
        )
    }

    // -------------------------------------------------------------------------
    // U3 — distinct keys don't collide
    //
    // Keys that differ only on ONE axis (resolverToken / viewport)
    // must be separate entries. Putting under key-A must NOT satisfy get(key-B).
    // -------------------------------------------------------------------------

    @Test
    fun `U3 keys differing by resolverToken are distinct entries`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val resolverA = object : Any() {}
        val resolverB = object : Any() {}
        val keyA =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = resolverA),
                viewport = null,
            )
        val keyB =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = resolverB),
                viewport = null,
            )
        val treeA: List<Renderable> = listOf()

        cache.put(key = keyA, projection = KeptProjection(tree = treeA))

        assertNull(
            actual = cache.get(key = keyB),
            message = "get(keyB) should be null — resolverToken differs; the two keys must not share an entry",
        )
    }

    @Test
    fun `U3 keys differing by viewport value are distinct entries`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val viewportA = Rect(x = 0f, y = 0f, width = 100f, height = 100f)
        val viewportB = Rect(x = 0f, y = 0f, width = 200f, height = 200f)
        val keyA =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = viewportA,
            )
        val keyB =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = viewportB,
            )
        val treeA: List<Renderable> = listOf()

        cache.put(key = keyA, projection = KeptProjection(tree = treeA))

        assertNull(
            actual = cache.get(key = keyB),
            message = "get(keyB) should be null — viewport value differs; the two keys must not share an entry",
        )
    }

    @Test
    fun `U3 key with null viewport is distinct from key with non-null viewport`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val keyNull =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val keyNonNull =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
            )
        val tree: List<Renderable> = listOf()

        cache.put(key = keyNull, projection = KeptProjection(tree = tree))

        assertNull(
            actual = cache.get(key = keyNonNull),
            message = "get(keyNonNull) should be null — viewport=null vs Rect(...); distinct entries",
        )
    }

    // -------------------------------------------------------------------------
    // U4 — document identity (reference) semantics
    //
    // Two DocProjectionKeys with the SAME SvgDocument instance + equal other
    // axes → equal keys → share one cache entry.
    // Two DocProjectionKeys with DIFFERENT SvgDocument instances → distinct
    // keys → separate entries.
    // -------------------------------------------------------------------------

    @Test
    fun `U4 same document instance plus equal axes produce a cache hit`() {
        val cache = InMemoryDocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key1 =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val key2 =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val tree: List<Renderable> = ArrayList()

        cache.put(key = key1, projection = KeptProjection(tree = tree))

        val hit = cache.get(key = key2)
        assertNotNull(actual = hit, message = "get(key2) returned null — same doc instance should be a cache hit")
        assertSame(
            expected = tree,
            actual = hit.tree,
            message = "get(key2) should return the same tree instance; same SvgDocument reference must equal",
        )
    }

    @Test
    fun `U4 distinct document instances with equal structure are different keys`() {
        val cache = InMemoryDocumentProjectionCache()
        // Two independently-built docs — structurally identical, but different references.
        val doc1 = simpleSvgDoc()
        val doc2 = simpleSvgDoc()
        val key1 =
            DocProjectionKey(
                document = doc1,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val key2 =
            DocProjectionKey(
                document = doc2,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val tree: List<Renderable> = ArrayList()

        cache.put(key = key1, projection = KeptProjection(tree = tree))

        assertNull(
            actual = cache.get(key = key2),
            message =
                "get(key2) should be null — different SvgDocument instances are distinct keys " +
                    "even when the document content is structurally identical (reference-identity axis)",
        )
    }

    // -------------------------------------------------------------------------
    // U5 — bounded LRU eviction
    //
    // Cache of capacity 2: put K1, K2; hit K1 (making K2 the LRU); put K3
    // → K2 (LRU) is evicted; K1 and K3 are resident.
    // -------------------------------------------------------------------------

    @Test
    fun `U5 LRU eviction removes the least-recently-used entry on overflow`() {
        val cache = InMemoryDocumentProjectionCache(maxEntries = 2)
        val doc1 = simpleSvgDoc()
        val doc2 = simpleSvgDoc()
        val doc3 = simpleSvgDoc()
        val k1 = DocProjectionKey(document = doc1, resolverToken = ProjectionToken(value = Unit), viewport = null)
        val k2 = DocProjectionKey(document = doc2, resolverToken = ProjectionToken(value = Unit), viewport = null)
        val k3 = DocProjectionKey(document = doc3, resolverToken = ProjectionToken(value = Unit), viewport = null)
        val tree1: List<Renderable> = ArrayList()
        val tree2: List<Renderable> = ArrayList()
        val tree3: List<Renderable> = ArrayList()

        cache.put(key = k1, projection = KeptProjection(tree = tree1)) // LRU order: [K1]
        cache.put(key = k2, projection = KeptProjection(tree = tree2)) // LRU order: [K1, K2]
        cache.get(key = k1) // Touch K1 → it becomes MRU; LRU order: [K2, K1]
        cache.put(key = k3, projection = KeptProjection(tree = tree3)) // Capacity exceeded → evict LRU = K2; LRU order: [K1, K3]

        assertNull(
            actual = cache.get(key = k2),
            message = "K2 should have been evicted as the LRU entry when K3 was inserted",
        )
        assertNotNull(
            actual = cache.get(key = k1),
            message = "K1 should still be resident — it was touched before K3 was inserted",
        )
        assertNotNull(
            actual = cache.get(key = k3),
            message = "K3 should be resident — it was just put()",
        )
    }

    // -------------------------------------------------------------------------
    // U6 — disabled cache (maxEntries = 0)
    //
    // Every get() returns null; every put() counts as a miss (the caller
    // always computes); nothing is stored.
    // -------------------------------------------------------------------------

    @Test
    fun `U6 disabled cache - every get returns null`() {
        val cache = InMemoryDocumentProjectionCache(maxEntries = 0)
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = ProjectionToken(value = Unit),
                viewport = null,
            )
        val tree: List<Renderable> = listOf()

        cache.put(key = key, projection = KeptProjection(tree = tree))

        assertNull(
            actual = cache.get(key = key),
            message = "maxEntries=0 cache must always return null — it stores nothing",
        )
    }

    @Test
    fun `U6 disabled cache - every put counts as a miss`() {
        val cache = InMemoryDocumentProjectionCache(maxEntries = 0)
        val doc1 = simpleSvgDoc()
        val doc2 = simpleSvgDoc()
        val k1 = DocProjectionKey(document = doc1, resolverToken = ProjectionToken(value = Unit), viewport = null)
        val k2 = DocProjectionKey(document = doc2, resolverToken = ProjectionToken(value = Unit), viewport = null)

        cache.put(key = k1, projection = KeptProjection(tree = emptyList()))
        cache.put(key = k2, projection = KeptProjection(tree = emptyList()))

        assertEquals(
            expected = 2,
            actual = cache.misses,
            message =
                "maxEntries=0 cache: each put() is a miss because nothing is ever stored; " +
                    "expected misses=2, got ${cache.misses}",
        )
    }

    // -------------------------------------------------------------------------
    // U7 — limit in bytes
    // -------------------------------------------------------------------------

    @Test
    fun `U7 drawings above the limit in bytes push out the oldest`() {
        val cache = InMemoryDocumentProjectionCache(maxBytes = 2 * PICTURE_BYTES + SPARE_BYTES)
        val keys = List(size = 3) { cache.putPictures(pictureOf(side = PICTURE_SIDE)) }

        assertNull(actual = cache.get(key = keys[0]), message = "three pictures do not fit, so the oldest drawing goes")
        assertNotNull(actual = cache.get(key = keys[1]))
        assertNotNull(actual = cache.get(key = keys[2]))
    }

    @Test
    fun `U7 a drawing larger than the limit is not kept and pushes nothing out`() {
        val cache = InMemoryDocumentProjectionCache(maxBytes = 2 * PICTURE_BYTES + SPARE_BYTES)
        val small = cache.putPictures(pictureOf(side = PICTURE_SIDE))
        val large = cache.putPictures(pictureOf(side = 2 * PICTURE_SIDE))

        assertNull(actual = cache.get(key = large))
        assertNotNull(actual = cache.get(key = small))
    }

    @Test
    fun `U7 a picture that a drawing shows twice counts once`() {
        val cache = InMemoryDocumentProjectionCache(maxBytes = PICTURE_BYTES + SPARE_BYTES)
        val picture = pictureOf(side = PICTURE_SIDE)

        assertNotNull(actual = cache.get(key = cache.putPictures(picture, picture)))
    }

    @Test
    fun `U7 a drawing put again counts once`() {
        val cache = InMemoryDocumentProjectionCache(maxBytes = 2 * PICTURE_BYTES + SPARE_BYTES)
        val first = cache.putPictures(pictureOf(side = PICTURE_SIDE))
        val again = cache.putPictures(pictureOf(side = PICTURE_SIDE))

        repeat(times = 2) { cache.put(key = again, projection = KeptProjection(tree = emptyList())) }

        assertNotNull(actual = cache.get(key = first))
    }

    @Test
    fun `U7 a picture inside a pattern and one inside a filter count`() {
        for (definition in listOf(
            patternWith(picture = pictureOf(side = PICTURE_SIDE)),
            filterWith(picture = pictureOf(side = PICTURE_SIDE)),
        )) {
            val cache = InMemoryDocumentProjectionCache(maxBytes = PICTURE_BYTES)

            val key = cache.putDrawingOf(nodes = listOf(element = definition))

            assertNull(actual = cache.get(key = key), message = "the picture in ${definition::class.simpleName}")
        }
    }

    @Test
    fun `U7 a reduced picture counts the pixels it keeps`() {
        val cache = InMemoryDocumentProjectionCache(maxBytes = PICTURE_BYTES + SPARE_BYTES)
        val key = ReducedKey(pixelWidth = PICTURE_SIDE, pixelHeight = PICTURE_SIDE)

        assertNotNull(
            actual = cache.get(key = cache.putPictures(ImageRef.Resolved(key = key, width = 8000, height = 8000))),
        )
    }

    @Test
    fun `U7 shapes and path data count without any picture`() {
        val cache = InMemoryDocumentProjectionCache(maxBytes = SPARE_BYTES)
        val line =
            PathData(
                commands = List(size = LONG_PATH) { PathCommand.LineTo(x = it.toFloat(), y = 0f) }.toPersistentList(),
            )

        assertNull(actual = cache.get(key = cache.putDrawingOf(nodes = listOf(element = Build.path(d = line)))))
    }

    @Test
    fun `the texts of the issues count`() {
        val cache = InMemoryDocumentProjectionCache(maxEntries = 2, maxBytes = PICTURE_SIDE.toLong() * PICTURE_SIDE)
        val key = DocProjectionKey(document = simpleSvgDoc(), resolverToken = ProjectionToken(value = Unit), viewport = null)
        val text = "x".repeat(n = PICTURE_SIDE * PICTURE_SIDE)

        cache.put(
            key = key,
            projection =
                KeptProjection(
                    tree = emptyList(),
                    issues = listOf(element = SvgIssue(severity = Severity.Warning, message = text, source = null)),
                ),
        )

        assertNull(actual = cache.get(key = key))
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (house rules: no local functions)
// ---------------------------------------------------------------------------

/**
 * Minimal [com.parsleyj.vektor.document.model.SvgDocument] for cache-key tests — one
 * circle inside a 100×100 viewBox. Each call mints a new instance, so two
 * calls produce reference-distinct documents with identical structure.
 */
private fun simpleSvgDoc() =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            circle(
                cx = 50f,
                cy = 50f,
                r = 25f,
                style = Style(fill = Paint.Solid(color = TestColors.RED)),
            )
        }
    }

private const val PICTURE_SIDE: Int = 64

/** What a picture of [PICTURE_SIDE] by [PICTURE_SIDE] pixels takes. */
private const val PICTURE_BYTES: Long = 16_384L

/** Room for the few elements around the pictures of a test, and for less than one picture. */
private const val SPARE_BYTES: Long = 8_000L

/** Commands of a path that is larger than [SPARE_BYTES] in any representation. */
private const val LONG_PATH: Int = 2_000

private class StubPicture : ImageRef.CustomKey

/** A decoded key whose kept raster is smaller than the size it declares. */
private class ReducedKey(
    override val pixelWidth: Int,
    override val pixelHeight: Int,
) : SizedImageKey

private fun pictureOf(side: Int): ImageRef.Resolved =
    ImageRef.Resolved(key = StubPicture(), width = side, height = side)

/** Stores a drawing of a new document that shows [pictures], and returns its key. */
private fun InMemoryDocumentProjectionCache.putPictures(vararg pictures: ImageRef.Resolved): DocProjectionKey =
    putDrawingOf(nodes = pictures.map { Build.image(href = it) })

private fun InMemoryDocumentProjectionCache.putDrawingOf(nodes: List<SvgNode>): DocProjectionKey {
    val document = Build.document(root = Build.svg(viewBox = null, children = nodes.toPersistentList()))
    val key = DocProjectionKey(document = document, resolverToken = ProjectionToken(value = Unit), viewport = null)
    put(key = key, projection = KeptProjection(tree = emptyList()))
    return key
}

private fun patternWith(picture: ImageRef.Resolved): SvgNode =
    Build.pattern(tile = persistentListOf(Build.image(href = picture)))

private fun filterWith(picture: ImageRef.Resolved): SvgNode =
    Build.filter(
        primitives =
            persistentListOf(
                FilterPrimitive.Image(
                    href = "a.png",
                    preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                    image = picture,
                ),
            ),
    )
