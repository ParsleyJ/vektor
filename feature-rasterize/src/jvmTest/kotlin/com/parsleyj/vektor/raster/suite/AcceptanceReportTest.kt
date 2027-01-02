package com.parsleyj.vektor.raster.suite

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Contracts for the resvg acceptance report ([acceptanceReport]) and the
 * ≥ 80% in-scope pass-rate gate.
 *
 * "In scope" = every manifest entry with a threshold ([EntryPolicy.Pass] or
 * [EntryPolicy.Fail]); [EntryPolicy.Skip] entries are out of scope and excluded
 * from the denominator. An entry "passes" iff it is graduated to [EntryPolicy.Pass]
 * (the suite test [ResvgSuiteTest] separately enforces that every Pass entry meets
 * its real SSIM floor). Features are the top-level directory of each fixture path.
 */
class AcceptanceReportTest {
    @Test
    fun `groups entries by feature and tallies pass over in-scope`() {
        val report =
            acceptanceReport(
                entries =
                    mapOf(
                        "shapes/circle/a.svg" to EntryPolicy.Pass(score = 95f),
                        "shapes/rect/b.svg" to EntryPolicy.Pass(score = 90f),
                        "shapes/ellipse/c.svg" to EntryPolicy.Fail(),
                        "text/simple/d.svg" to EntryPolicy.Pass(score = 90f),
                        "text/tspan/e.svg" to EntryPolicy.Skip,
                    ),
            )

        val shapes = report.perFeature.single { it.feature == "shapes" }
        assertEquals(expected = 2, actual = shapes.passed, message = "shapes passed")
        assertEquals(expected = 3, actual = shapes.inScope, message = "shapes in-scope (2 pass + 1 fail)")

        val text = report.perFeature.single { it.feature == "text" }
        assertEquals(expected = 1, actual = text.passed, message = "text passed")
        assertEquals(expected = 1, actual = text.inScope, message = "text in-scope (skip excluded)")
    }

    @Test
    fun `overall rate excludes skips and sums across features`() {
        val report =
            acceptanceReport(
                entries =
                    mapOf(
                        "shapes/a.svg" to EntryPolicy.Pass(score = 95f),
                        "shapes/b.svg" to EntryPolicy.Fail(),
                        "structure/c.svg" to EntryPolicy.Pass(score = 90f),
                        "structure/d.svg" to EntryPolicy.Skip,
                    ),
            )

        assertEquals(expected = 2, actual = report.totalPassed)
        assertEquals(expected = 3, actual = report.totalInScope)
        assertEquals(expected = 1, actual = report.skipped)
        assertEquals(expected = 2.0 / 3.0, actual = report.overallRate, absoluteTolerance = 1e-9)
    }

    @Test
    fun `features are sorted and empty input is an empty report`() {
        val empty = acceptanceReport(entries = emptyMap())
        assertEquals(expected = 0, actual = empty.totalInScope)
        assertEquals(expected = 0.0, actual = empty.overallRate, absoluteTolerance = 1e-9)

        val report =
            acceptanceReport(
                entries =
                    mapOf(
                        "text/a.svg" to EntryPolicy.Pass(score = 90f),
                        "shapes/b.svg" to EntryPolicy.Pass(score = 90f),
                    ),
            )
        assertEquals(expected = listOf("shapes", "text"), actual = report.perFeature.map { it.feature })
    }

    @Test
    fun `html report names the surface, every feature, and the overall percentage`() {
        val report =
            acceptanceReport(
                entries =
                    mapOf(
                        "shapes/a.svg" to EntryPolicy.Pass(score = 95f),
                        "shapes/b.svg" to EntryPolicy.Fail(),
                    ),
            )
        val html = report.toHtml(surface = "jvm")

        assertTrue(actual = html.contains(other = "<html"), message = "is an HTML document")
        assertTrue(actual = html.contains(other = "jvm"), message = "names the surface")
        assertTrue(actual = html.contains(other = "shapes"), message = "lists the feature")
        assertTrue(actual = html.contains(other = "50.0"), message = "shows the 50% rate")
        assertTrue(
            actual = html.contains(other = "pending on-device", ignoreCase = true),
            message = "marks android/ios/web as pending",
        )
    }

    /**
     * The real acceptance gate: reads the project's `expected.toml`, asserts the
     * overall in-scope pass-rate clears 80% on the JVM surface, and writes the HTML
     * report to `build/reports/vektor/acceptance-report.html`.
     */
    @Test
    fun `acceptance - JVM pass-rate clears 80 percent and report is written`() {
        val manifest = loadManifest(path = Path.of("test-resources/expected.toml"))
        val report = acceptanceReport(entries = manifest.entries)

        val outPath: Path = Path.of("build/reports/vektor/acceptance-report.html")
        Files.createDirectories(outPath.parent)
        Files.writeString(outPath, report.toHtml(surface = "jvm"))

        assertTrue(
            actual = report.totalInScope > 0,
            message = "expected a populated manifest; got ${report.totalInScope} in-scope entries",
        )
        assertTrue(
            actual = report.overallRate >= 0.80,
            message =
                "acceptance bar: in-scope pass-rate ${"%.1f".format(report.overallPercent)}% < 80% " +
                    "(${report.totalPassed}/${report.totalInScope}); report at $outPath",
        )
    }
}
