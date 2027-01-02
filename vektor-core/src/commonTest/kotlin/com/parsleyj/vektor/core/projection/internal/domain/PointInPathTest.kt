package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.flattenedChords
import com.parsleyj.vektor.document.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PointInPathTest {
    private val outerSquare =
        listOf(
            PathCommand.MoveTo(x = 0f, y = 0f),
            PathCommand.LineTo(x = 30f, y = 0f),
            PathCommand.LineTo(x = 30f, y = 30f),
            PathCommand.LineTo(x = 0f, y = 30f),
            PathCommand.Close,
        )
    private val innerSquare =
        listOf(
            PathCommand.MoveTo(x = 10f, y = 10f),
            PathCommand.LineTo(x = 20f, y = 10f),
            PathCommand.LineTo(x = 20f, y = 20f),
            PathCommand.LineTo(x = 10f, y = 20f),
            PathCommand.Close,
        )

    @Test
    fun `flattenedChords with closeSubpaths adds the implicit closing chord of an open subpath`() {
        val open =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 10f),
                    ),
            )
        assertEquals(expected = 8, actual = open.flattenedChords(closeSubpaths = false).size)
        assertEquals(expected = 12, actual = open.flattenedChords(closeSubpaths = true).size)
    }

    @Test
    fun `an open subpath fills as its implicit closed outline`() {
        val open =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 10f),
                        PathCommand.LineTo(x = 0f, y = 10f),
                    ),
            )
        assertTrue(
            actual =
                pointInChords(
                    chords = open.flattenedChords(closeSubpaths = true),
                    point = Point(x = 5f, y = 5f),
                    fillRule = FillRule.NonZero,
                ),
        )
    }

    @Test
    fun `nonzero counts both donut rings while evenodd cancels the inner one`() {
        val donut = PathData(commands = (outerSquare + innerSquare).toPersistentList())
        val chords = donut.flattenedChords(closeSubpaths = true)
        assertTrue(
            actual = pointInChords(chords = chords, point = Point(x = 15f, y = 15f), fillRule = FillRule.NonZero),
        )
        assertFalse(
            actual = pointInChords(chords = chords, point = Point(x = 15f, y = 15f), fillRule = FillRule.EvenOdd),
        )
        assertTrue(actual = pointInChords(chords = chords, point = Point(x = 5f, y = 5f), fillRule = FillRule.EvenOdd))
    }

    @Test
    fun `anyChordWithin measures to the segment interior and not only to its endpoints`() {
        val line =
            PathData(
                commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            )
        val chords = line.flattenedChords(closeSubpaths = false)
        assertTrue(actual = anyChordWithin(chords = chords, point = Point(x = 5f, y = 3f), radius = 3f))
        assertFalse(actual = anyChordWithin(chords = chords, point = Point(x = 5f, y = 3.5f), radius = 3f))
    }

    @Test
    fun `anyChordWithin reaches the endpoint of a segment`() {
        val line =
            PathData(
                commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            )
        val chords = line.flattenedChords(closeSubpaths = false)
        assertTrue(actual = anyChordWithin(chords = chords, point = Point(x = -3f, y = 4f), radius = 5f))
        assertFalse(actual = anyChordWithin(chords = chords, point = Point(x = -3f, y = 4f), radius = 4.9f))
    }
}
