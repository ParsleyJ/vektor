package com.parsleyj.vektor.render.suite

import java.util.Locale

/**
 * One feature's slice of the [AcceptanceReport]: how many in-scope fixtures are
 * graduated to passing ([passed]) out of the total in-scope ([inScope]) for that
 * feature (the top-level directory of the fixture paths, e.g. `shapes`, `text`).
 *
 * @property feature the feature name (top-level fixture directory).
 * @property passed in-scope fixtures graduated to [EntryPolicy.Pass].
 * @property inScope in-scope fixtures (Pass + Fail; Skip excluded).
 */
data class FeatureTally(
    val feature: String,
    val passed: Int,
    val inScope: Int,
) {
    /** Pass-rate in `[0, 1]`; `0` when nothing is in scope. */
    val rate: Double get() =
        if (inScope == 0) {
            0.0
        } else {
            passed.toDouble() / inScope
        }

    /** [rate] expressed as a percentage. */
    val percent: Double get() = rate * 100.0
}

/**
 * The resvg acceptance tally: per-feature pass counts plus the count of
 * out-of-scope ([EntryPolicy.Skip]) entries. Produced by [acceptanceReport] and
 * rendered to HTML by [toHtml].
 *
 * @property perFeature per-feature tallies, sorted by feature name.
 * @property skipped number of out-of-scope (skipped) entries.
 */
data class AcceptanceReport(
    val perFeature: List<FeatureTally>,
    val skipped: Int,
) {
    /** Total in-scope fixtures graduated to passing, across all features. */
    val totalPassed: Int get() = perFeature.sumOf { it.passed }

    /** Total in-scope fixtures, across all features. */
    val totalInScope: Int get() = perFeature.sumOf { it.inScope }

    /** Overall pass-rate in `[0, 1]`; `0` when nothing is in scope. */
    val overallRate: Double get() =
        if (totalInScope == 0) {
            0.0
        } else {
            totalPassed.toDouble() / totalInScope
        }

    /** [overallRate] expressed as a percentage. */
    val overallPercent: Double get() = overallRate * 100.0
}

/** Mutable per-feature counter used while aggregating a manifest. */
private class FeatureAccumulator {
    var passed = 0
    var inScope = 0
}

/**
 * Tally a parsed `expected.toml` ([entries], see [Manifest.entries]) into an
 * [AcceptanceReport]. Each entry is classified by its [EntryPolicy]:
 * [EntryPolicy.Pass] counts toward both `passed` and `inScope`, [EntryPolicy.Fail]
 * toward `inScope` only, and [EntryPolicy.Skip] toward `skipped`. Fixtures are
 * grouped by feature (the top-level path segment).
 */
fun acceptanceReport(entries: Map<String, EntryPolicy>): AcceptanceReport {
    val byFeature = sortedMapOf<String, FeatureAccumulator>()
    var skipped = 0
    for (entry in entries.entries) {
        val path = entry.key
        val policy = entry.value
        when (policy) {
            is EntryPolicy.Skip -> {
                skipped++
            }

            is EntryPolicy.Pass -> {
                val acc = byFeature.getOrPut(key = featureOf(path = path)) { FeatureAccumulator() }
                acc.passed++
                acc.inScope++
            }

            is EntryPolicy.Fail -> {
                val acc = byFeature.getOrPut(key = featureOf(path = path)) { FeatureAccumulator() }
                acc.inScope++
            }
        }
    }
    return AcceptanceReport(
        perFeature =
            byFeature.map { entry ->
                FeatureTally(feature = entry.key, passed = entry.value.passed, inScope = entry.value.inScope)
            },
        skipped = skipped,
    )
}

private fun featureOf(path: String): String = path.substringBefore(delimiter = '/')

private fun pct(value: Double): String = String.format(locale = Locale.ROOT, format = "%.1f", value)

/**
 * Render this report as a self-contained HTML page for the given [surface]
 * (e.g. `jvm`). Shows a per-feature table with pass/in-scope counts and rates,
 * an overall row, and a note that Android/iOS/Web are pending on-device runs.
 */
fun AcceptanceReport.toHtml(surface: String): String =
    buildString {
        appendLine(value = "<!DOCTYPE html>")
        appendLine(value = "<html lang=\"en\">")
        appendLine(value = "<head>")
        appendLine(value = "<meta charset=\"utf-8\">")
        appendLine(value = "<title>VeKTor resvg acceptance — $surface</title>")
        appendLine(
            value =
                "<style>" +
                    "body{font-family:system-ui,sans-serif;margin:2rem;color:#222}" +
                    "table{border-collapse:collapse;margin:1rem 0}" +
                    "th,td{border:1px solid #ccc;padding:.35rem .75rem;text-align:right}" +
                    "th:first-child,td:first-child{text-align:left}" +
                    "tfoot td,tfoot th{font-weight:700;border-top:2px solid #333}" +
                    ".ok{color:#1a7f37}.bad{color:#cf222e}" +
                    "</style>",
        )
        appendLine(value = "</head>")
        appendLine(value = "<body>")
        appendLine(value = "<h1>VeKTor resvg acceptance</h1>")
        val cls =
            if (overallRate >= 0.80) {
                "ok"
            } else {
                "bad"
            }
        appendLine(
            value =
                "<p>Surface: <strong>$surface</strong> &middot; bar: in-scope pass-rate &ge; 80% &middot; " +
                    "result: <strong class=\"$cls\">${pct(value = overallPercent)}%</strong> " +
                    "($totalPassed/$totalInScope)</p>",
        )
        appendLine(value = "<table>")
        appendLine(value = "<thead><tr><th>Feature</th><th>Passed</th><th>In scope</th><th>Rate</th></tr></thead>")
        appendLine(value = "<tbody>")
        for (f in perFeature) {
            appendLine(
                value =
                    "<tr><td>${f.feature}</td><td>${f.passed}</td><td>${f.inScope}</td>" +
                        "<td>${pct(value = f.percent)}%</td></tr>",
            )
        }
        appendLine(value = "</tbody>")
        appendLine(
            value =
                "<tfoot><tr><th>Overall</th><td>$totalPassed</td><td>$totalInScope</td>" +
                    "<td>${pct(value = overallPercent)}%</td></tr></tfoot>",
        )
        appendLine(value = "</table>")
        appendLine(value = "<p>Out-of-scope (skipped) entries: $skipped</p>")
        appendLine(
            value =
                "<p><em>Desktop and headless JVM share this renderer. Surfaces " +
                    "<strong>android</strong>, <strong>ios</strong> and <strong>web</strong> are " +
                    "<strong>pending on-device</strong> runs.</em></p>",
        )
        appendLine(value = "</body>")
        appendLine(value = "</html>")
    }
