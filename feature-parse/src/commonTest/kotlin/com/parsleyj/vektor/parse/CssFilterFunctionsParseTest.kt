package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for CSS `filter` shorthand functions.
 *
 * Each test parses `<rect style="filter: <function>">` and asserts
 * `rect.style.filter` is `FilterValue.Inline` whose `primitives` match the
 * Filter Effects L1 §reference desugar contract. Helper functions are
 * file-level privates (no local funs per project rules).
 */
class CssFilterFunctionsParseTest {
    // ---- blur ---------------------------------------------------------------

    @Test
    fun `blur function desugars to GaussianBlur with stdDeviation`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: blur(4px)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            assertEquals(expected = 1, actual = inline.primitives.size)
            val blur = assertIs<FilterPrimitive.GaussianBlur>(value = inline.primitives.single())
            assertFloatEquals(
                expected = 4f,
                actual = blur.stdDeviation,
                message = "blur(4px) must produce stdDeviation=4",
            )
        }

    @Test
    fun `function names are read in any case`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: Blur(4px) DROP-SHADOW(1px 1px)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            assertIs<FilterPrimitive.GaussianBlur>(value = inline.primitives.first())
            assertIs<FilterPrimitive.DropShadow>(value = inline.primitives.last())
        }

    @Test
    fun `blur empty defaults to zero`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: blur()"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val blur = assertIs<FilterPrimitive.GaussianBlur>(value = inline.primitives.single())
            assertFloatEquals(
                expected = 0f,
                actual = blur.stdDeviation,
                message = "blur() must default to stdDeviation=0",
            )
        }

    @Test
    fun `blur two values uses the first sigma`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: blur(3 6)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val blur = assertIs<FilterPrimitive.GaussianBlur>(value = inline.primitives.single())
            assertFloatEquals(expected = 3f, actual = blur.stdDeviation, message = "blur(3 6) must use first value 3")
        }

    // ---- grayscale ----------------------------------------------------------

    /**
     * grayscale(a) desugar formula (CSS Filter Effects §14.4 / SVG spec §15.10):
     *   R' = (0.2126 + 0.7874*(1-a))R + (0.7152 - 0.7152*(1-a))G + (0.0722 - 0.0722*(1-a))B
     *
     * At a=1 (full grayscale):
     *   matrix[0] = 0.2126 + 0.7874*0 = 0.2126
     *   matrix[1] = 0.7152 - 0.7152*0 = 0.7152
     *   matrix[2] = 0.0722 - 0.0722*0 = 0.0722
     *
     * (All three RGB rows have the same coefficients — the rows differ only by
     * the c(1-a) factor, but at a=1 the factor is 0 so all rows are the luma-
     * weight row).
     */
    @Test
    fun `grayscale desugars to a ColorMatrix with the spec luma weights`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: grayscale(1)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val matrix = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            assertEquals(expected = 20, actual = matrix.values.size, message = "ColorMatrix must have 20 coefficients")
            // a=1: R row: [0.2126, 0.7152, 0.0722, 0, 0]
            assertFloatEquals(
                expected = 0.2126f,
                actual = matrix.values[0],
                message = "m[0] (Rr) grayscale luma weight R",
            )
            assertFloatEquals(
                expected = 0.7152f,
                actual = matrix.values[1],
                message = "m[1] (Rg) grayscale luma weight G",
            )
            assertFloatEquals(
                expected = 0.0722f,
                actual = matrix.values[2],
                message = "m[2] (Rb) grayscale luma weight B",
            )
            assertFloatEquals(expected = 0f, actual = matrix.values[3], message = "m[3] (Ra) must be 0")
            assertFloatEquals(expected = 0f, actual = matrix.values[4], message = "m[4] (Rbias) must be 0")
            // A row: [0, 0, 0, 1, 0]
            assertFloatEquals(expected = 0f, actual = matrix.values[15], message = "m[15] (Ar) must be 0")
            assertFloatEquals(expected = 1f, actual = matrix.values[18], message = "m[18] (Aa) must be 1")
        }

    @Test
    fun `grayscale percent equals fractional amount`() =
        runTest {
            val rectPct = parseRect(rectSnippet = """<rect style="filter: grayscale(50%)"/>""")
            val rectFrac = parseRect(rectSnippet = """<rect style="filter: grayscale(0.5)"/>""")
            val inlinePct = assertIs<FilterValue.Inline>(value = rectPct.style.filter)
            val inlineFrac = assertIs<FilterValue.Inline>(value = rectFrac.style.filter)
            val matrixPct =
                assertIs<ColorMatrixType.Matrix>(
                    value = assertIs<FilterPrimitive.ColorMatrix>(value = inlinePct.primitives.single()).type,
                )
            val matrixFrac =
                assertIs<ColorMatrixType.Matrix>(
                    value = assertIs<FilterPrimitive.ColorMatrix>(value = inlineFrac.primitives.single()).type,
                )
            // At a=0.5: matrix[0] = 0.2126 + 0.7874*0.5 = 0.6063
            val expected0 = 0.2126f + 0.7874f * 0.5f
            assertFloatEquals(
                expected = expected0,
                actual = matrixPct.values[0],
                eps = 0.002f,
                message = "50% grayscale m[0]",
            )
            assertFloatEquals(
                expected = expected0,
                actual = matrixFrac.values[0],
                eps = 0.002f,
                message = "0.5 grayscale m[0]",
            )
        }

    @Test
    fun `grayscale default amount is one`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: grayscale()"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val matrix = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            // a=1 → all rows have luma weights; R row m[0]=0.2126
            assertFloatEquals(
                expected = 0.2126f,
                actual = matrix.values[0],
                eps = 0.002f,
                message = "grayscale() defaults a=1",
            )
        }

    // ---- sepia --------------------------------------------------------------

    /**
     * sepia(a) at a=1 (full sepia):
     *   R row: [0.393, 0.769, 0.189, 0, 0]
     *   G row: [0.349, 0.686, 0.168, 0, 0]
     *   B row: [0.272, 0.534, 0.131, 0, 0]
     *   A row: [0, 0, 0, 1, 0]
     *
     * General formula: row_R[i] = spec_full[i] + identity[i]*(1-a)
     * (e.g. R[0] = 0.393 + 0.607*(1-a); at a=1, R[0]=0.393).
     */
    @Test
    fun `sepia desugars to the spec sepia matrix`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: sepia(1)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val matrix = assertIs<ColorMatrixType.Matrix>(value = cm.type)
            assertEquals(expected = 20, actual = matrix.values.size)
            // a=1 sepia full matrix row R: [0.393, 0.769, 0.189, 0, 0]
            assertFloatEquals(expected = 0.393f, actual = matrix.values[0], eps = 0.002f, message = "sepia m[0] (Rr)")
            assertFloatEquals(expected = 0.769f, actual = matrix.values[1], eps = 0.002f, message = "sepia m[1] (Rg)")
            assertFloatEquals(expected = 0.189f, actual = matrix.values[2], eps = 0.002f, message = "sepia m[2] (Rb)")
            // G row: [0.349, 0.686, 0.168, 0, 0]
            assertFloatEquals(expected = 0.349f, actual = matrix.values[5], eps = 0.002f, message = "sepia m[5] (Gr)")
            assertFloatEquals(expected = 0.686f, actual = matrix.values[6], eps = 0.002f, message = "sepia m[6] (Gg)")
            // B row: [0.272, 0.534, 0.131, 0, 0]
            assertFloatEquals(expected = 0.272f, actual = matrix.values[10], eps = 0.002f, message = "sepia m[10] (Br)")
            // A row: [0, 0, 0, 1, 0]
            assertFloatEquals(
                expected = 1f,
                actual = matrix.values[18],
                eps = 0.002f,
                message = "sepia m[18] (Aa) must be 1",
            )
        }

    // ---- saturate -----------------------------------------------------------

    @Test
    fun `saturate desugars to a ColorMatrix Saturate`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: saturate(1.5)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val sat = assertIs<ColorMatrixType.Saturate>(value = cm.type)
            assertFloatEquals(expected = 1.5f, actual = sat.s, message = "saturate(1.5) must produce Saturate(s=1.5)")
        }

    // ---- hue-rotate ---------------------------------------------------------

    @Test
    fun `hue-rotate deg desugars to HueRotate degrees`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: hue-rotate(45deg)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val hr = assertIs<ColorMatrixType.HueRotate>(value = cm.type)
            assertFloatEquals(
                expected = 45f,
                actual = hr.degrees,
                message = "hue-rotate(45deg) must produce HueRotate(degrees=45)",
            )
        }

    @Test
    fun `hue-rotate rad converts to degrees`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: hue-rotate(1rad)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val hr = assertIs<ColorMatrixType.HueRotate>(value = cm.type)
            val expectedDeg = (180f / PI).toFloat()
            assertFloatEquals(
                expected = expectedDeg,
                actual = hr.degrees,
                eps = 0.01f,
                message = "hue-rotate(1rad) must convert to degrees",
            )
        }

    @Test
    fun `hue-rotate grad converts to degrees`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: hue-rotate(100grad)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val hr = assertIs<ColorMatrixType.HueRotate>(value = cm.type)
            // 100grad = 100 * 0.9 deg = 90 deg
            assertFloatEquals(
                expected = 90f,
                actual = hr.degrees,
                eps = 0.01f,
                message = "hue-rotate(100grad) must convert to 90 deg",
            )
        }

    @Test
    fun `hue-rotate turn converts to degrees`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: hue-rotate(0.25turn)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val hr = assertIs<ColorMatrixType.HueRotate>(value = cm.type)
            // 0.25turn = 0.25 * 360 = 90 deg
            assertFloatEquals(
                expected = 90f,
                actual = hr.degrees,
                eps = 0.01f,
                message = "hue-rotate(0.25turn) must convert to 90 deg",
            )
        }

    @Test
    fun `hue-rotate empty defaults to zero`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: hue-rotate()"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val cm = assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives.single())
            val hr = assertIs<ColorMatrixType.HueRotate>(value = cm.type)
            assertFloatEquals(expected = 0f, actual = hr.degrees, message = "hue-rotate() must default to 0 degrees")
        }

    // ---- brightness ---------------------------------------------------------

    /**
     * brightness(a) → ComponentTransfer with R/G/B = Linear(slope=a, intercept=0), A=Identity.
     */
    @Test
    fun `brightness desugars to ComponentTransfer linear slope`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: brightness(0.8)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ct = assertIs<FilterPrimitive.ComponentTransfer>(value = inline.primitives.single())
            val rFn = assertIs<TransferFunction.Linear>(value = ct.r)
            assertFloatEquals(expected = 0.8f, actual = rFn.slope, message = "brightness(0.8) R slope must be 0.8")
            assertFloatEquals(expected = 0f, actual = rFn.intercept, message = "brightness(0.8) R intercept must be 0")
            val gFn = assertIs<TransferFunction.Linear>(value = ct.g)
            assertFloatEquals(expected = 0.8f, actual = gFn.slope, message = "brightness(0.8) G slope must be 0.8")
            val bFn = assertIs<TransferFunction.Linear>(value = ct.b)
            assertFloatEquals(expected = 0.8f, actual = bFn.slope, message = "brightness(0.8) B slope must be 0.8")
            assertIs<TransferFunction.Identity>(value = ct.a)
        }

    // ---- contrast -----------------------------------------------------------

    /**
     * contrast(a) → ComponentTransfer R/G/B = Linear(slope=a, intercept=(1-a)/2), A=Identity.
     */
    @Test
    fun `contrast desugars to ComponentTransfer linear with intercept`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: contrast(1.5)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ct = assertIs<FilterPrimitive.ComponentTransfer>(value = inline.primitives.single())
            val rFn = assertIs<TransferFunction.Linear>(value = ct.r)
            assertFloatEquals(expected = 1.5f, actual = rFn.slope, message = "contrast(1.5) R slope must be 1.5")
            val expectedIntercept = (1f - 1.5f) / 2f // -0.25
            assertFloatEquals(
                expected = expectedIntercept,
                actual = rFn.intercept,
                eps = 0.002f,
                message = "contrast(1.5) R intercept must be (1-a)/2",
            )
            val gFn = assertIs<TransferFunction.Linear>(value = ct.g)
            assertFloatEquals(expected = 1.5f, actual = gFn.slope, message = "contrast(1.5) G slope must be 1.5")
            assertIs<TransferFunction.Identity>(value = ct.a)
        }

    // ---- invert -------------------------------------------------------------

    /**
     * invert(a) → ComponentTransfer R/G/B = Table([a, 1-a]), A=Identity.
     */
    @Test
    fun `invert desugars to ComponentTransfer table per colour channel`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: invert(0.7)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ct = assertIs<FilterPrimitive.ComponentTransfer>(value = inline.primitives.single())
            val rFn = assertIs<TransferFunction.Table>(value = ct.r)
            assertEquals(expected = 2, actual = rFn.values.size, message = "invert R Table must have 2 entries")
            assertFloatEquals(expected = 0.7f, actual = rFn.values[0], message = "invert(0.7) R table[0] must be a=0.7")
            assertFloatEquals(
                expected = 0.3f,
                actual = rFn.values[1],
                eps = 0.002f,
                message = "invert(0.7) R table[1] must be 1-a=0.3",
            )
            val gFn = assertIs<TransferFunction.Table>(value = ct.g)
            assertFloatEquals(expected = 0.7f, actual = gFn.values[0], message = "invert G table[0] must equal R")
            val bFn = assertIs<TransferFunction.Table>(value = ct.b)
            assertFloatEquals(expected = 0.7f, actual = bFn.values[0], message = "invert B table[0] must equal R")
            assertIs<TransferFunction.Identity>(value = ct.a)
        }

    // ---- opacity ------------------------------------------------------------

    /**
     * opacity(a) → ComponentTransfer A = Table([0, a]), R/G/B = Identity.
     */
    @Test
    fun `opacity desugars to ComponentTransfer alpha table`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: opacity(0.5)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ct = assertIs<FilterPrimitive.ComponentTransfer>(value = inline.primitives.single())
            assertIs<TransferFunction.Identity>(value = ct.r)
            assertIs<TransferFunction.Identity>(value = ct.g)
            assertIs<TransferFunction.Identity>(value = ct.b)
            val aFn = assertIs<TransferFunction.Table>(value = ct.a)
            assertEquals(expected = 2, actual = aFn.values.size, message = "opacity A Table must have 2 entries")
            assertFloatEquals(expected = 0f, actual = aFn.values[0], message = "opacity(0.5) A table[0] must be 0")
            assertFloatEquals(
                expected = 0.5f,
                actual = aFn.values[1],
                message = "opacity(0.5) A table[1] must be a=0.5",
            )
        }

    // ---- drop-shadow --------------------------------------------------------

    @Test
    fun `drop-shadow colour first parses offset blur colour`() =
        runTest {
            // drop-shadow(blue 4 5 6) — colour-first form
            val rect = parseRect(rectSnippet = """<rect style="filter: drop-shadow(blue 4 5 6)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ds = assertIs<FilterPrimitive.DropShadow>(value = inline.primitives.single())
            val color = assertIs<Color.Resolved>(value = ds.floodColor)
            assertFloatEquals(expected = 4f, actual = ds.dx, message = "drop-shadow dx must be 4")
            assertFloatEquals(expected = 5f, actual = ds.dy, message = "drop-shadow dy must be 5")
            assertFloatEquals(expected = 6f, actual = ds.stdDeviation, message = "drop-shadow stdDeviation must be 6")
            // blue = (0, 0, 1, 1) in SVG named-color
            assertFloatEquals(expected = 0f, actual = color.r, message = "blue flood r=0")
            assertFloatEquals(expected = 0f, actual = color.g, message = "blue flood g=0")
            assertTrue(actual = color.b > 0.5f, message = "blue flood b must be high; got ${color.b}")
        }

    @Test
    fun `drop-shadow colour last`() =
        runTest {
            // drop-shadow(4 5 6 blue) — colour-last form
            val rect = parseRect(rectSnippet = """<rect style="filter: drop-shadow(4 5 6 blue)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ds = assertIs<FilterPrimitive.DropShadow>(value = inline.primitives.single())
            val color = assertIs<Color.Resolved>(value = ds.floodColor)
            assertFloatEquals(expected = 4f, actual = ds.dx, message = "colour-last dx must be 4")
            assertFloatEquals(expected = 5f, actual = ds.dy, message = "colour-last dy must be 5")
            assertFloatEquals(expected = 6f, actual = ds.stdDeviation, message = "colour-last stdDeviation must be 6")
            assertTrue(actual = color.b > 0.5f, message = "colour-last: blue flood b must be high; got ${color.b}")
        }

    @Test
    fun `drop-shadow without a colour takes the one of the element`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: drop-shadow(4 5 6)"/>""")
            assertEquals(
                expected =
                    parseRect(
                        rectSnippet = """<rect style="filter: drop-shadow(4 5 6 currentColor)"/>""",
                    ).style.filter,
                actual = rect.style.filter,
            )
            assertEquals(
                expected = Color.CurrentColor,
                actual =
                    assertIs<FilterPrimitive.DropShadow>(
                        value = assertIs<FilterValue.Inline>(value = rect.style.filter).primitives.single(),
                    ).floodColor,
            )
        }

    @Test
    fun `drop-shadow keeps currentColor for the cascade`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect color="red" style="filter: drop-shadow(currentColor 4 5)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ds = assertIs<FilterPrimitive.DropShadow>(value = inline.primitives.single())
            assertEquals(expected = Color.CurrentColor, actual = ds.floodColor)
        }

    @Test
    fun `drop-shadow without blur defaults zero`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: drop-shadow(10 15)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ds = assertIs<FilterPrimitive.DropShadow>(value = inline.primitives.single())
            assertFloatEquals(expected = 10f, actual = ds.dx, message = "no-blur dx must be 10")
            assertFloatEquals(expected = 15f, actual = ds.dy, message = "no-blur dy must be 15")
            assertFloatEquals(
                expected = 0f,
                actual = ds.stdDeviation,
                message = "no-blur stdDeviation must default to 0",
            )
        }

    @Test
    fun `drop-shadow comma separated`() =
        runTest {
            val rect = parseRect(rectSnippet = """<rect style="filter: drop-shadow(red, 10, 15)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            val ds = assertIs<FilterPrimitive.DropShadow>(value = inline.primitives.single())
            val color = assertIs<Color.Resolved>(value = ds.floodColor)
            assertFloatEquals(expected = 10f, actual = ds.dx, message = "comma-sep dx must be 10")
            assertFloatEquals(expected = 15f, actual = ds.dy, message = "comma-sep dy must be 15")
            // red = (1, 0, 0, 1)
            assertTrue(actual = color.r > 0.5f, message = "comma-sep red flood r must be high; got ${color.r}")
            assertFloatEquals(
                expected = 0f,
                actual = color.g,
                eps = 0.1f,
                message = "comma-sep red flood g must be low",
            )
        }

    // ---- function list ------------------------------------------------------

    @Test
    fun `a function list parses all primitives in order`() =
        runTest {
            // grayscale(1) blur(2) — two functions; Inline must contain 2 primitives in order.
            val rect = parseRect(rectSnippet = """<rect style="filter: grayscale(1) blur(2)"/>""")
            val inline = assertIs<FilterValue.Inline>(value = rect.style.filter)
            assertEquals(
                expected = 2,
                actual = inline.primitives.size,
                message = "function list must produce 2 primitives",
            )
            assertIs<FilterPrimitive.ColorMatrix>(value = inline.primitives[0])
            assertIs<FilterPrimitive.GaussianBlur>(value = inline.primitives[1])
        }

    // ---- invalid list → whole filter invalidated ----------------------------

    @Test
    fun `a single invalid function invalidates the whole filter`() =
        runTest {
            // A function list with one valid + one invalid function must unset the whole filter
            // and emit a warning (resvg renders unfiltered for an invalid list).
            val issues = mutableListOf<String>()
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="filter: blur(2) notAValidFunction(1)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            // The entire filter property must be unset (null) because one function is invalid.
            assertNull(
                actual = rect.style.filter,
                message = "an invalid function in the list must unset the whole filter (resvg behaviour); got ${rect.style.filter}",
            )
            // A warning must have been issued.
            val warnings = result.issues.filter { it.severity != Severity.Info }
            assertTrue(
                actual = warnings.isNotEmpty(),
                message = "an invalid filter function list must emit a warning; got ${result.issues}",
            )
        }

    // ---- url reference forward lock -----------------------------------------

    @Test
    fun `a url reference still parses to FilterValue Ref`() =
        runTest {
            // Forward lock: url(#id) must NOT be broken by the filter-function parsing.
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="filter: url(#myFilter)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val ref =
                assertIs<FilterValue.Ref>(
                    value = rect.style.filter,
                    message = "url(#id) must still parse to FilterValue.Ref",
                )
            assertEquals(
                expected = "myFilter",
                actual = ref.id,
                message = "Ref id must be the bare id without the hash",
            )
        }

    @Test
    fun `drop-shadow reads a colour that is written as a function`() =
        runTest {
            for (colour in listOf(
                "rgba(255,0,0,.3)",
                "rgba( 255, 0, 0, .3 )",
                "RGB(255, 0, 0)",
                "hsl(0,100%,50%)",
                "hsl(0 100% 50%)",
            )) {
                val resolved = assertIs<Color.Resolved>(value = Color.parse(input = colour), message = colour)
                val shadow =
                    FilterPrimitive.DropShadow(
                        dx = 8f,
                        dy = 6f,
                        stdDeviation = 2f,
                        floodColor = resolved,
                        floodOpacity = 1f,
                    )
                val half =
                    assertIs<FilterValue.Inline>(
                        value = parseRect(rectSnippet = """<rect filter="opacity(.5)"/>""").style.filter,
                    ).primitives.single()
                val lists =
                    mapOf(
                        "drop-shadow(8px 6px 2px $colour)" to listOf(element = shadow),
                        "drop-shadow($colour 8px 6px 2px)" to listOf(element = shadow),
                        "drop-shadow($colour, 8px, 6px, 2px)" to listOf(element = shadow),
                        "drop-shadow(8px 6px 2px $colour) opacity(.5)" to listOf(shadow, half),
                        "drop-shadow($colour 8px 6px 2px)opacity(.5)drop-shadow(8px 6px 2px $colour)" to
                            listOf(shadow, half, shadow),
                    )
                for (list in lists) {
                    for (rect in listOf("""<rect filter="${list.key}"/>""", """<rect style="filter:${list.key}"/>""")) {
                        assertEquals(
                            expected =
                                ReadFilter(
                                    filter = FilterValue.Inline(primitives = list.value.toPersistentList()),
                                    issues = emptyList(),
                                ),
                            actual = readFilter(rect = rect),
                            message = rect,
                        )
                    }
                }
            }
        }

    @Test
    fun `a comment between two functions is no text`() =
        runTest {
            val expected = parseRect(rectSnippet = """<rect filter="blur(1px) opacity(.5)"/>""").style.filter
            assertEquals(
                expected = expected,
                actual = parseRect(rectSnippet = """<rect filter="blur(1px)/* soft */opacity(.5)"/>""").style.filter,
            )
        }

    /** The value set before stays, and one warning says so. */
    @Test
    fun `a list that cannot be read as a whole is ignored with a warning`() =
        runTest {
            val lists =
                listOf(
                    "blur(1px) nonsense opacity(.5)",
                    "nonsense blur(1px)",
                    "blur(1px) nonsense",
                    "blur(1px), opacity(.5)",
                    "blur(1px)) opacity(.5)",
                    "blur(1px) (2px)",
                    "blur (1px)",
                    "blur(1px) opacity (.5)",
                    "drop-shadow(8px 8px 0 lab(50 40 59))",
                    "drop-shadow(8px 8px 0 2px red)",
                    "drop-shadow(8px 8px red rgb(0,0,255))",
                    "url(#f) blur(1px)",
                    "blur(1px) url(#f)",
                    "blur(1px) url('#a)b')",
                    "drop-shadow(8px 8px -1px)",
                    "opacity(.5) blur(-1px)",
                ) +
                    listOf(
                        "brightness",
                        "contrast",
                        "grayscale",
                        "invert",
                        "opacity",
                        "sepia",
                        "saturate",
                    ).map { "$it(-10%)" }
            val before =
                FilterValue.Inline(
                    primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)),
                )
            assertEquals(
                expected =
                    lists.associateWith {
                        ReadFilter(
                            filter = before,
                            issues = listOf(element = Severity.Warning),
                        )
                    },
                actual =
                    lists.associateWith {
                        readFilter(
                            rect = """<rect filter="blur(3px)" style="filter:$it"/>""",
                        )
                    },
            )
            assertEquals(
                expected =
                    lists.associateWith {
                        ReadFilter(
                            filter = null,
                            issues = listOf(element = Severity.Warning),
                        )
                    },
                actual = lists.associateWith { readFilter(rect = """<rect filter="$it"/>""") },
            )
        }

    @Test
    fun `a long value without a function is read once`() =
        runTest {
            for (value in listOf("a".repeat(n = LONG_VALUE), "(".repeat(n = LONG_VALUE), "a(".repeat(n = LONG_VALUE))) {
                assertNull(actual = parseRect(rectSnippet = """<rect filter="$value"/>""").style.filter)
            }
        }
}

/** Reading a value of this length once for each of its characters would not end in the time a test has. */
private const val LONG_VALUE = 400_000

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions per project rules)
// ---------------------------------------------------------------------------

/** The `filter` of an element, and how severe the issues about it are. */
private data class ReadFilter(
    val filter: FilterValue?,
    val issues: List<Severity>,
)

private suspend fun readFilter(rect: String): ReadFilter {
    val result = VektorParser.parse(xml = "<svg>$rect</svg>")
    val style =
        assertIs<SvgRect>(
            value =
                result.doc.root.children
                    .single(),
        ).style
    return ReadFilter(filter = style.filter, issues = result.issues.map { it.severity })
}

/**
 * Parse `<svg>[svgContent]</svg>` and return the single `<rect>` child of the root.
 */
private suspend fun parseRect(rectSnippet: String): SvgRect {
    val result = VektorParser.parse(xml = "<svg>$rectSnippet</svg>")
    return assertIs<SvgRect>(
        value =
            result.doc.root.children
                .single(),
    )
}

private fun assertFloatEquals(
    expected: Float,
    actual: Float,
    eps: Float = 0.0002f,
    message: String? = null,
) {
    val diff = abs(x = expected - actual)
    assertTrue(
        actual = diff <= eps,
        message =
            (message?.let { "$it: " } ?: "") +
                "expected $actual ≈ $expected (tolerance $eps, diff=$diff)",
    )
}
