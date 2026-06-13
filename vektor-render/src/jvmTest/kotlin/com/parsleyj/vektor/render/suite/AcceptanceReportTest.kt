package com.parsleyj.vektor.render.suite

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Contracts for the v1 resvg acceptance report ([acceptanceReport]) and the
 * ≥ 80% in-scope pass-rate gate (PRD §Testing Decisions, user story 50).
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
                mapOf(
                    "shapes/circle/a.svg" to EntryPolicy.Pass(score = 95f),
                    "shapes/rect/b.svg" to EntryPolicy.Pass(score = 90f),
                    "shapes/ellipse/c.svg" to EntryPolicy.Fail(),
                    "text/simple/d.svg" to EntryPolicy.Pass(score = 90f),
                    "text/tspan/e.svg" to EntryPolicy.Skip,
                ),
            )

        val shapes = report.perFeature.single { it.feature == "shapes" }
        assertEquals(2, shapes.passed, "shapes passed")
        assertEquals(3, shapes.inScope, "shapes in-scope (2 pass + 1 fail)")

        val text = report.perFeature.single { it.feature == "text" }
        assertEquals(1, text.passed, "text passed")
        assertEquals(1, text.inScope, "text in-scope (skip excluded)")
    }

    @Test
    fun `overall rate excludes skips and sums across features`() {
        val report =
            acceptanceReport(
                mapOf(
                    "shapes/a.svg" to EntryPolicy.Pass(score = 95f),
                    "shapes/b.svg" to EntryPolicy.Fail(),
                    "structure/c.svg" to EntryPolicy.Pass(score = 90f),
                    "structure/d.svg" to EntryPolicy.Skip,
                ),
            )

        assertEquals(2, report.totalPassed)
        assertEquals(3, report.totalInScope)
        assertEquals(1, report.skipped)
        assertEquals(2.0 / 3.0, report.overallRate, 1e-9)
    }

    @Test
    fun `features are sorted and empty input is an empty report`() {
        val empty = acceptanceReport(emptyMap())
        assertEquals(0, empty.totalInScope)
        assertEquals(0.0, empty.overallRate, 1e-9)

        val report =
            acceptanceReport(
                mapOf(
                    "text/a.svg" to EntryPolicy.Pass(score = 90f),
                    "shapes/b.svg" to EntryPolicy.Pass(score = 90f),
                ),
            )
        assertEquals(listOf("shapes", "text"), report.perFeature.map { it.feature })
    }

    @Test
    fun `html report names the surface, every feature, and the overall percentage`() {
        val report =
            acceptanceReport(
                mapOf(
                    "shapes/a.svg" to EntryPolicy.Pass(score = 95f),
                    "shapes/b.svg" to EntryPolicy.Fail(),
                ),
            )
        val html = report.toHtml(surface = "jvm")

        assertTrue(html.contains("<html"), "is an HTML document")
        assertTrue(html.contains("jvm"), "names the surface")
        assertTrue(html.contains("shapes"), "lists the feature")
        assertTrue(html.contains("50.0"), "shows the 50% rate")
        assertTrue(
            html.contains("pending on-device", ignoreCase = true),
            "marks android/ios/web as pending",
        )
    }

    /**
     * The real v1 acceptance gate: reads the project's `expected.toml`, asserts the
     * overall in-scope pass-rate clears 80% on the JVM surface, and writes the HTML
     * report to `build/reports/vektor/v1-acceptance-report.html`.
     */
    @Test
    fun `v1 acceptance - JVM pass-rate clears 80 percent and report is written`() {
        val manifest = loadManifest(Path.of("test-resources/expected.toml"))
        val report = acceptanceReport(manifest.entries)

        val outPath = Path.of("build/reports/vektor/v1-acceptance-report.html")
        Files.createDirectories(outPath.parent)
        Files.writeString(outPath, report.toHtml(surface = "jvm"))

        assertTrue(
            report.totalInScope > 0,
            "expected a populated manifest; got ${report.totalInScope} in-scope entries",
        )
        assertTrue(
            report.overallRate >= 0.80,
            "v1 acceptance bar: in-scope pass-rate ${"%.1f".format(report.overallPercent)}% < 80% " +
                "(${report.totalPassed}/${report.totalInScope}); report at $outPath",
        )
    }
}
