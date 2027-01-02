package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Display
import kotlinx.collections.immutable.toPersistentList

private const val COLLAPSED_SPACE = " "

private const val XML_WHITESPACE = " \t\n\r"

/**
 * The white space of SVG for one `<text>`: the character data of all
 * its runs collapses as if it were one string, so a space belongs to the run
 * where it comes first and none stands at the start or at the end
 * ([withoutLastSpace]). A line break is a space too, as in browsers, where
 * SVG 1.1 §10.15 removes it and would join the words of two lines.
 *
 * Under `xml:space="preserve"` each space stays. A space outside, next to one of those, stays as well, as in CSS.
 */
internal class WhitespaceCollapser {
    /** A space here would be the first of the text or follow another one that collapses. */
    private var isAfterSpace = true

    /** The characters of [raw] that are drawn; all of them when it [keepsSpaces]. */
    internal fun collapse(
        raw: String,
        keepsSpaces: Boolean,
    ): String =
        buildString {
            for (char in raw) {
                val isSpace = char in XML_WHITESPACE
                if (!isSpace) {
                    append(char)
                } else if (keepsSpaces || !isAfterSpace) {
                    append(COLLAPSED_SPACE)
                }
                isAfterSpace = isSpace && !keepsSpaces
            }
        }

    /** All [runs] of the text without a space at the end. */
    internal fun withoutLastSpace(runs: List<SvgTextRun>): List<SvgTextRun> =
        if (isAfterSpace) {
            runsWithoutLastSpace(runs = runs) ?: runs
        } else {
            runs
        }

    /** [reference] stands here. Its characters are known only when the text is drawn, but a hidden one has none. */
    internal fun add(reference: SvgTextRun.Tref) {
        isAfterSpace = isAfterSpace && reference.style.display == Display.None
    }
}

/** The collapsed [runs] of a text without a space at the end, or `null` when they draw no character. */
private fun runsWithoutLastSpace(runs: List<SvgTextRun>): List<SvgTextRun>? {
    for (i in runs.indices.reversed()) {
        val ending = endingWithoutSpace(run = runs[i])
        if (ending != null) {
            return runs.subList(fromIndex = 0, toIndex = i) + ending +
                runs.subList(fromIndex = i + 1, toIndex = runs.size)
        }
    }
    return null
}

private fun endingWithoutSpace(run: SvgTextRun): List<SvgTextRun>? =
    when (run) {
        is SvgTextRun.Text -> {
            val content = run.content.removeSuffix(suffix = COLLAPSED_SPACE)
            if (content.isEmpty()) {
                emptyList()
            } else {
                listOf(element = SvgTextRun.Text(content = content))
            }
        }

        is SvgTextRun.Tspan -> {
            if (run.style.display == Display.None) {
                null
            } else {
                runsWithoutLastSpace(runs = run.runs)?.let { listOf(element = run.copy(runs = it.toPersistentList())) }
            }
        }

        is SvgTextRun.TextPath -> {
            if (run.style.display == Display.None) {
                null
            } else {
                runsWithoutLastSpace(runs = run.runs)?.let { listOf(element = run.copy(runs = it.toPersistentList())) }
            }
        }

        is SvgTextRun.Tref -> {
            if (run.style.display == Display.None) {
                null
            } else {
                listOf(element = run)
            }
        }
    }
