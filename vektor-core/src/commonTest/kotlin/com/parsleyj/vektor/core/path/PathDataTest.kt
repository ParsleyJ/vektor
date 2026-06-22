package com.parsleyj.vektor.core.path

import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PathDataTest {
    @Test
    fun `PathData equality is structural over commands`() {
        val a = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.Close))
        val b = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.Close))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test
    fun `PathData distinguishes different command lists`() {
        val a = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.Close))
        val b = PathData(persistentListOf(PathCommand.MoveTo(1f, 0f), PathCommand.Close))
        assertNotEquals(a, b)
    }

    @Test
    fun `PathCommand subtypes are all distinct values`() {
        val commands: List<PathCommand> =
            listOf(
                PathCommand.MoveTo(1f, 2f),
                PathCommand.LineTo(3f, 4f),
                PathCommand.CubicTo(1f, 2f, 3f, 4f, 5f, 6f),
                PathCommand.QuadTo(1f, 2f, 3f, 4f),
                PathCommand.ArcTo(rx = 1f, ry = 2f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 5f, y = 6f),
                PathCommand.Close,
            )
        // No two distinct types share equality.
        for (i in commands.indices) {
            for (j in commands.indices) {
                if (i == j) {
                    assertEquals(commands[i], commands[j])
                } else {
                    assertNotEquals(commands[i], commands[j], "${commands[i]} vs ${commands[j]}")
                }
            }
        }
    }

    @Test
    fun `PathCommand Close is a singleton object`() {
        // data object — every reference is the same instance.
        assertSame(PathCommand.Close, PathCommand.Close)
    }

    @Test
    fun `PathCommand sealed when is exhaustive`() {
        val sample: PathCommand = PathCommand.Close
        // Compilation of an exhaustive when proves the sealed surface
        // is complete — no `else` arm needed.
        val label: String =
            when (sample) {
                is PathCommand.MoveTo -> "M"
                is PathCommand.LineTo -> "L"
                is PathCommand.CubicTo -> "C"
                is PathCommand.QuadTo -> "Q"
                is PathCommand.ArcTo -> "A"
                PathCommand.Close -> "Z"
            }
        assertTrue(label == "Z")
    }
}
