package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.parser.MediaSituation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.toUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.issueFragment
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue
import kotlin.math.abs

private const val MEDIA_AT_RULE = "@media"
private const val NOT = "not"
private const val ONLY = "only"
private const val AND = "and"
private const val OR = "or"
private const val LAYER = "layer"
private const val ALL_MEDIA = "all"
private const val SCREEN = "screen"
private const val PRINT = "print"
private const val MEDIA_TYPE_PATTERN = "-?[a-z_][a-z0-9_-]*"
private const val WIDTH = "width"
private const val MIN_WIDTH = "min-width"
private const val MAX_WIDTH = "max-width"
private const val HEIGHT = "height"
private const val MIN_HEIGHT = "min-height"
private const val MAX_HEIGHT = "max-height"
private const val ORIENTATION = "orientation"
private const val PREFERS_COLOR_SCHEME = "prefers-color-scheme"
private const val PORTRAIT = "portrait"
private const val LANDSCAPE = "landscape"
private const val DARK = "dark"
private const val LIGHT = "light"
private const val QUERY_END = ","
private const val WORD_END = " \t\r\n\u000C("
private const val FEATURE_END = ")"
private const val NAME_END = ':'

/** How many terms the ` and not (…)` after a media type has. */
private const val NEGATION_SIZE = 3

/** How far apart two sizes in user units still count as equal, because converting a unit rounds. */
private const val SIZE_TOLERANCE = 0.01f

/** The words that a media type can't be; see [MEDIA_TYPE]. */
private val KEYWORDS: Set<String> = setOf(NOT, ONLY, AND, OR, LAYER)
private val MEDIA_TYPE: Regex = Regex(pattern = MEDIA_TYPE_PATTERN)

/**
 * Checks the media conditions of a style sheet against [situation], as Media Queries 4 says.
 *
 * An answer is `null` when it depends on something that isn't read here, or when the condition breaks the
 * grammar. The rules under such a condition don't apply, and [warn] gets a message about it.
 */
internal class MediaConditions(
    private val situation: MediaSituation,
    private val warn: (String) -> Unit,
) {
    /** Whether a `<style>` with this `media` [attribute] applies. */
    internal fun allowSheet(attribute: String): Boolean {
        // Read like the start of an `@media` rule, for the comments in it.
        val condition =
            CssScanner(
                raw = "$MEDIA_AT_RULE $attribute",
            ).readUntil(delimiters = "").drop(n = MEDIA_AT_RULE.length)
        val answer = answerToList(condition = condition)
        if (answer == null) {
            warn("could not check media=\"${attribute.issueValue()}\"; skipping the style sheet")
        }
        return answer == true
    }

    /**
     * Whether the rules in the block of an at-rule apply, which has [prelude] before its block: those of
     * `@media` when its condition is true, and those of every other at-rule.
     *
     * @param followsDataUri whether a data URI before it was cut, so that a message can't quote it.
     */
    internal fun allowBlock(
        prelude: String,
        followsDataUri: Boolean,
    ): Boolean {
        val isMedia = prelude.startsWith(prefix = MEDIA_AT_RULE, ignoreCase = true)
        val condition = prelude.drop(n = MEDIA_AT_RULE.length)
        if (!isMedia || condition.firstOrNull()?.let(block = ::canBeInName) == true) {
            return true
        }
        val answer = answerToList(condition = condition)
        if (answer == null) {
            warn(
                "could not check \"${issueFragment(
                    piece = prelude,
                    followsDataUri = followsDataUri,
                )}\"; skipping its rules",
            )
        }
        return answer == true
    }

    /** The answer to a list of queries: one that is true is enough, and an empty list is true. */
    private fun answerToList(condition: String): Boolean? {
        if (condition.isBlank()) {
            return true
        }
        val list = CssScanner(raw = condition.lowercase())
        var answer: Boolean? = false
        do {
            when (answerToQuery(terms = termsOf(query = list.readUntil(delimiters = QUERY_END)))) {
                true -> return true
                false -> Unit
                null -> answer = null
            }
        } while (list.readDelimiter() != null)
        return answer
    }

    private fun answerToQuery(terms: List<String>): Boolean? {
        if (!isQuery(terms = terms)) {
            return null
        }
        var answer: Boolean? = true
        // From the end, because `not` turns the answer to all that follows it.
        for (term in terms.asReversed()) {
            answer =
                when (term) {
                    NOT -> answer?.not()
                    ONLY, AND -> answer
                    else -> both(first = answerToTerm(term = term), second = answer)
                }
        }
        return answer
    }

    /** The answer to a media type, or to a feature with its opening parenthesis. */
    private fun answerToTerm(term: String): Boolean? =
        if (term.startsWith(char = '(')) {
            answerToFeature(
                name = term.substring(startIndex = 1).substringBefore(delimiter = NAME_END).trim(),
                value = term.substringAfter(delimiter = NAME_END, missingDelimiterValue = "").trim(),
            )
        } else {
            term == ALL_MEDIA ||
                matched(value = term, first = PRINT, second = SCREEN, isFirst = situation.isPrint) == true
        }

    private fun answerToFeature(
        name: String,
        value: String,
    ): Boolean? {
        val width = situation.width
        val height = situation.height
        return when (name) {
            WIDTH -> compared(size = width, value = value) { difference -> abs(x = difference) <= SIZE_TOLERANCE }

            MIN_WIDTH -> compared(size = width, value = value) { difference -> difference >= -SIZE_TOLERANCE }

            MAX_WIDTH -> compared(size = width, value = value) { difference -> difference <= SIZE_TOLERANCE }

            HEIGHT -> compared(size = height, value = value) { difference -> abs(x = difference) <= SIZE_TOLERANCE }

            MIN_HEIGHT -> compared(size = height, value = value) { difference -> difference >= -SIZE_TOLERANCE }

            MAX_HEIGHT -> compared(size = height, value = value) { difference -> difference <= SIZE_TOLERANCE }

            ORIENTATION ->
                width?.let {
                    height?.let {
                        matched(
                            value = value,
                            first = PORTRAIT,
                            second = LANDSCAPE,
                            isFirst =
                                height >= width,
                        )
                    }
                }

            PREFERS_COLOR_SCHEME -> matched(value = value, first = DARK, second = LIGHT, isFirst = situation.isDark)

            else -> null
        }
    }
}

/** The words of a media [query] and its texts in parentheses, each of these with the opening one only. */
private fun termsOf(query: String): List<String> {
    val scanner = CssScanner(raw = query)
    val terms = mutableListOf<String>()
    while (scanner.skipBlanks()) {
        val word = scanner.readUntil(delimiters = WORD_END)
        if (word.isEmpty()) {
            terms += "${scanner.readDelimiter()}${scanner.readUntil(delimiters = FEATURE_END)}"
            scanner.readDelimiter()
        } else if (scanner.peek() == '(') {
            // CSS reads `and(` as the start of a function, so it is no keyword.
            terms += "$word("
        } else {
            terms += word
        }
    }
    return terms
}

/** Whether [terms] are a query by the grammar, as far as it is read here: without `or` and nested parentheses. */
private fun isQuery(terms: List<String>): Boolean {
    val first = terms.firstOrNull() ?: return false
    val others = terms.drop(n = 1)
    return when {
        first.startsWith(char = '(') -> isChain(terms = others)
        first == NOT && others.size == 1 && others.first().startsWith(char = '(') -> true
        first == NOT || first == ONLY -> isTypedQuery(terms = others)
        else -> isTypedQuery(terms = terms)
    }
}

/** Whether [terms] are a media type and what can follow it: ` and (…)`, any number of times, or ` and not (…)` once. */
private fun isTypedQuery(terms: List<String>): Boolean {
    val type = terms.firstOrNull() ?: return false
    val others = terms.drop(n = 1)
    val isNegation =
        others.size == NEGATION_SIZE && others[0] == AND && others[1] == NOT && others[2].startsWith(char = '(')
    return MEDIA_TYPE.matches(input = type) && type !in KEYWORDS && (isNegation || isChain(terms = others))
}

private fun isChain(terms: List<String>): Boolean =
    terms.chunked(size = 2).all {
        it.first() == AND &&
            it.last().startsWith(char = '(')
    }

/** Whether both are true; unknown when that depends on one that is. */
private fun both(
    first: Boolean?,
    second: Boolean?,
): Boolean? =
    when {
        first == false || second == false -> false
        first == null || second == null -> null
        else -> true
    }

/** Whether [isMet] holds for a [size] minus the length [value]; `null` when one of them isn't known. */
private fun compared(
    size: Float?,
    value: String,
    isMet: (difference: Float) -> Boolean,
): Boolean? {
    val limit = mediaLength(value = value)
    return if (size == null || limit == null) {
        null
    } else {
        isMet(size - limit)
    }
}

/** Whether [value] is the one of two words that holds: [first] when [isFirst], else [second]; `null` for another word. */
private fun matched(
    value: String,
    first: String,
    second: String,
    isFirst: Boolean,
): Boolean? =
    when (value) {
        first -> isFirst
        second -> !isFirst
        else -> null
    }

/** The length [value] in user units. An `em` is one of the initial font size, whatever the file sets. */
private fun mediaLength(value: String): Float? {
    val length = parseSvgLength(raw = value) ?: return null
    return when (length.unit) {
        LengthUnit.USER -> {
            // CSS lets only a zero go without its unit.
            if (length.value == 0f) {
                0f
            } else {
                null
            }
        }

        LengthUnit.PX,
        LengthUnit.PT,
        LengthUnit.PC,
        LengthUnit.MM,
        LengthUnit.CM,
        LengthUnit.IN,
        LengthUnit.EM,
        -> {
            length.toUserUnits { DEFAULT_FONT_SIZE }
        }

        LengthUnit.EX,
        LengthUnit.PERCENT,
        -> {
            null
        }
    }
}

/**
 * This situation with the size of the drawing where the app gave none: the [width] and [height] of the root,
 * else those of its [viewBox], which also gives the aspect when the root has only one of the two.
 */
internal fun MediaSituation.withSizeOf(
    viewBox: Rect?,
    width: Float?,
    height: Float?,
): MediaSituation {
    val rootWidth = sizeOrNull(size = width)
    val rootHeight = sizeOrNull(size = height)
    val boxWidth = viewBox?.let { box -> rootHeight?.let { it * box.width / box.height } ?: box.width }
    val boxHeight = viewBox?.let { box -> rootWidth?.let { it * box.height / box.width } ?: box.height }
    return copy(
        width = this.width ?: rootWidth ?: sizeOrNull(size = boxWidth),
        height = this.height ?: rootHeight ?: sizeOrNull(size = boxHeight),
    )
}

private fun sizeOrNull(size: Float?): Float? =
    if (size == null || !size.isFinite() || size < 0f) {
        null
    } else {
        size
    }
