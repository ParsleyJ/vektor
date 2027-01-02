package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Insets
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.render.toRasterPixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.Severity
import kotlinx.coroutines.runBlocking
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** SVG pictures in `<image>` elements: what they may create together. */
class EmbeddedPictureLimitsTest {
    @Test
    fun `pictures that create many elements stop at one common limit with one error`() {
        val pictures = List(PICTURES) { fanOut(id = it) }

        assertEquals("1 error, first true, last false, after true", outcomeOf(pictures))
        assertEquals("0 error, first true, last true, after true", outcomeOf(pictures, maxCreatedElements = PICTURES * PICTURE_ELEMENTS))
        // only the very last square is missing
        assertEquals(
            "1 error, first true, last true, after true",
            outcomeOf(pictures, maxCreatedElements = PICTURES * PICTURE_ELEMENTS - 1),
        )
    }

    @Test
    fun `a picture that creates too much by itself is reported as an embedded one`() {
        val limit = PICTURE_ELEMENTS / 2

        val errors = errorsOf(embedded(fanOut(id = 0), column = 0) + embedded(fanOut(id = 1), column = 1), maxCreatedElements = limit)

        assertEquals(listOf("in an embedded SVG picture: references create more than"), errors.map { it.substringBefore(" $limit ") })
    }

    @Test
    fun `a document and the pictures in it share the limit`() {
        val copied = """<defs><path id="p" d="M0 0H8V8H0Z" fill="#0f0"/></defs><use href="#p"/>"""
        val whole = embedded(copied, column = 0) + copied
        assertEquals(listOf(1, 0), listOf(1, 2).map { errorsOf(whole, maxCreatedElements = it).size })
    }

    @Test
    fun `what a picture writes and does not draw gives no room to its copies`() {
        val unused = SQUARE.repeat(12)
        val pictures =
            List(PICTURES) { """<defs><path id="p$it" d="M0 0H8V8H0Z" fill="#0f0"/>$unused</defs>""" + """<use href="#p$it"/>""".repeat(4) }
        assertEquals("1 error, first true, last false, after true", outcomeOf(pictures, maxCreatedElements = 4))
        assertEquals("0 error, first true, last true, after true", outcomeOf(pictures, maxCreatedElements = 4 * PICTURES))
    }

    @Test
    fun `an image that is no picture at all costs nothing`() {
        val resolver = AssetResolver { "neither SVG nor a raster image".encodeToByteArray() }
        assertEquals(emptyList(), errorsOf("""<image width="8" height="8" href="$BROKEN"/>""".repeat(2), resolver, maxCreatedElements = 0))
    }

    @Test
    fun `an image left out for the limit is reported with that reason`() {
        val icons = listOf("a", "b").joinToString("") { """<image width="8" height="8" href="$it.svg"/>""" }
        val resolver = AssetResolver { picture("<rect/>").encodeToByteArray() }
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    document(icons),
                    PixelSize(CELL, CELL),
                    assetResolver = resolver,
                    maxCreatedElements = 0,
                )
            }
        assertEquals(
            listOf("image href 'b.svg' resolved but did not decode (maxCreatedElements is reached); leaving unresolved"),
            result.issues.map { it.message }.filter { "href" in it },
        )
    }

    @Test
    fun `pictures count as well when an image inside them fails to load`() {
        val pictures =
            (0 until PICTURES).joinToString(
                "",
            ) { embedded(fanOut(id = it) + """<image width="8" height="8" href="$BROKEN"/>""", column = 0) }
        val resolver =
            AssetResolver { href ->
                check(href != BROKEN) { "offline" }
                DataUriAssetResolver().resolve(href)
            }

        assertEquals(1, errorsOf(pictures, resolver).size)
    }

    @Test
    fun `a document is drawn again with the limit of the second call`() {
        val document = runBlocking { VektorParser.parse(document("""<path id="p" d="M0 0H8V8H0Z"/><use href="#p"/>""")).doc }
        val errors =
            listOf(0, 1, 0).map { limit ->
                runBlocking { VektorRasterizer.rasterize(document, PixelSize(CELL, CELL), maxCreatedElements = limit) }.issues.size
            }

        assertEquals(listOf(1, 0, 1), errors)
    }

    @Test
    fun `every call reports what is left out`() {
        val copied = """<defs><path id="p" d="M0 0H8V8H0Z"/></defs><use href="#p"/>"""
        val resolver = DataUriAssetResolver()
        val errors =
            listOf(copied, embedded(copied, column = 0)).map { body ->
                val document = runBlocking { VektorParser.parse(document(body)).doc }
                List(2) {
                    val size = IntSize(CELL, CELL)
                    runBlocking { VektorRasterizer.rasterize(document, PixelSize(size.width, size.height), assetResolver = resolver, maxCreatedElements = 0) }.issues.size
                }
            }
        assertEquals(List(2) { listOf(1, 1) }, errors)
    }

    @Test
    fun `a negative limit is refused before anything else`() {
        val document = runBlocking { VektorParser.parse(document("")).doc }
        val padding = Insets(CELL.toFloat(), CELL.toFloat(), CELL.toFloat(), CELL.toFloat())
        assertFailsWith<IllegalArgumentException> {
            runBlocking { VektorRasterizer.rasterize(document, PixelSize(CELL, CELL), padding = padding, maxCreatedElements = -1) }
        }
        assertFailsWith<IllegalArgumentException> {
            runBlocking { VektorRasterizer.prepareSvg(document, { error("must not load") }, maxCreatedElements = -1) }
        }
    }

    @Test
    fun `hundreds of small pictures are all drawn`() {
        val icons = List(ICONS) { """<g id="i$it"><path d="M0 0H8V8H0Z" fill="#0f0"/><circle r="0"/></g>""" }

        assertEquals("0 error, first true, last true, after true", outcomeOf(icons))
    }

    @Test
    fun `files that show each other many times stop at the limit`() {
        val files =
            (1..FILE_LEVELS).associate { level ->
                val images = (1..IMAGES_PER_FILE).joinToString("") { """<image width="8" height="8" href="${level + 1}.svg?$it"/>""" }
                "$level.svg" to picture(images + SQUARE.repeat(SQUARES_PER_FILE))
            }
        val reads = mutableListOf<String>()
        val resolver =
            AssetResolver { href ->
                reads += href
                files[href.substringBefore('?')]?.encodeToByteArray()
            }

        val errors = errorsOf("""<image width="8" height="8" href="1.svg"/>""", resolver)

        assertEquals("1 error, all read false", "${errors.size} error, all read ${reads.size > ALL_FILE_READS / 2}")
    }
}

private const val BROKEN = "broken.png"
private const val CELL = 8
private const val PICTURES = 8
private const val ICONS = 200
private const val FILE_LEVELS = 4
private const val IMAGES_PER_FILE = 6
private const val SQUARES_PER_FILE = 1_500

/** 1 + 6 + 36 + 216 pictures and the images in the last ones. */
private const val ALL_FILE_READS = 1 + 6 + 36 + 216 + 1296

private const val SQUARE = """<path d="M0 0H8V8H0Z" fill="#0f0"/>"""

/** About 40 written elements that create 40 + 420 + 4,220 in the definitions and 4,222 drawn ones, below what a document may create. */
private fun fanOut(id: Int): String {
    val levels =
        (1..3).joinToString("") { level ->
            """<g id="l$level">${"""<use href="#l${level - 1}"/>""".repeat(FAN)}</g>"""
        }
    return """<defs><g id="l0">${SQUARE.repeat(2)}</g>$levels</defs><use id="u$id" href="#l3"/>"""
}

private const val FAN = 10
private const val PICTURE_ELEMENTS = 8_902

private fun picture(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg" width="$CELL" height="$CELL">$body</svg>"""

@OptIn(ExperimentalEncodingApi::class)
private fun embedded(
    body: String,
    column: Int,
): String {
    val data = Base64.encode(picture(body).encodeToByteArray())
    return """<image x="${column * CELL}" width="$CELL" height="$CELL" href="data:image/svg+xml;base64,$data"/>"""
}

private fun document(body: String): String = """<svg xmlns="http://www.w3.org/2000/svg">$body</svg>"""

/** The errors reported for [pictures] in a row, and whether the first, the last and a square after them are drawn. */
private fun outcomeOf(
    pictures: List<String>,
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
): String {
    val images = pictures.mapIndexed { column, body -> embedded(body, column) }.joinToString("")
    val after = """<path d="M${pictures.size * CELL} 0h8v8h-8z" fill="#0f0"/>"""
    val size = IntSize((pictures.size + 1) * CELL, CELL)
    val result = runBlocking { VektorRasterizer.rasterizeSvg(document(images + after), PixelSize(size.width, size.height), maxCreatedElements = maxCreatedElements) }
    val pixels = result.bitmap.toRasterPixelMap()
    val drawn = listOf(0, pictures.size - 1, pictures.size).map { pixels[it * CELL + CELL / 2, CELL / 2].alpha > 0f }
    val errors = result.issues.count { it.severity == Severity.Error }
    return "$errors error, first ${drawn[0]}, last ${drawn[1]}, after ${drawn[2]}"
}

private fun errorsOf(
    body: String,
    resolver: AssetResolver = DataUriAssetResolver(),
    maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
): List<String> =
    runBlocking {
        VektorRasterizer.rasterizeSvg(
            document(body),
            PixelSize(CELL, CELL),
            assetResolver = resolver,
            maxCreatedElements = maxCreatedElements,
        )
    }.issues
        .filter { it.severity == Severity.Error }
        .map { it.message }
