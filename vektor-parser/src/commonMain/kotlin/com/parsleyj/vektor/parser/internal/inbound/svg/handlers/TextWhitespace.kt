package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.Display
import kotlinx.collections.immutable.toPersistentList

private const val COLLAPSED_SPACE = " "

private const val XML_WHITESPACE = " \t\n\r"

/**
 * The default white space of SVG for one `<text>`: the character data of all
 * its runs collapses as if it were one string, so a space belongs to the run
 * where it comes first and none stands at the start ([withoutLastSpace] takes
 * the one at the end). A line break is a space too, as in browsers, where
 * SVG 1.1 §10.15 removes it and would join the words of two lines.
 * `xml:space="preserve"` is not modeled (documented best-effort).
 */
internal class WhitespaceCollapser {
    /** A space here would be the first of the text or follow another one. */
    private var isAfterSpace = true

    internal fun collapse(raw: String): String =
        buildString {
            for (char in raw) {
                val isSpace = char in XML_WHITESPACE
                if (!isSpace) {
                    append(char)
                } else if (!isAfterSpace) {
                    append(COLLAPSED_SPACE)
                }
                isAfterSpace = isSpace
            }
        }

    /** [reference] stands here. Its characters are known only when the text is drawn, but a hidden one has none. */
    internal fun add(reference: SvgTextRun.Tref) {
        isAfterSpace = isAfterSpace && reference.style.display == Display.None
    }
}

/** The collapsed [runs] of a text without a space at the end, or `null` when they draw no character. */
internal fun withoutLastSpace(runs: List<SvgTextRun>): List<SvgTextRun>? {
    for (i in runs.indices.reversed()) {
        val ending = endingWithoutSpace(runs[i])
        if (ending != null) {
            return runs.subList(0, i) + ending + runs.subList(i + 1, runs.size)
        }
    }
    return null
}

private fun endingWithoutSpace(run: SvgTextRun): List<SvgTextRun>? =
    when (run) {
        is SvgTextRun.Text -> {
            val content = run.content.removeSuffix(COLLAPSED_SPACE)
            if (content.isEmpty()) {
                emptyList()
            } else {
                listOf(SvgTextRun.Text(content))
            }
        }

        is SvgTextRun.Tspan -> {
            if (run.style.display == Display.None) {
                null
            } else {
                withoutLastSpace(run.runs)?.let { listOf(run.copy(runs = it.toPersistentList())) }
            }
        }

        is SvgTextRun.TextPath -> {
            if (run.style.display == Display.None) {
                null
            } else {
                withoutLastSpace(run.runs)?.let { listOf(run.copy(runs = it.toPersistentList())) }
            }
        }

        is SvgTextRun.Tref -> {
            if (run.style.display == Display.None) {
                null
            } else {
                listOf(run)
            }
        }
    }
