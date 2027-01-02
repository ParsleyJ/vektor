package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.test.Test

class LengthTest {
    private val ctx96 = LengthContext(viewportRefLength = 200f, fontSize = 16f, dpi = 96f)

    @Test
    fun `USER unit passes through`() {
        assertCloseTo(expected = 50f, actual = Length(value = 50f, unit = LengthUnit.USER).resolve(ctx = ctx96))
    }

    @Test
    fun `PX unit passes through`() {
        assertCloseTo(expected = 50f, actual = Length(value = 50f, unit = LengthUnit.PX).resolve(ctx = ctx96))
    }

    @Test
    fun `PT at 96dpi - uses 96 over 72`() {
        assertCloseTo(expected = 96f / 72f, actual = Length(value = 1f, unit = LengthUnit.PT).resolve(ctx = ctx96))
        assertCloseTo(
            expected = 96f * 12f / 72f,
            actual = Length(value = 12f, unit = LengthUnit.PT).resolve(ctx = ctx96),
        )
    }

    @Test
    fun `PC at 96dpi`() {
        // 1pc = 12pt = 12 * 96/72 = 16 px
        assertCloseTo(expected = 16f, actual = Length(value = 1f, unit = LengthUnit.PC).resolve(ctx = ctx96))
    }

    @Test
    fun `MM at 96dpi`() {
        assertCloseTo(expected = 96f / 25.4f, actual = Length(value = 1f, unit = LengthUnit.MM).resolve(ctx = ctx96))
    }

    @Test
    fun `CM at 96dpi`() {
        assertCloseTo(expected = 96f / 2.54f, actual = Length(value = 1f, unit = LengthUnit.CM).resolve(ctx = ctx96))
    }

    @Test
    fun `IN at 96dpi`() {
        assertCloseTo(expected = 96f, actual = Length(value = 1f, unit = LengthUnit.IN).resolve(ctx = ctx96))
    }

    @Test
    fun `EM uses fontSize`() {
        assertCloseTo(expected = 16f, actual = Length(value = 1f, unit = LengthUnit.EM).resolve(ctx = ctx96))
        assertCloseTo(expected = 24f, actual = Length(value = 1.5f, unit = LengthUnit.EM).resolve(ctx = ctx96))
    }

    @Test
    fun `EX is half of fontSize`() {
        assertCloseTo(expected = 8f, actual = Length(value = 1f, unit = LengthUnit.EX).resolve(ctx = ctx96))
    }

    @Test
    fun `PERCENT uses viewportRefLength`() {
        assertCloseTo(expected = 100f, actual = Length(value = 50f, unit = LengthUnit.PERCENT).resolve(ctx = ctx96))
        assertCloseTo(expected = 0f, actual = Length(value = 0f, unit = LengthUnit.PERCENT).resolve(ctx = ctx96))
    }

    @Test
    fun `PERCENT resolution depends on viewportRefLength`() {
        val ctx400 = ctx96.copy(viewportRefLength = 400f)
        assertCloseTo(expected = 200f, actual = Length(value = 50f, unit = LengthUnit.PERCENT).resolve(ctx = ctx400))
    }

    @Test
    fun `EM resolution depends on fontSize`() {
        val ctx20 = ctx96.copy(fontSize = 20f)
        assertCloseTo(expected = 20f, actual = Length(value = 1f, unit = LengthUnit.EM).resolve(ctx = ctx20))
    }

    @Test
    fun `EX resolution depends on fontSize`() {
        val ctx20 = ctx96.copy(fontSize = 20f)
        assertCloseTo(expected = 10f, actual = Length(value = 1f, unit = LengthUnit.EX).resolve(ctx = ctx20))
    }

    @Test
    fun `physical units depend on dpi`() {
        val ctx72 = ctx96.copy(dpi = 72f)
        // 1pt = 72/72 = 1 px at 72dpi
        assertCloseTo(expected = 1f, actual = Length(value = 1f, unit = LengthUnit.PT).resolve(ctx = ctx72))
        assertCloseTo(expected = 72f, actual = Length(value = 1f, unit = LengthUnit.IN).resolve(ctx = ctx72))
    }
}
