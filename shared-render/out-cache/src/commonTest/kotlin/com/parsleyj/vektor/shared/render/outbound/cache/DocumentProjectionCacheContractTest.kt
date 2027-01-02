package com.parsleyj.vektor.shared.render.outbound.cache

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionToken
import com.parsleyj.vektor.shared.render.domain.DocProjectionKey
import com.parsleyj.vektor.shared.render.domain.DocumentProjectionCache
import com.parsleyj.vektor.shared.render.domain.KeptProjection
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Behaviour every full [DocumentProjectionCache] implementation shares. */
abstract class DocumentProjectionCacheContractTest {
    protected abstract fun createCache(): DocumentProjectionCache

    protected fun document(): SvgDocument =
        Build.document(
            root = Build.svg(viewBox = null, children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f))),
        )

    protected fun key(document: SvgDocument): DocProjectionKey =
        DocProjectionKey(
            document = document,
            resolverToken = ProjectionToken(value = Unit),
            viewport = null,
        )

    @Test
    fun `a miss counts and a stored projection comes back with the same tree`() {
        val cache = createCache()
        val document = document()
        val key = key(document = document)
        val tree: List<com.parsleyj.vektor.scene.projection.Renderable> = ArrayList()

        assertNull(actual = cache.get(key = key))
        assertEquals(expected = 1, actual = cache.misses)

        cache.put(key = key, projection = KeptProjection(tree = tree))
        val hit = assertNotNull(actual = cache.get(key = key))

        assertSame(expected = tree, actual = hit.tree)
        assertEquals(expected = 1, actual = cache.misses)
    }

    @Test
    fun `resetMisses clears the counter`() {
        val cache = createCache()
        cache.get(key = key(document = document()))
        cache.resetMisses()
        assertEquals(expected = 0, actual = cache.misses)
    }

    @Test
    fun `a font-dependent projection hits only with the same font resolver token`() {
        val cache = createCache()
        val key = key(document = document())
        val first = ProjectionToken(value = Any())
        val second = ProjectionToken(value = Any())
        val tree = ArrayList<com.parsleyj.vektor.scene.projection.Renderable>()
        cache.put(
            key = key,
            projection = KeptProjection(tree = tree, dependsOnFonts = true, fontResolver = first),
        )

        assertNull(actual = cache.get(key = key, fontResolver = second))
        val hit = assertNotNull(actual = cache.get(key = key, fontResolver = first))
        assertSame(expected = tree, actual = hit.tree)
    }
}

class InMemoryDocumentProjectionCacheContractTest : DocumentProjectionCacheContractTest() {
    override fun createCache(): DocumentProjectionCache = InMemoryDocumentProjectionCache()
}
