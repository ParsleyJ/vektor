package com.parsleyj.vektor.samples

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor

/*
 * A long scrolling list of SVG drawings, used to time scrolling before and after a
 * change to the renderer's cache. The screen configures no cache of its own: it only
 * repeats a small set of deterministic documents, so whatever cache the renderer
 * grows can hit across rows.
 */

/** How many distinct documents the rows repeat. */
internal const val GALLERY_DOCUMENT_COUNT: Int = 20

/** How many rows the gallery list holds. */
internal const val GALLERY_ROW_COUNT: Int = 200

/** The semantics tag a script uses to find and scroll the gallery list. */
internal const val LONG_DRAWING_LIST_TEST_TAG: String = "long-drawing-list"

private const val GALLERY_LIST_HEIGHT_DP: Int = 480
private const val GALLERY_ROW_HEIGHT_DP: Int = 120
private const val GALLERY_SHAPE_ROWS: Int = 5
private const val GALLERY_SHAPE_COLUMNS: Int = 6
private const val GALLERY_CELL_SIZE: Int = 20
private const val GALLERY_HALF_CELL: Int = 10
private const val GALLERY_MIN_RADIUS: Int = 4
private const val GALLERY_RADIUS_VARIANTS: Int = 4
private const val GALLERY_RADIUS_STEP: Int = 2
private const val GALLERY_CLIP_BASE_RADIUS: Int = 36
private const val GALLERY_CLIP_VARIANTS: Int = 6
private const val GALLERY_CLIP_RADIUS_STEP: Int = 4
private const val GALLERY_STROKE_EVERY: Int = 3
private const val GALLERY_GRADIENT_MID_OFFSET: Int = 3
private const val GALLERY_GRADIENT_END_OFFSET: Int = 7
private const val GALLERY_PALETTE_SIZE: Int = 10

private const val GALLERY_COLOR_1: String = "#4FA1FF"
private const val GALLERY_COLOR_2: String = "#F5A623"
private const val GALLERY_COLOR_3: String = "#7ED321"
private const val GALLERY_COLOR_4: String = "#D0021B"
private const val GALLERY_COLOR_5: String = "#9013FE"
private const val GALLERY_COLOR_6: String = "#50E3C2"
private const val GALLERY_COLOR_7: String = "#4A90D9"
private const val GALLERY_COLOR_8: String = "#417505"
private const val GALLERY_COLOR_9: String = "#F8E71C"
private const val GALLERY_COLOR_10: String = "#BD10E0"

private val GALLERY_PALETTE: List<String> =
    listOf(
        GALLERY_COLOR_1,
        GALLERY_COLOR_2,
        GALLERY_COLOR_3,
        GALLERY_COLOR_4,
        GALLERY_COLOR_5,
        GALLERY_COLOR_6,
        GALLERY_COLOR_7,
        GALLERY_COLOR_8,
        GALLERY_COLOR_9,
        GALLERY_COLOR_10,
    )

private const val SVG_OPEN: String = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 120 120\">"
private const val SVG_CLOSE: String = "</svg>"
private const val DEFS_OPEN: String = "<defs>"
private const val DEFS_CLOSE: String = "</defs>"
private const val GRADIENT_OPEN: String = "<linearGradient id=\"fade\" x1=\"0\" y1=\"0\" x2=\"1\" y2=\"1\">"
private const val GRADIENT_CLOSE: String = "</linearGradient>"
private const val STOP_START: String = "<stop offset=\"0\" stop-color=\""
private const val STOP_MIDDLE: String = "<stop offset=\"0.5\" stop-color=\""
private const val STOP_END: String = "<stop offset=\"1\" stop-color=\""
private const val CLIP_OPEN: String = "<clipPath id=\"window\"><circle cx=\"60\" cy=\"60\" r=\""
private const val CLIP_CLOSE: String = "\"/></clipPath>"
private const val BACKDROP_RECT: String = "<rect x=\"0\" y=\"0\" width=\"120\" height=\"120\" fill=\"url(#fade)\"/>"
private const val CLIPPED_GROUP_OPEN: String = "<g clip-path=\"url(#window)\">"
private const val CLIPPED_GROUP_CLOSE: String = "</g>"
private const val CIRCLE_OPEN: String = "<circle cx=\""
private const val CIRCLE_CY_INFIX: String = "\" cy=\""
private const val CIRCLE_R_INFIX: String = "\" r=\""
private const val RECT_OPEN: String = "<rect x=\""
private const val RECT_Y_INFIX: String = "\" y=\""
private const val RECT_WIDTH_INFIX: String = "\" width=\""
private const val RECT_HEIGHT_INFIX: String = "\" height=\""
private const val FILL_INFIX: String = "\" fill=\""
private const val STROKE_ATTRIBUTE: String = "\" stroke=\"#1D1D1F\" stroke-width=\"2\""
private const val TAG_CLOSE: String = "\"/>"
private const val TEXT_OPEN: String = "<text x=\"60\" y=\"112\" text-anchor=\"middle\" font-size=\"9\" fill=\"#1D1D1F\">"
private const val TEXT_CLOSE: String = "</text>"
private const val LABEL_PREFIX: String = "Gallery doc "

/**
 * The SVG source of gallery document [documentIndex]: a gradient backdrop, a clipped group
 * of [GALLERY_SHAPE_ROWS] x [GALLERY_SHAPE_COLUMNS] circles and rects whose sizes and colors
 * derive from the index, and a text label. Pure arithmetic on the index, so the same index
 * always yields the same string and distinct indices yield distinct strings.
 */
internal fun galleryDocumentSvg(documentIndex: Int): String {
    val builder = StringBuilder()
    builder.append(SVG_OPEN)
    builder.append(DEFS_OPEN)
    builder.append(GRADIENT_OPEN)
    builder.append(STOP_START).append(GALLERY_PALETTE[documentIndex % GALLERY_PALETTE_SIZE]).append(TAG_CLOSE)
    builder
        .append(STOP_MIDDLE)
        .append(
            GALLERY_PALETTE[
                (documentIndex + GALLERY_GRADIENT_MID_OFFSET) %
                    GALLERY_PALETTE_SIZE,
            ],
        ).append(TAG_CLOSE)
    builder
        .append(
            STOP_END,
        ).append(GALLERY_PALETTE[(documentIndex + GALLERY_GRADIENT_END_OFFSET) % GALLERY_PALETTE_SIZE])
        .append(TAG_CLOSE)
    builder.append(GRADIENT_CLOSE)
    val clipRadius = GALLERY_CLIP_BASE_RADIUS + (documentIndex % GALLERY_CLIP_VARIANTS) * GALLERY_CLIP_RADIUS_STEP
    builder.append(CLIP_OPEN).append(clipRadius).append(CLIP_CLOSE)
    builder.append(DEFS_CLOSE)
    builder.append(BACKDROP_RECT)
    builder.append(CLIPPED_GROUP_OPEN)
    for (row in 0 until GALLERY_SHAPE_ROWS) {
        for (column in 0 until GALLERY_SHAPE_COLUMNS) {
            val centerX = column * GALLERY_CELL_SIZE + GALLERY_HALF_CELL
            val centerY = row * GALLERY_CELL_SIZE + GALLERY_HALF_CELL
            val radius =
                GALLERY_MIN_RADIUS + ((documentIndex + row + column) % GALLERY_RADIUS_VARIANTS) * GALLERY_RADIUS_STEP
            val color = GALLERY_PALETTE[(documentIndex + row * GALLERY_SHAPE_COLUMNS + column) % GALLERY_PALETTE_SIZE]
            if ((documentIndex + row + column) % 2 == 0) {
                builder
                    .append(CIRCLE_OPEN)
                    .append(centerX)
                    .append(CIRCLE_CY_INFIX)
                    .append(centerY)
                    .append(CIRCLE_R_INFIX)
                    .append(radius)
            } else {
                builder
                    .append(RECT_OPEN)
                    .append(centerX - radius)
                    .append(RECT_Y_INFIX)
                    .append(centerY - radius)
                    .append(RECT_WIDTH_INFIX)
                    .append(radius * 2)
                    .append(RECT_HEIGHT_INFIX)
                    .append(radius * 2)
            }
            builder.append(FILL_INFIX).append(color)
            if ((documentIndex + row) % GALLERY_STROKE_EVERY == 0) {
                builder.append(STROKE_ATTRIBUTE)
            }
            builder.append(TAG_CLOSE)
        }
    }
    builder.append(CLIPPED_GROUP_CLOSE)
    builder
        .append(TEXT_OPEN)
        .append(LABEL_PREFIX)
        .append(documentIndex)
        .append(TEXT_CLOSE)
    builder.append(SVG_CLOSE)
    return builder.toString()
}

/** The [GALLERY_DOCUMENT_COUNT] distinct document strings, in the order rows repeat them. */
internal fun galleryDocumentList(): List<String> =
    List(size = GALLERY_DOCUMENT_COUNT) { index -> galleryDocumentSvg(documentIndex = index) }

/**
 * The gallery screen: a [LazyColumn] of [GALLERY_ROW_COUNT] fixed-height rows, each drawing one
 * of the shared document strings through the string [Vektor] overload, repeating in order so a
 * renderer cache can hit across rows. The list carries [LONG_DRAWING_LIST_TEST_TAG] so a script
 * can find and scroll it. No cache is configured here; the screen exists to time scrolling
 * before and after a renderer cache change.
 */
@Composable
internal fun LongDrawingListDemo() {
    val documents = remember { galleryDocumentList() }
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height = GALLERY_LIST_HEIGHT_DP.dp)
                .testTag(tag = LONG_DRAWING_LIST_TEST_TAG),
    ) {
        items(count = GALLERY_ROW_COUNT) { row ->
            GalleryRow(svg = documents[row % GALLERY_DOCUMENT_COUNT])
        }
    }
}

/** One gallery row: a fixed-height frame drawing [svg] through the string [Vektor] overload. */
@Composable
private fun GalleryRow(svg: String) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height = GALLERY_ROW_HEIGHT_DP.dp)
                .border(width = 1.dp, color = MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize())
    }
}
