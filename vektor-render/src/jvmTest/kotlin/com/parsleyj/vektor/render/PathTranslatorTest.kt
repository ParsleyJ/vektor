package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.render.internal.outbound.PathTranslator
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertSame

class PathTranslatorTest {
    @Test
    fun `translate produces a non-null Compose Path for a circle approximation`() {
        val pd =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(10f, 0f),
                    PathCommand.CubicTo(10f, 5.52f, 5.52f, 10f, 0f, 10f),
                    PathCommand.CubicTo(-5.52f, 10f, -10f, 5.52f, -10f, 0f),
                    PathCommand.CubicTo(-10f, -5.52f, -5.52f, -10f, 0f, -10f),
                    PathCommand.CubicTo(5.52f, -10f, 10f, -5.52f, 10f, 0f),
                    PathCommand.Close,
                ),
            )
        val path = PathTranslator().translate(pd)
        assertNotNull(path)
    }

    @Test
    fun `translate handles straight-edge paths (rect, polygon)`() {
        val pd =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(10f, 0f),
                    PathCommand.LineTo(10f, 10f),
                    PathCommand.LineTo(0f, 10f),
                    PathCommand.Close,
                ),
            )
        val path = PathTranslator().translate(pd)
        assertNotNull(path)
    }

    @Test
    fun `cache hits when called twice with the same PathData`() {
        val pd =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.CubicTo(1f, 1f, 2f, 2f, 3f, 3f),
                    PathCommand.Close,
                ),
            )
        val translator = PathTranslator()
        val first = translator.translate(pd)
        val second = translator.translate(pd)
        // Same PathData → same cached Compose Path instance.
        assertSame(first, second)
    }

    @Test
    fun `structurally-equal but distinct PathData values share the cached Path`() {
        val a =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(5f, 5f),
                    PathCommand.CubicTo(6f, 6f, 7f, 7f, 8f, 8f),
                    PathCommand.Close,
                ),
            )
        val b =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(5f, 5f),
                    PathCommand.CubicTo(6f, 6f, 7f, 7f, 8f, 8f),
                    PathCommand.Close,
                ),
            )
        // Different instances, but data-class equality means the
        // structurally-keyed cache returns the same compiled Path.
        val translator = PathTranslator()
        val pa = translator.translate(a)
        val pb = translator.translate(b)
        assertSame(pa, pb)
    }
}
