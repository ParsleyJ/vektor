package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.flattenedChords
import com.parsleyj.vektor.core.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PointInPathTest {
    private val outerSquare =
        listOf(
            PathCommand.MoveTo(0f, 0f),
            PathCommand.LineTo(30f, 0f),
            PathCommand.LineTo(30f, 30f),
            PathCommand.LineTo(0f, 30f),
            PathCommand.Close,
        )
    private val innerSquare =
        listOf(
            PathCommand.MoveTo(10f, 10f),
            PathCommand.LineTo(20f, 10f),
            PathCommand.LineTo(20f, 20f),
            PathCommand.LineTo(10f, 20f),
            PathCommand.Close,
        )

    @Test
    fun `flattenedChords with closeSubpaths adds the implicit closing chord of an open subpath`() {
        val open = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f), PathCommand.LineTo(10f, 10f)))
        assertEquals(8, open.flattenedChords(closeSubpaths = false).size)
        assertEquals(12, open.flattenedChords(closeSubpaths = true).size)
    }

    @Test
    fun `an open subpath fills as its implicit closed outline`() {
        val open =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(10f, 0f),
                    PathCommand.LineTo(10f, 10f),
                    PathCommand.LineTo(0f, 10f),
                ),
            )
        assertTrue(pointInChords(open.flattenedChords(closeSubpaths = true), Point(5f, 5f), FillRule.NonZero))
    }

    @Test
    fun `nonzero counts both donut rings while evenodd cancels the inner one`() {
        val donut = PathData((outerSquare + innerSquare).toPersistentList())
        val chords = donut.flattenedChords(closeSubpaths = true)
        assertTrue(pointInChords(chords, Point(15f, 15f), FillRule.NonZero))
        assertFalse(pointInChords(chords, Point(15f, 15f), FillRule.EvenOdd))
        assertTrue(pointInChords(chords, Point(5f, 5f), FillRule.EvenOdd))
    }

    @Test
    fun `anyChordWithin measures to the segment interior and not only to its endpoints`() {
        val line = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)))
        val chords = line.flattenedChords(closeSubpaths = false)
        assertTrue(anyChordWithin(chords, Point(5f, 3f), 3f))
        assertFalse(anyChordWithin(chords, Point(5f, 3.5f), 3f))
    }

    @Test
    fun `anyChordWithin reaches the endpoint of a segment`() {
        val line = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)))
        val chords = line.flattenedChords(closeSubpaths = false)
        assertTrue(anyChordWithin(chords, Point(-3f, 4f), 5f))
        assertFalse(anyChordWithin(chords, Point(-3f, 4f), 4.9f))
    }
}
