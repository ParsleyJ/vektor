package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Unit tests for [DocumentProjectionCache] and [DocProjectionKey].
 *
 * All tests operate directly on the cache data structures with no Compose,
 * no Skiko, and no IO — pure in-memory assertions that compile in commonTest.
 */
class DocumentProjectionCacheUnitTest {
    // -------------------------------------------------------------------------
    // U1 — get/put round-trip
    //
    // put(k, tree) then get(k) must return the same tree (referential equality
    // for a List).
    // -------------------------------------------------------------------------

    @Test
    fun `U1 get after put returns the stored tree`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val tree: List<Renderable> = emptyList()

        cache.put(key, tree)

        val retrieved = cache.get(key)
        assertNotNull(retrieved, "get() returned null after put()")
        assertEquals(tree, retrieved, "get() returned a different list than was put()")
    }

    @Test
    fun `U1 get after put returns the SAME list instance`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        // Use a distinct non-singleton list so assertSame is meaningful.
        val tree: List<Renderable> = ArrayList()

        cache.put(key, tree)

        val retrieved = cache.get(key)
        assertNotNull(retrieved, "get() returned null after put()")
        // Reference equality: the cache must hand back the exact same instance.
        assertSame(tree, retrieved, "get() should return the SAME list instance that was put()")
    }

    // -------------------------------------------------------------------------
    // U2 — miss counting
    //
    // A fresh cache: get() on an absent key bumps misses; a subsequent get()
    // on a present key (after put) does NOT bump misses.
    // -------------------------------------------------------------------------

    @Test
    fun `U2 a cache miss increments misses by one`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )

        // Miss: key is absent.
        cache.get(key)

        assertEquals(
            1,
            cache.misses,
            "misses should be 1 after one cache miss",
        )
    }

    @Test
    fun `U2 a cache hit does not increment misses`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val tree: List<Renderable> = emptyList()

        // Miss: key is absent → misses becomes 1.
        cache.get(key)
        // Populate.
        cache.put(key, tree)
        // Hit: key is present → misses must NOT increment.
        cache.get(key)

        assertEquals(
            1,
            cache.misses,
            "a cache hit must not increment misses",
        )
    }

    @Test
    fun `U2 resetMisses brings misses back to zero`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )

        // Two misses.
        cache.get(key)
        cache.get(key)
        // Reset.
        cache.resetMisses()

        assertEquals(
            0,
            cache.misses,
            "misses should be 0 after resetMisses()",
        )
    }

    // -------------------------------------------------------------------------
    // U3 — distinct keys don't collide
    //
    // Keys that differ only on ONE axis (resolverToken / isSlotToken / viewport)
    // must be separate entries. Putting under key-A must NOT satisfy get(key-B).
    // -------------------------------------------------------------------------

    @Test
    fun `U3 keys differing by resolverToken are distinct entries`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val resolverA = object : Any() {}
        val resolverB = object : Any() {}
        val keyA =
            DocProjectionKey(
                document = doc,
                resolverToken = resolverA,
                isSlotToken = Unit,
                viewport = null,
            )
        val keyB =
            DocProjectionKey(
                document = doc,
                resolverToken = resolverB,
                isSlotToken = Unit,
                viewport = null,
            )
        val treeA: List<Renderable> = listOf()

        cache.put(keyA, treeA)

        assertNull(
            cache.get(keyB),
            "get(keyB) should be null — resolverToken differs; the two keys must not share an entry",
        )
    }

    @Test
    fun `U3 keys differing by isSlotToken are distinct entries`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val slotTokenA = object : Any() {}
        val slotTokenB = object : Any() {}
        val keyA =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = slotTokenA,
                viewport = null,
            )
        val keyB =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = slotTokenB,
                viewport = null,
            )
        val treeA: List<Renderable> = listOf()

        cache.put(keyA, treeA)

        assertNull(
            cache.get(keyB),
            "get(keyB) should be null — isSlotToken differs; the two keys must not share an entry",
        )
    }

    @Test
    fun `U3 keys differing by viewport value are distinct entries`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val viewportA = Rect(0f, 0f, 100f, 100f)
        val viewportB = Rect(0f, 0f, 200f, 200f)
        val keyA =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = viewportA,
            )
        val keyB =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = viewportB,
            )
        val treeA: List<Renderable> = listOf()

        cache.put(keyA, treeA)

        assertNull(
            cache.get(keyB),
            "get(keyB) should be null — viewport value differs; the two keys must not share an entry",
        )
    }

    @Test
    fun `U3 key with null viewport is distinct from key with non-null viewport`() {
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val keyNull =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val keyNonNull =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = Rect(0f, 0f, 100f, 100f),
            )
        val tree: List<Renderable> = listOf()

        cache.put(keyNull, tree)

        assertNull(
            cache.get(keyNonNull),
            "get(keyNonNull) should be null — viewport=null vs Rect(...); distinct entries",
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
        val cache = DocumentProjectionCache()
        val doc = simpleSvgDoc()
        val key1 =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val key2 =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val tree: List<Renderable> = ArrayList()

        cache.put(key1, tree)

        val hit = cache.get(key2)
        assertNotNull(hit, "get(key2) returned null — same doc instance should be a cache hit")
        assertSame(tree, hit, "get(key2) should return the same tree instance; same SvgDocument reference must equal")
    }

    @Test
    fun `U4 distinct document instances with equal structure are different keys`() {
        val cache = DocumentProjectionCache()
        // Two independently-built docs — structurally identical, but different references.
        val doc1 = simpleSvgDoc()
        val doc2 = simpleSvgDoc()
        val key1 =
            DocProjectionKey(
                document = doc1,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val key2 =
            DocProjectionKey(
                document = doc2,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val tree: List<Renderable> = ArrayList()

        cache.put(key1, tree)

        assertNull(
            cache.get(key2),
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
        val cache = DocumentProjectionCache(maxEntries = 2)
        val doc1 = simpleSvgDoc()
        val doc2 = simpleSvgDoc()
        val doc3 = simpleSvgDoc()
        val k1 = DocProjectionKey(document = doc1, resolverToken = Unit, isSlotToken = Unit, viewport = null)
        val k2 = DocProjectionKey(document = doc2, resolverToken = Unit, isSlotToken = Unit, viewport = null)
        val k3 = DocProjectionKey(document = doc3, resolverToken = Unit, isSlotToken = Unit, viewport = null)
        val tree1: List<Renderable> = ArrayList()
        val tree2: List<Renderable> = ArrayList()
        val tree3: List<Renderable> = ArrayList()

        cache.put(k1, tree1) // LRU order: [K1]
        cache.put(k2, tree2) // LRU order: [K1, K2]
        cache.get(k1) // Touch K1 → it becomes MRU; LRU order: [K2, K1]
        cache.put(k3, tree3) // Capacity exceeded → evict LRU = K2; LRU order: [K1, K3]

        assertNull(
            cache.get(k2),
            "K2 should have been evicted as the LRU entry when K3 was inserted",
        )
        assertNotNull(
            cache.get(k1),
            "K1 should still be resident — it was touched before K3 was inserted",
        )
        assertNotNull(
            cache.get(k3),
            "K3 should be resident — it was just put()",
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
        val cache = DocumentProjectionCache(maxEntries = 0)
        val doc = simpleSvgDoc()
        val key =
            DocProjectionKey(
                document = doc,
                resolverToken = Unit,
                isSlotToken = Unit,
                viewport = null,
            )
        val tree: List<Renderable> = listOf()

        cache.put(key, tree)

        assertNull(
            cache.get(key),
            "maxEntries=0 cache must always return null — it stores nothing",
        )
    }

    @Test
    fun `U6 disabled cache - every put counts as a miss`() {
        val cache = DocumentProjectionCache(maxEntries = 0)
        val doc1 = simpleSvgDoc()
        val doc2 = simpleSvgDoc()
        val k1 = DocProjectionKey(document = doc1, resolverToken = Unit, isSlotToken = Unit, viewport = null)
        val k2 = DocProjectionKey(document = doc2, resolverToken = Unit, isSlotToken = Unit, viewport = null)

        cache.put(k1, emptyList())
        cache.put(k2, emptyList())

        assertEquals(
            2,
            cache.misses,
            "maxEntries=0 cache: each put() is a miss because nothing is ever stored; " +
                "expected misses=2, got ${cache.misses}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (house rules: no local functions)
// ---------------------------------------------------------------------------

/**
 * Minimal [com.parsleyj.vektor.core.model.SvgDocument] for cache-key tests — one
 * circle inside a 100×100 viewBox. Each call mints a new instance, so two
 * calls produce reference-distinct documents with identical structure.
 */
private fun simpleSvgDoc() =
    Build.document {
        svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
            circle(
                cx = 50f,
                cy = 50f,
                r = 25f,
                style = Style(fill = Paint.Solid(TestColors.RED)),
            )
        }
    }
