package com.parsleyj.vektor.render.headless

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

/** SVG pictures in `<image>` elements: what they may create together. */
class EmbeddedPictureLimitsTest {
    @Test
    fun `pictures that create many elements stop at one common limit with one error`() {
        val pictures = List(PICTURES) { fanOut(id = it) }

        assertEquals("1 error, first true, last false, after true", outcomeOf(pictures))
        assertEquals("0 error, first true, last true, after true", outcomeOf(pictures, maxCreatedElements = PICTURES * PICTURE_ELEMENTS))
    }

    @Test
    fun `a picture that creates too much by itself is reported as an embedded one`() {
        val pictures = List(PICTURES) { fanOut(id = it) }

        val errors =
            errorsOf(
                embedded(pictures[0], column = 0) + embedded(pictures[1], column = 1),
                maxCreatedElements =
                    PICTURE_ELEMENTS / 2,
            )

        assertEquals(
            listOf("in an embedded SVG picture: references create more than"),
            errors.map {
                it.substringBefore(" ${PICTURE_ELEMENTS / 2} ")
            },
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
                runBlocking { VektorRasterizer.rasterize(document, IntSize(CELL, CELL), maxCreatedElements = limit) }.issues.size
            }

        assertEquals(listOf(1, 0, 1), errors)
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
                val images = """<image width="8" height="8" href="${level + 1}.svg"/>""".repeat(IMAGES_PER_FILE)
                "$level.svg" to picture(images + SQUARE.repeat(SQUARES_PER_FILE))
            }
        val reads = mutableListOf<String>()
        val resolver =
            AssetResolver { href ->
                reads += href
                files[href]?.encodeToByteArray()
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

/** 4,222 elements from about 40 written ones, well below what a single document may create. */
private fun fanOut(id: Int): String {
    val levels =
        (1..3).joinToString("") { level ->
            """<g id="l$level">${"""<use href="#l${level - 1}"/>""".repeat(FAN)}</g>"""
        }
    return """<defs><g id="l0">${SQUARE.repeat(2)}</g>$levels</defs><use id="u$id" href="#l3"/>"""
}

private const val FAN = 10
private const val PICTURE_ELEMENTS = 4_222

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
    val result = runBlocking { VektorRasterizer.rasterizeSvg(document(images + after), size, maxCreatedElements = maxCreatedElements) }
    val pixels = result.bitmap.toPixelMap()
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
            IntSize(CELL, CELL),
            assetResolver = resolver,
            maxCreatedElements = maxCreatedElements,
        )
    }.issues
        .filter { it.severity == Severity.Error }
        .map { it.message }
