package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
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
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 10f, y = 0f),
                        PathCommand.CubicTo(x1 = 10f, y1 = 5.52f, x2 = 5.52f, y2 = 10f, x = 0f, y = 10f),
                        PathCommand.CubicTo(x1 = -5.52f, y1 = 10f, x2 = -10f, y2 = 5.52f, x = -10f, y = 0f),
                        PathCommand.CubicTo(x1 = -10f, y1 = -5.52f, x2 = -5.52f, y2 = -10f, x = 0f, y = -10f),
                        PathCommand.CubicTo(x1 = 5.52f, y1 = -10f, x2 = 10f, y2 = -5.52f, x = 10f, y = 0f),
                        PathCommand.Close,
                    ),
            )
        val path = PathTranslator().translate(data = pd)
        assertNotNull(actual = path)
    }

    @Test
    fun `translate handles straight-edge paths (rect, polygon)`() {
        val pd =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 10f),
                        PathCommand.LineTo(x = 0f, y = 10f),
                        PathCommand.Close,
                    ),
            )
        val path = PathTranslator().translate(data = pd)
        assertNotNull(actual = path)
    }

    @Test
    fun `cache hits when called twice with the same PathData`() {
        val pd =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.CubicTo(x1 = 1f, y1 = 1f, x2 = 2f, y2 = 2f, x = 3f, y = 3f),
                        PathCommand.Close,
                    ),
            )
        val translator = PathTranslator()
        val first = translator.translate(data = pd)
        val second = translator.translate(data = pd)
        // Same PathData → same cached Compose Path instance.
        assertSame(expected = first, actual = second)
    }

    @Test
    fun `structurally-equal but distinct PathData values share the cached Path`() {
        val a =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 5f, y = 5f),
                        PathCommand.CubicTo(x1 = 6f, y1 = 6f, x2 = 7f, y2 = 7f, x = 8f, y = 8f),
                        PathCommand.Close,
                    ),
            )
        val b =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 5f, y = 5f),
                        PathCommand.CubicTo(x1 = 6f, y1 = 6f, x2 = 7f, y2 = 7f, x = 8f, y = 8f),
                        PathCommand.Close,
                    ),
            )
        // Different instances, but data-class equality means the
        // structurally-keyed cache returns the same compiled Path.
        val translator = PathTranslator()
        val pa = translator.translate(data = a)
        val pb = translator.translate(data = b)
        assertSame(expected = pa, actual = pb)
    }
}
