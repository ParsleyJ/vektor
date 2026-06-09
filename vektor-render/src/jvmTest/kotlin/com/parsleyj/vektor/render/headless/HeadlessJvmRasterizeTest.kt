package com.parsleyj.vektor.render.headless

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.render.Vektor
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Enforces the "headless JVM" guarantee: `Vektor.rasterize` must be
 * callable from a plain `main()`-style entry without spinning up the
 * Compose runtime.
 *
 * The check is dual: the call must (a) return a correctly-sized
 * [androidx.compose.ui.graphics.ImageBitmap] non-null and (b) leave the
 * `androidx.compose.runtime.*` sentinel classes unloaded throughout. When
 * the real renderer lands, the sentinel set should be re-audited against
 * whatever classes the new implementation touches.
 */
class HeadlessJvmRasterizeTest {

    @Test
    fun `rasterize returns a bitmap of the requested size`() {
        val bitmap = runBlocking {
            Vektor.rasterize(SvgDocument.placeholder(), IntSize(64, 64))
        }
        assertNotNull(bitmap, "rasterize returned null")
        assertEquals(64, bitmap.width, "bitmap width mismatch")
        assertEquals(64, bitmap.height, "bitmap height mismatch")
    }

    @Test
    fun `rasterize does not load compose-runtime classes`() {
        for (sentinel in RUNTIME_SENTINELS) {
            assertFalse(
                isClassLoaded(sentinel),
                "$sentinel was already loaded before rasterize ran — test ordering problem?",
            )
        }

        runBlocking {
            Vektor.rasterize(SvgDocument.placeholder(), IntSize(64, 64))
        }

        for (sentinel in RUNTIME_SENTINELS) {
            assertFalse(
                isClassLoaded(sentinel),
                "$sentinel was loaded during rasterize — compose-runtime leak",
            )
        }
    }
}

private val RUNTIME_SENTINELS = listOf(
    "androidx.compose.runtime.Composer",
    "androidx.compose.runtime.snapshots.Snapshot",
    "androidx.compose.runtime.Recomposer",
)

private val findLoadedClassMethod by lazy {
    ClassLoader::class.java.getDeclaredMethod("findLoadedClass", String::class.java).apply {
        isAccessible = true
    }
}

/**
 * True iff [name] has been resolved into a `Class<*>` instance by any
 * classloader in the chain reachable from the current thread.
 *
 * Walks both context and system classloader chains because test runners
 * frequently place application classes on a child loader while system
 * libraries (which can include compose-runtime) sit higher up.
 */
private fun isClassLoaded(name: String): Boolean {
    val seen = HashSet<ClassLoader>()
    val roots = listOfNotNull(
        Thread.currentThread().contextClassLoader,
        ClassLoader.getSystemClassLoader(),
    )
    val frontier = ArrayDeque(roots)
    while (frontier.isNotEmpty()) {
        val cl = frontier.removeFirst()
        if (!seen.add(cl)) continue
        if (findLoadedClassMethod.invoke(cl, name) != null) return true
        cl.parent?.let { frontier.add(it) }
    }
    return false
}
