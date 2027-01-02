package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.render.drawTree
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.headless.RenderTestSupport.rasterizeToPixels
import com.parsleyj.vektor.render.suite.resvgRasterFontResolver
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
private const val PROGRAM = "com.parsleyj.vektor.render.headless.ParallelTextTestKt"
private const val WORKERS = 4
private const val TURNS = 500
private const val STYLES_PER_DOCUMENT = 10
private const val PROGRAM_TIMEOUT_SECONDS = 120L
private const val OVERLAP_WAIT_SECONDS = 1L
private val CANVAS: IntSize = IntSize(100, 50)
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
        assertProgramSucceeds(COLOURS_ONLY)
    }

    @Test
    fun `texts in application fonts draw in parallel as they do alone`() {
        assertProgramSucceeds(APPLICATION_FONTS)
    }

    @Test
    fun `texts in many styles draw in parallel as they do alone`() {
        assertProgramSucceeds(MANY_STYLES)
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
            FontResolver { _, _, _ ->
                mostInside.accumulateAndGet(inside.incrementAndGet(), ::maxOf)
                bothInside.countDown()
                bothInside.await(OVERLAP_WAIT_SECONDS, TimeUnit.SECONDS)
                inside.decrementAndGet()
                null
            }
        val tree = runBlocking { VektorPipeline.renderTree(document(text())) }
        inParallel(workers = 2) { drawTree(tree, resolver) }
        assertEquals(1, mostInside.get())
    }

    private fun drawTree(
        tree: List<Renderable>,
        resolver: FontResolver,
    ) {
        val canvas = Canvas(ImageBitmap(CANVAS.width, CANVAS.height))
        val size = Size(CANVAS.width.toFloat(), CANVAS.height.toFloat())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, size) {
            drawTree(this, tree, fontResolver = resolver)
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
            assertTrue(hasFinished, "still drawing after $PROGRAM_TIMEOUT_SECONDS s")
            assertEquals(0, process.exitValue(), output.readText())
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
    val documents = documentsFor(args.single())
    val drawings =
        inParallel(WORKERS) { worker ->
            List(TURNS) { turn ->
                val index = (worker + turn) % documents.size
                Drawing(index, pixels(documents[index]))
            }
        }.flatten()
    val expected = documents.map { pixels(it) }
    val differing = drawings.count { !it.pixels.contentEquals(expected[it.document]) }
    println("$differing of ${drawings.size} parallel drawings differ from the drawing made alone")
    exitProcess(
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
            COLOURS.map { document(text(colour = it)) }
        }

        APPLICATION_FONTS -> {
            COLOURS.mapIndexed { index, colour -> document(text(colour, FAMILIES[index % FAMILIES.size])) }
        }

        MANY_STYLES -> {
            List(TURNS) { index ->
                document(
                    List(STYLES_PER_DOCUMENT) { style -> text(size = 20f + index * 0.05f + style * 0.001f) }.joinToString(""),
                )
            }
        }

        else -> {
            error("unknown texts: $texts")
        }
    }

private fun text(
    colour: String = "000",
    family: String = NO_FAMILY,
    size: Float = 60f,
): String = """<text y="60" font-size="$size" font-family="$family" fill="#$colour">HHHH</text>"""

private fun document(texts: String): SvgDocument =
    runBlocking {
        VektorParser.parse("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">$texts</svg>""").doc
    }

/** The suite's resolver knows [FAMILIES]. */
private fun pixels(document: SvgDocument): IntArray = rasterizeToPixels(document, CANVAS, fontResolver = resvgRasterFontResolver).buffer

private fun <T> inParallel(
    workers: Int,
    work: (Int) -> T,
): List<T> {
    val pool: ExecutorService = Executors.newFixedThreadPool(workers)
    try {
        return pool.invokeAll(List(workers) { worker -> Callable { work(worker) } }).map { it.get() }
    } finally {
        pool.shutdownNow()
    }
}
