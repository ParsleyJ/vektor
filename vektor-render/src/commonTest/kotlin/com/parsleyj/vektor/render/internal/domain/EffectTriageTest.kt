package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [triageEffect] and [isDisabledPassThrough] over plain filter graphs. */
class EffectTriageTest {
    @Test
    fun `shader narrowing returns only shader steps`() {
        val shader = RenderEffectSpec.Shader("tint")

        assertEquals(shader, shader.shaderStepOrNull())
        assertNull(RenderEffectSpec.Blur(1f).shaderStepOrNull())
    }

    @Test
    fun `an empty graph draws its children unfiltered`() {
        assertEquals(EffectTriage.Unfiltered, triageEffect(graphOf()))
    }

    @Test
    fun `an in-error convolution anywhere suppresses the element`() {
        val graph = graphOf(convolve(disabled = true), RenderEffectSpec.Blur(2f))

        assertEquals(EffectTriage.Suppressed, triageEffect(graph))
    }

    @Test
    fun `a graph with valid primitives is filtered`() {
        val graph = graphOf(convolve(disabled = false), RenderEffectSpec.Blur(0f))

        assertEquals(EffectTriage.Filtered, triageEffect(graph))
    }

    @Test
    fun `a blur without spread and a morphology with a zero radius pass through`() {
        assertTrue(isDisabledPassThrough(RenderEffectSpec.Blur(0f)))
        assertTrue(isDisabledPassThrough(RenderEffectSpec.Morphology(MorphologyOperator.Erode, rx = 2f, ry = 0f)))
        assertFalse(isDisabledPassThrough(RenderEffectSpec.Blur(1f)))
        assertFalse(isDisabledPassThrough(RenderEffectSpec.Morphology(MorphologyOperator.Dilate, rx = 1f, ry = 1f)))
        assertFalse(isDisabledPassThrough(RenderEffectSpec.Flood(Color.Resolved(0f, 0f, 0f, 1f))))
    }

    private fun graphOf(vararg ops: RenderEffectSpec): FilterGraphSpec =
        FilterGraphSpec(
            ops.map { FilterNodeSpec(it, persistentListOf(FilterInputSpec.SourceGraphic)) }.toPersistentList(),
        )

    private fun convolve(disabled: Boolean): RenderEffectSpec.ConvolveMatrix =
        RenderEffectSpec.ConvolveMatrix(
            orderX = 1,
            orderY = 1,
            kernel = persistentListOf(1f),
            divisor = 1f,
            bias = 0f,
            targetX = 0,
            targetY = 0,
            edgeMode = ConvolveEdgeMode.Duplicate,
            preserveAlpha = false,
            disabled = disabled,
        )
}
