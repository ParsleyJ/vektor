package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.drawTree
import com.parsleyj.vektor.raster.headless.RenderTestSupport.rasterizeToPixels
import com.parsleyj.vektor.raster.suite.resvgRasterFontResolver
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val COLOURS_ONLY = "colours-only"
private const val APPLICATION_FONTS = "application-fonts"
private const val MANY_STYLES = "many-styles"
private const val PROGRAM = "com.parsleyj.vektor.raster.headless.ParallelTextTestKt"
private const val WORKERS = 4
private const val TURNS = 500
private const val STYLES_PER_DOCUMENT = 10
private const val PROGRAM_TIMEOUT_SECONDS = 120L
private const val OVERLAP_WAIT_SECONDS = 1L
private val CANVAS: IntSize = IntSize(width = 100, height = 50)
private val COLOURS: List<String> = listOf("f00", "0f0", "00f", "fc0", "0ff", "f0f", "000", "888")
private val FAMILIES: List<String> = listOf("Noto Sans", "Noto Serif", "Noto Mono", "Yellowtail")

/** Unknown to the resolver, so the platform's default font is drawn. */
private const val NO_FAMILY = "Unknown"

/**
 * Parallel drawing of text. The races under test end the process from native
 * code or never return, so [main] draws in a JVM of its own and the tests read
 * its exit code.
 */
internal class ParallelTextTest {
    @Test
    fun `texts differing only in colour draw in parallel as they do alone`() {
        assertProgramSucceeds(texts = COLOURS_ONLY)
    }

    @Test
    fun `texts in application fonts draw in parallel as they do alone`() {
        assertProgramSucceeds(texts = APPLICATION_FONTS)
    }

    @Test
    fun `texts in many styles draw in parallel as they do alone`() {
        assertProgramSucceeds(texts = MANY_STYLES)
    }

    /**
     * Fonts are resolved while a text is laid out, so a resolver sees whether two
     * threads are inside text drawing together. The first call waits for a second
     * one, which arrives in time only when nothing keeps the threads apart.
     */
    @Test
    fun `two threads are never inside text drawing together`() {
        val inside = AtomicInteger()
        val mostInside = AtomicInteger()
        val bothInside = CountDownLatch(2)
        val resolver =
            FontLookup { _, _, _ ->
                mostInside.accumulateAndGet(inside.incrementAndGet(), ::maxOf)
                bothInside.countDown()
                bothInside.await(OVERLAP_WAIT_SECONDS, TimeUnit.SECONDS)
                inside.decrementAndGet()
                null
            }
        val tree = runBlocking { ProjectAssembly.pipeline().renderTree(document = document(texts = text())) }
        inParallel(workers = 2) { drawTree(tree = tree, resolver = resolver) }
        assertEquals(expected = 1, actual = mostInside.get())
    }

    private fun drawTree(
        tree: List<Renderable>,
        resolver: FontLookup,
    ) {
        val canvas = Canvas(image = ImageBitmap(width = CANVAS.width, height = CANVAS.height))
        val size = Size(width = CANVAS.width.toFloat(), height = CANVAS.height.toFloat())
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = size,
        ) {
            drawTree(scope = this, tree = tree, fontResolver = resolver)
        }
    }

    private fun assertProgramSucceeds(texts: String) {
        val directory: Path = Files.createTempDirectory("parallel-text")
        try {
            val output = directory.resolve("output.txt").toFile()
            val appendToOutput = ProcessBuilder.Redirect.appendTo(output)
            val command =
                listOf(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Xmx512m",
                    "-XX:-CreateCoredumpOnCrash",
                    "-XX:ErrorFile=${directory.resolve("crash.log")}",
                    PROGRAM,
                    texts,
                )
            val process =
                ProcessBuilder(command)
                    .redirectOutput(appendToOutput)
                    .redirectError(appendToOutput)
                    .apply { environment()["CLASSPATH"] = System.getProperty("java.class.path") }
                    .start()
            val hasFinished = process.waitFor(PROGRAM_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!hasFinished) {
                process.destroyForcibly().waitFor()
            }
            assertTrue(actual = hasFinished, message = "still drawing after $PROGRAM_TIMEOUT_SECONDS s")
            assertEquals(expected = 0, actual = process.exitValue(), message = output.readText())
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}

/** What one worker drew for the document at index [document]. */
private class Drawing(
    val document: Int,
    val pixels: IntArray,
)

/**
 * Draw the documents on [WORKERS] threads, then each once alone, and exit with 0
 * only when all drawings of a document are equal. The parallel part comes first,
 * so it also covers the first use of every font and style.
 */
internal fun main(args: Array<String>) {
    val documents = documentsFor(texts = args.single())
    val drawings =
        inParallel(workers = WORKERS) { worker ->
            List(size = TURNS) { turn ->
                val index = (worker + turn) % documents.size
                Drawing(document = index, pixels = pixels(document = documents[index]))
            }
        }.flatten()
    val expected = documents.map { pixels(document = it) }
    val differing = drawings.count { !it.pixels.contentEquals(other = expected[it.document]) }
    println(message = "$differing of ${drawings.size} parallel drawings differ from the drawing made alone")
    exitProcess(
        status =
            if (differing == 0) {
                0
            } else {
                1
            },
    )
}

private fun documentsFor(texts: String): List<SvgDocument> =
    when (texts) {
        COLOURS_ONLY -> {
            COLOURS.map { document(texts = text(colour = it)) }
        }

        APPLICATION_FONTS -> {
            COLOURS.mapIndexed { index, colour ->
                document(
                    texts =
                        text(
                            colour = colour,
                            family =
                                FAMILIES[
                                    index %
                                        FAMILIES.size,
                                ],
                        ),
                )
            }
        }

        MANY_STYLES -> {
            List(size = TURNS) { index ->
                document(
                    texts =
                        List(
                            size = STYLES_PER_DOCUMENT,
                        ) { style -> text(size = 20f + index * 0.05f + style * 0.001f) }.joinToString(separator = ""),
                )
            }
        }

        else -> {
            error(message = "unknown texts: $texts")
        }
    }

private fun text(
    colour: String = "000",
    family: String = NO_FAMILY,
    size: Float = 60f,
): String = """<text y="60" font-size="$size" font-family="$family" fill="#$colour">HHHH</text>"""

private fun document(texts: String): SvgDocument =
    runBlocking {
        VektorParser.parse(xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">$texts</svg>""").doc
    }

/** The suite's resolver knows [FAMILIES]. */
private fun pixels(document: SvgDocument): IntArray =
    rasterizeToPixels(doc = document, size = CANVAS, fontResolver = resvgRasterFontResolver).buffer

private fun <T> inParallel(
    workers: Int,
    work: (Int) -> T,
): List<T> {
    val pool: ExecutorService = Executors.newFixedThreadPool(workers)
    try {
        return pool.invokeAll(List(size = workers) { worker -> Callable { work(worker) } }).map { it.get() }
    } finally {
        pool.shutdownNow()
    }
}
