package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.scene.ShaderEffect
import com.parsleyj.vektor.scene.ShaderEffectEntry
import com.parsleyj.vektor.scene.ShaderEffects
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Backdrop-root pixel tests (ADR-0037, Decision 4) on Skiko. Two conventions
// the programs rely on, both verified against Skiko 0.150: Skia runtime
// shaders work in PREMULTIPLIED alpha — eval() returns premultiplied samples
// and main()'s return is read as premultiplied — so a program scales a whole
// half4 by an alpha instead of rebuilding rgb and alpha separately. And the
// reader programs read SEMI-TRANSPARENT root content on purpose: a copied
// backdrop composites over what already lies under the reader and raises the
// alpha, so a missing, misplaced or wrongly-rooted backdrop shows up in the
// alpha channel and in hue dominance, not just in invisible overdraw.

/** Returns the backdrop sample, gated by the reader's own coverage. */
private val COPY_PROGRAM =
    """
    uniform shader content;
    uniform shader backdrop;
    half4 main(float2 p) {
        half4 b = backdrop.eval(p);
        half4 c = content.eval(p);
        return b * c.a;
    }
    """.trimIndent()

/** Paints half-alpha green over the reader's own coverage, ignoring the backdrop. */
private val PAINT_GREEN_HALF_PROGRAM =
    """
    uniform shader content;
    half4 main(float2 p) {
        half4 c = content.eval(p);
        return half4(0.0, 1.0, 0.0, 1.0) * (0.5 * c.a);
    }
    """.trimIndent()

private val copyEffects: ShaderEffects =
    shaderEffectsOf(ShaderEffectEntry(name = "copy", effect = ShaderEffect(program = COPY_PROGRAM)))

/** Mirrors the vektor-samples frosted-glass demo: a 5x5 box blur of the backdrop, frosted white. */
private val FROST_PROGRAM =
    """
    uniform shader content;
    uniform shader backdrop;
    half4 main(float2 p) {
        half4 c = content.eval(p);
        half4 sum = half4(0.0);
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                sum += backdrop.eval(p + float2(float(i), float(j)) * 2.0);
            }
        }
        half4 blurred = sum * 0.04;
        half4 frost = half4(1.0, 1.0, 1.0, 1.0) * 0.3 + blurred * 0.7;
        return frost * c.a;
    }
    """.trimIndent()

class BackdropRootRenderTest {
    @Test
    fun `masked ancestor retains earlier children in backdrop`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 32 32">
                  <defs><mask id="m"><rect width="32" height="32" fill="white"/></mask></defs>
                  <g enable-background="new"><g mask="url(#m)">
                    <rect width="32" height="32" fill="red" fill-opacity="0.5"/>
                    <rect width="32" height="32" vk:effect="copy"/>
                  </g></g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            RenderTestSupport.assertChannelClose(expected = 0.75f, actual = pixels[16, 16].alpha, eps = 0.02f)
        }

    @Test
    fun `backdrop root shader runs only on the final group`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 32 32">
                  <g enable-background="new" vk:effect="half">
                    <rect width="32" height="32" fill="red" fill-opacity="0.5"/>
                    <rect width="32" height="32" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val half = "uniform shader content; half4 main(float2 p) { return content.eval(p) * 0.5; }"
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(name = "copy", effect = ShaderEffect(program = COPY_PROGRAM)),
                    ShaderEffectEntry(name = "half", effect = ShaderEffect(program = half)),
                )
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = effects,
                    ).bitmap
                    .toRasterPixelMap()
            RenderTestSupport.assertChannelClose(expected = 0.375f, actual = pixels[16, 16].alpha, eps = 0.02f)
        }

    @Test
    fun `masked root keeps backdrop beneath reader`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <defs><mask id="m"><rect width="32" height="32" fill="white"/></mask></defs>
                  <g enable-background="new" mask="url(#m)">
                    <rect width="32" height="32" fill="red" fill-opacity="0.5"/>
                    <rect width="32" height="32" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            RenderTestSupport.assertChannelClose(expected = 0.75f, actual = pixels[16, 16].alpha, eps = 0.02f)
        }

    @Test
    fun `backdrop prefix uses the current animation time`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect width="32" height="32" vk:effect="time"/>
                    <rect width="32" height="32" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                uniform float vkTime;
                half4 main(float2 p) { return half4(vkTime, 0, 0, 1) * content.eval(p).a; }
                """.trimIndent()
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(name = "time", effect = ShaderEffect(program = program, animated = true)),
                    ShaderEffectEntry(name = "copy", effect = ShaderEffect(program = COPY_PROGRAM)),
                )
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = effects,
                        timeSeconds = 0.75f,
                    ).bitmap
                    .toRasterPixelMap()
            RenderTestSupport.assertChannelClose(expected = 0.75f, actual = pixels[16, 16].red, eps = 0.02f)
        }

    @Test
    fun `backdrop excludes intermediate group opacity`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <g opacity="0.5">
                      <rect width="32" height="32" fill="red" fill-opacity="0.5"/>
                      <rect width="32" height="32" vk:effect="copy"/>
                    </g>
                  </g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            RenderTestSupport.assertChannelClose(expected = 0.375f, actual = pixels[16, 16].alpha, eps = 0.02f)
        }

    @Test
    fun `backdrop excludes root opacity`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new" opacity="0.5">
                    <rect width="32" height="32" fill="red" fill-opacity="0.5"/>
                    <rect width="32" height="32" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            RenderTestSupport.assertChannelClose(expected = 0.375f, actual = pixels[16, 16].alpha, eps = 0.02f)
        }

    @Test
    fun `a reader copying the backdrop reproduces what lies under it`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="16" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <rect x="16" y="0" width="16" height="32" fill="#00ff00" fill-opacity="0.5"/>
                    <rect x="8" y="8" width="16" height="16" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            // Inside the reader, left of the colour boundary: the copied half-red
            // backdrop composites over the half-red already under the reader.
            val left = pixels[12, 16]
            assertTrue(actual = left.red > 0.85f && left.green < 0.15f, message = "left of the boundary: $left")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = left.alpha,
                message = "left of the boundary: $left",
            )
            val right = pixels[20, 16]
            assertTrue(actual = right.green > 0.85f && right.red < 0.15f, message = "right of the boundary: $right")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = right.alpha,
                message = "right of the boundary: $right",
            )
            // Outside the reader the base drawing is untouched (alpha 0.5, not 0.75).
            val outside = pixels[4, 16]
            assertTrue(actual = outside.red > 0.85f && outside.green < 0.15f, message = "outside the reader: $outside")
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = outside.alpha,
                message = "outside the reader: $outside",
            )
        }

    @Test
    fun `backdrop coordinates line up under a translated and scaled group`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 72 72">
                  <g transform="translate(3 5) scale(2)">
                    <g enable-background="new">
                      <rect x="0" y="0" width="16" height="32" fill="#ff0000" fill-opacity="0.5"/>
                      <rect x="16" y="0" width="16" height="32" fill="#00ff00" fill-opacity="0.5"/>
                      <rect x="8" y="8" width="16" height="16" fill="#0000ff" vk:effect="copy"/>
                    </g>
                  </g>
                </svg>
                """.trimIndent()
            // Device = (3, 5) + 2 * root-local; the colour boundary sits at device x = 35.
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 72, height = 72),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            val left = pixels[27, 37]
            assertTrue(actual = left.red > 0.85f && left.green < 0.15f, message = "left of the boundary: $left")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = left.alpha,
                message = "left of the boundary: $left",
            )
            val right = pixels[43, 37]
            assertTrue(actual = right.green > 0.85f && right.red < 0.15f, message = "right of the boundary: $right")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = right.alpha,
                message = "right of the boundary: $right",
            )
            val outside = pixels[11, 37]
            assertTrue(actual = outside.red > 0.85f && outside.green < 0.15f, message = "outside the reader: $outside")
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = outside.alpha,
                message = "outside the reader: $outside",
            )
        }

    @Test
    fun `backdrop coordinates line up under the view pixel ratio`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="16" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <rect x="16" y="0" width="16" height="32" fill="#00ff00" fill-opacity="0.5"/>
                    <rect x="8" y="8" width="16" height="16" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            // The same document rasterized at 2x: the view fit scales every
            // coordinate, and the backdrop must still sample the same place.
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 64, height = 64),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            val left = pixels[24, 32]
            assertTrue(actual = left.red > 0.85f && left.green < 0.15f, message = "left of the boundary: $left")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = left.alpha,
                message = "left of the boundary: $left",
            )
            val right = pixels[40, 32]
            assertTrue(actual = right.green > 0.85f && right.red < 0.15f, message = "right of the boundary: $right")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = right.alpha,
                message = "right of the boundary: $right",
            )
            val outside = pixels[8, 32]
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = outside.alpha,
                message = "outside the reader: $outside",
            )
        }

    @Test
    fun `backdrop coordinates line up under a rotated group`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g transform="rotate(45 16 16)">
                    <g enable-background="new">
                      <rect x="0" y="0" width="16" height="32" fill="#ff0000" fill-opacity="0.5"/>
                      <rect x="16" y="0" width="16" height="32" fill="#00ff00" fill-opacity="0.5"/>
                      <rect x="8" y="8" width="16" height="16" fill="#0000ff" vk:effect="copy"/>
                    </g>
                  </g>
                </svg>
                """.trimIndent()
            // Root-local (12, 16) lands at device (13.2, 13.2), red side of the
            // rotated boundary; (20, 16) lands at (18.8, 18.8), green side.
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            val left = pixels[13, 13]
            assertTrue(
                actual = left.red > 0.85f && left.green < 0.15f,
                message = "red side of the rotated boundary: $left",
            )
            RenderTestSupport.assertChannelClose(expected = 0.75f, actual = left.alpha, message = "red side: $left")
            val right = pixels[19, 19]
            assertTrue(
                actual = right.green > 0.85f && right.red < 0.15f,
                message = "green side of the rotated boundary: $right",
            )
            RenderTestSupport.assertChannelClose(expected = 0.75f, actual = right.alpha, message = "green side: $right")
            val outside = pixels[6, 6]
            assertTrue(actual = outside.red > 0.85f && outside.green < 0.15f, message = "outside the reader: $outside")
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = outside.alpha,
                message = "outside the reader: $outside",
            )
        }

    @Test
    fun `an inner reader sees only its nearest root`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="32" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <g enable-background="new">
                      <rect x="12" y="12" width="4" height="8" fill="#00ff00" fill-opacity="0.5"/>
                      <rect x="12" y="12" width="8" height="8" fill="#0000ff" vk:effect="copy"/>
                    </g>
                    <rect x="24" y="24" width="8" height="8" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            // Right of the inner root's green rect: the inner backdrop is
            // transparent there, so the copy adds nothing (alpha stays 0.5).
            // Seeing the OUTER root instead would copy the half-red base and
            // raise the alpha to 0.75.
            val innerEmpty = pixels[18, 16]
            assertTrue(
                actual = innerEmpty.red > 0.85f && innerEmpty.green < 0.15f,
                message = "inner reader, empty inner backdrop: $innerEmpty",
            )
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = innerEmpty.alpha,
                message = "inner reader, empty inner backdrop: $innerEmpty",
            )
            // On the inner green rect the inner backdrop is half-green alone;
            // the outer root's backdrop would be green over red (greener red).
            val innerGreen = pixels[14, 16]
            RenderTestSupport.assertChannelClose(
                expected = 0.86f,
                actual = innerGreen.green,
                message = "inner reader on green: $innerGreen",
            )
            assertTrue(actual = innerGreen.red < 0.35f, message = "inner reader on green: $innerGreen")
            // The outer reader's nearest root is the outer one: its backdrop is
            // the half-red base, so the copy raises the alpha to 0.75. Seeing
            // only the inner root would leave it transparent (alpha 0.5).
            val outer = pixels[28, 28]
            assertTrue(actual = outer.red > 0.85f && outer.green < 0.15f, message = "outer reader: $outer")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = outer.alpha,
                message = "outer reader: $outer",
            )
        }

    @Test
    fun `a later reader sees an earlier reader's output`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="32" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <rect x="0" y="0" width="32" height="16" fill="#0000ff" vk:effect="paintGreenHalf"/>
                    <rect x="16" y="0" width="16" height="16" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "paintGreenHalf",
                        effect = ShaderEffect(program = PAINT_GREEN_HALF_PROGRAM),
                    ),
                    ShaderEffectEntry(name = "copy", effect = ShaderEffect(program = COPY_PROGRAM)),
                )
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = effects,
                    ).bitmap
                    .toRasterPixelMap()
            // The earlier reader's half-green output over the half-red base.
            val earlier = pixels[8, 8]
            assertTrue(actual = earlier.green > 0.6f && earlier.red < 0.4f, message = "earlier reader output: $earlier")
            // The later reader copies a backdrop that already contains the earlier
            // reader's output, so green stays dominant. Without it the copied
            // backdrop would be the half-red base alone and red would dominate.
            val later = pixels[24, 8]
            assertTrue(actual = later.green > 0.6f && later.red < 0.4f, message = "later reader backdrop: $later")
            val below = pixels[24, 24]
            assertTrue(actual = below.red > 0.85f && below.green < 0.15f, message = "below both readers: $below")
        }

    @Test
    fun `new x y w h clips the backdrop to the region`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new 8 0 16 32">
                    <rect x="0" y="0" width="32" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <rect x="16" y="0" width="16" height="32" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            // Inside the region (x 8..24) and the reader: the backdrop is the
            // half-red base, so the copy raises the alpha to 0.75.
            val inside = pixels[20, 16]
            assertTrue(actual = inside.red > 0.85f && inside.green < 0.15f, message = "inside the region: $inside")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = inside.alpha,
                message = "inside the region: $inside",
            )
            // Outside the region the backdrop is clipped away: the copy adds
            // nothing and the half-red base shows at alpha 0.5. Without the clip
            // the alpha would be 0.75 here too.
            val outside = pixels[28, 16]
            assertTrue(actual = outside.red > 0.85f && outside.green < 0.15f, message = "outside the region: $outside")
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = outside.alpha,
                message = "outside the region: $outside",
            )
        }

    @Test
    fun `the region clip lands the same on a nested svg with and without a filter`() =
        runBlocking {
            val children =
                """
                <rect x="0" y="0" width="16" height="16" fill="#ff0000" fill-opacity="0.5"/>
                <rect x="4" y="0" width="8" height="16" fill="#0000ff" vk:effect="copy"/>
                """.trimIndent()
            // The nested svg fits a 16x16 viewBox into a 32x32 viewport (scale 2).
            // The region is authored in the viewport space: device x 0..12. The
            // reader covers device x 8..24, so the backdrop is clipped to x 8..12.
            val plain =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <svg x="0" y="0" width="32" height="32" viewBox="0 0 16 16" enable-background="new 0 0 12 32">
                $children
                  </svg>
                </svg>
                """.trimIndent()
            val filtered =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <filter id="identity" color-interpolation-filters="sRGB">
                    <feColorMatrix type="matrix" values="1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0"/>
                  </filter>
                  <svg x="0" y="0" width="32" height="32" viewBox="0 0 16 16" enable-background="new 0 0 12 32"
                       filter="url(#identity)">
                $children
                  </svg>
                </svg>
                """.trimIndent()
            val plainPixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = plain,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            val filteredPixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = filtered,
                        size = PixelSize(width = 32, height = 32),
                        effects = copyEffects,
                    ).bitmap
                    .toRasterPixelMap()
            // With the root on the outer container (no filter) and on the inner
            // one (filter), the region must land in the same device place.
            assertPixelsClose(expected = plainPixels, actual = filteredPixels)
            val inside = plainPixels[10, 16]
            assertTrue(actual = inside.red > 0.85f && inside.green < 0.15f, message = "inside the region: $inside")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = inside.alpha,
                message = "inside the region: $inside",
            )
            val outside = plainPixels[20, 16]
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = outside.alpha,
                message = "outside the region: $outside",
            )
            val filteredInside = filteredPixels[10, 16]
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = filteredInside.alpha,
                message = "filtered, inside the region: $filteredInside",
            )
        }

    @Test
    fun `a frosted glass panel blurs its backdrop`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="16" height="32" fill="#ff0000"/>
                    <rect x="16" y="0" width="16" height="32" fill="#00ff00"/>
                    <rect x="8" y="8" width="16" height="16" fill="#ffffff" vk:effect="frost"/>
                  </g>
                </svg>
                """.trimIndent()
            val effects =
                shaderEffectsOf(ShaderEffectEntry(name = "frost", effect = ShaderEffect(program = FROST_PROGRAM)))
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = effects,
                    ).bitmap
                    .toRasterPixelMap()
            // Four units from the colour boundary the 5x5 blur (reach 4) still
            // touches the other side with its outermost tap column, so the frost
            // is red-dominant here and green-dominant mirrored on the right.
            val left = pixels[12, 16]
            assertTrue(
                actual = left.red > 0.75f && left.green < 0.6f && left.alpha > 0.9f,
                message = "frost left of the boundary: $left",
            )
            val right = pixels[20, 16]
            assertTrue(
                actual = right.green > 0.9f && right.red < 0.4f && right.alpha > 0.9f,
                message = "frost right of the boundary: $right",
            )
            // A missing backdrop would leave a flat translucent white-gray panel.
            val outside = pixels[4, 16]
            assertTrue(
                actual = outside.red > 0.85f && outside.green < 0.15f && outside.alpha > 0.9f,
                message = "outside the panel: $outside",
            )
        }

    @Test
    fun `a reader far past the surface still reproduces the backdrop at visible pixels`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="16" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <rect x="16" y="0" width="16" height="32" fill="#00ff00" fill-opacity="0.5"/>
                    <rect x="-1000" y="-1000" width="4000" height="4000" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = copyEffects,
                )
            val pixels = result.bitmap.toRasterPixelMap()
            // The reader covers the canvas many times over; the snapshot raster is
            // clamped to the 32x32 surface instead of the reader's device bounds,
            // and every visible pixel still samples exactly. Without the clamp the
            // device crop would be 16 Mpx — over the pixel budget — and the
            // backdrop would read transparent here.
            val left = pixels[12, 16]
            assertTrue(actual = left.red > 0.85f && left.green < 0.15f, message = "left of the boundary: $left")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = left.alpha,
                message = "left of the boundary: $left",
            )
            val right = pixels[20, 16]
            assertTrue(actual = right.green > 0.85f && right.red < 0.15f, message = "right of the boundary: $right")
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = right.alpha,
                message = "right of the boundary: $right",
            )
            val corner = pixels[4, 4]
            assertTrue(
                actual = corner.red > 0.85f && corner.green < 0.15f,
                message = "corner inside the huge reader: $corner",
            )
            RenderTestSupport.assertChannelClose(
                expected = 0.75f,
                actual = corner.alpha,
                message = "corner inside the huge reader: $corner",
            )
            assertTrue(actual = result.issues.isEmpty(), message = "expected no issue, got ${result.issues}")
        }

    @Test
    fun `a snapshot over the pixel budget reads transparent and warns once`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="0" y="0" width="16" height="32" fill="#ff0000" fill-opacity="0.5"/>
                    <rect x="16" y="0" width="16" height="32" fill="#00ff00" fill-opacity="0.5"/>
                    <rect x="0" y="0" width="32" height="32" fill="#0000ff" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            // A 3000x3000 canvas: the surface alone is 9 Mpx, over the 8 Mpx
            // effect-layer budget, so the snapshot is refused before any raster.
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 3000, height = 3000),
                    effects = copyEffects,
                )
            assertEquals(
                expected = 1,
                actual = result.issues.size,
                message = "expected exactly one issue, got ${result.issues}",
            )
            assertTrue(
                actual =
                    result.issues
                        .single()
                        .message
                        .contains(other = "too large"),
                message = "unexpected issue message: ${result.issues.single().message}",
            )
            // The refused snapshot reads transparent: the copy adds nothing and
            // the half-red base shows through at alpha 0.5 (document (8, 16) is
            // device (750, 1500) under the 93.75x view fit).
            val pixel = result.bitmap.toRasterPixelMap()[750, 1500]
            assertTrue(actual = pixel.red > 0.85f && pixel.green < 0.15f, message = "refused snapshot: $pixel")
            RenderTestSupport.assertChannelClose(
                expected = 0.5f,
                actual = pixel.alpha,
                message = "refused snapshot: $pixel",
            )
        }

    @Test
    fun `a backdrop program with no root above it gets a transparent backdrop and one warning`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <rect x="0" y="0" width="32" height="32" fill="#ff0000" vk:effect="copy"/>
                </svg>
                """.trimIndent()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = copyEffects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            // The unbound backdrop evaluates as transparent, so the copy draws nothing.
            assertTrue(actual = pixel.alpha < 0.1f, message = "expected a transparent backdrop copy, got $pixel")
            assertEquals(
                expected = 1,
                actual = result.issues.size,
                message = "expected exactly one issue, got ${result.issues}",
            )
            assertTrue(
                actual =
                    result.issues
                        .single()
                        .message
                        .contains(other = "no backdrop root"),
                message = "unexpected issue message: ${result.issues.single().message}",
            )
        }

    @Test
    fun `enable-background new without a reader renders pixel-identical`() =
        runBlocking {
            val withRoot =
                """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32">
                  <g enable-background="new">
                    <rect x="4" y="4" width="24" height="24" fill="#ff0000"/>
                    <circle cx="16" cy="16" r="8" fill="#00ff00"/>
                  </g>
                </svg>
                """.trimIndent()
            val withoutRoot =
                """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32">
                  <g>
                    <rect x="4" y="4" width="24" height="24" fill="#ff0000"/>
                    <circle cx="16" cy="16" r="8" fill="#00ff00"/>
                  </g>
                </svg>
                """.trimIndent()
            val one =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = withRoot,
                        size = PixelSize(width = 32, height = 32),
                    ).bitmap
                    .toRasterPixelMap()
            val two =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = withoutRoot,
                        size = PixelSize(width = 32, height = 32),
                    ).bitmap
                    .toRasterPixelMap()
            // No reader means no root forms and nothing records: identical pixels.
            assertPixelsClose(expected = one, actual = two, eps = 0f)
        }

    /** Every channel of every pixel of [expected] and [actual] within [eps]. */
    private fun assertPixelsClose(
        expected: PixelMap,
        actual: PixelMap,
        eps: Float = RenderTestSupport.DEFAULT_EPS,
    ) {
        assertEquals(expected = expected.width, actual = actual.width, message = "width differs")
        assertEquals(expected = expected.height, actual = actual.height, message = "height differs")
        var worst = 0f
        var worstAt = ""
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                val a = expected[x, y]
                val b = actual[x, y]
                val d =
                    maxOf(
                        a = abs(x = a.red - b.red),
                        abs(x = a.green - b.green),
                        abs(x = a.blue - b.blue),
                        abs(x = a.alpha - b.alpha),
                    )
                if (d > worst) {
                    worst = d
                    worstAt = "($x, $y)"
                }
            }
        }
        assertTrue(actual = worst <= eps, message = "pixels differ by $worst at $worstAt (eps $eps)")
    }
}
