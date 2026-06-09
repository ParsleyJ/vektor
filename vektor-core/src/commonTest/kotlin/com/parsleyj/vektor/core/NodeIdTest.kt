package com.parsleyj.vektor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NodeIdTest {
    @Test
    fun two_independent_mints_are_not_equal() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertNotEquals(a, b)
    }

    @Test
    fun raw_long_roundtrip() {
        assertEquals(42L, NodeId(42L).raw)
    }

    @Test
    fun equality_by_raw_value() {
        assertEquals(NodeId(1L), NodeId(1L))
        assertNotEquals(NodeId(1L), NodeId(2L))
    }

    @Test
    fun many_independent_mints_are_all_distinct() {
        val ids = (1..100).map { NodeId.mint() }
        assertEquals(100, ids.toSet().size)
    }

    @Test
    fun mint_produces_strictly_increasing_raw_values() {
        val a = NodeId.mint()
        val b = NodeId.mint()
        assertTrue(b.raw > a.raw, "expected ${b.raw} > ${a.raw}")
    }
}
