package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Enforces the "headless JVM" guarantee: `VektorRasterizer.rasterize`
 * must be callable from a plain `main()`-style entry without spinning
 * up the Compose runtime.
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
        val bitmap =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = SvgDocument.placeholder(),
                    size = PixelSize(width = 64, height = 64),
                )
            }.bitmap
        assertNotNull(actual = bitmap, message = "rasterize returned null")
        assertEquals(expected = 64, actual = bitmap.size.width, message = "bitmap width mismatch")
        assertEquals(expected = 64, actual = bitmap.size.height, message = "bitmap height mismatch")
    }

    @Test
    fun `rasterize draws circle at the requested viewBox coordinates`() {
        val doc = greenCircleDoc()
        val bitmap =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 100, height = 100),
                    background = ArgbColor.WHITE,
                )
            }.bitmap
        val pixels = bitmap.toRasterPixelMap()

        // Inside the circle (centre): should be solidly green (channel-wise,
        // anti-aliasing irrelevant this far from the edge).
        val centre = pixels[50, 50]
        assertTrue(
            actual = centre.green > 0.5f && centre.red < 0.2f && centre.blue < 0.2f,
            message = "expected green at circle centre, got $centre",
        )

        // Far corner: background White.
        val corner = pixels[5, 5]
        assertTrue(
            actual = corner.red > 0.95f && corner.green > 0.95f && corner.blue > 0.95f,
            message = "expected white background at corner, got $corner",
        )
    }

    @Test
    fun `rasterize does not load compose-runtime classes`() {
        for (sentinel in RUNTIME_SENTINELS) {
            assertFalse(
                actual = isClassLoaded(name = sentinel),
                message = "$sentinel was already loaded before rasterize ran — test ordering problem?",
            )
        }

        runBlocking {
            VektorRasterizer.rasterize(document = SvgDocument.placeholder(), size = PixelSize(width = 64, height = 64))
        }

        for (sentinel in RUNTIME_SENTINELS) {
            assertFalse(
                actual = isClassLoaded(name = sentinel),
                message = "$sentinel was loaded during rasterize — compose-runtime leak",
            )
        }
    }
}

private fun greenCircleDoc(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            circle(
                cx = 50f,
                cy = 50f,
                r = 30f,
                style = Style(fill = Paint.Solid(color = TestColors.GREEN)),
            )
        }
    }

private val RUNTIME_SENTINELS =
    listOf(
        "androidx.compose.runtime.Composer",
        // Snapshot is not a sentinel: Compose Multiplatform 1.12 text layout
        // (SkiaParagraphIntrinsics.mutableStateOf) loads it for any document with
        // text, so it may already be loaded by an earlier test in the shared JVM.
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
    val roots =
        listOfNotNull(
            Thread.currentThread().contextClassLoader,
            ClassLoader.getSystemClassLoader(),
        )
    val frontier = ArrayDeque(elements = roots)
    while (frontier.isNotEmpty()) {
        val cl = frontier.removeFirst()
        if (!seen.add(cl)) {
            continue
        }
        if (findLoadedClassMethod.invoke(cl, name) != null) {
            return true
        }
        cl.parent?.let { frontier.add(element = it) }
    }
    return false
}
