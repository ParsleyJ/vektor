package com.parsleyj.vektor.parser.internal.inbound.svg

private const val PREVIEW_LIMIT = 60

/** How much of a value is read: the preview, and room for a media type that starts inside it. */
private const val HEAD_LIMIT = 120
private const val DATA_SCHEME = "data:"
private const val MISSING_TYPE = "(no media type)"
private const val LENGTH_UNIT = "characters"

/** The start of a data URI: its scheme in any case, then its media type as group 1, empty when there is none. */
private const val DATA_URI_PATTERN = """\bdata:\s*([a-z-]+/[a-z0-9.+_-]*)?"""
private val DATA_URI: Regex = Regex(DATA_URI_PATTERN, RegexOption.IGNORE_CASE)

/**
 * This text of the file as a message may quote it: whole up to 60 characters, else its start and its length.
 * Of a data URI, which can sit inside a longer text, only the media type shows: the rest is the user's data.
 * A scheme written with CSS escapes (`dat\61:`) is not recognised: such a text is only cut.
 */
internal fun String.issueValue(): String {
    val dataUri = DATA_URI.find(take(HEAD_LIMIT))
    if (dataUri == null && length <= PREVIEW_LIMIT) {
        return this
    }
    val preview =
        if (dataUri == null) {
            this
        } else {
            take(dataUri.range.first).trimStart() + DATA_SCHEME + dataUri.groupValues[1].ifEmpty { MISSING_TYPE }
        }
    return "${preview.cut()} ($length $LENGTH_UNIT)"
}

/** This text, or its first 60 characters and an ellipsis when it is longer; never half of a surrogate pair. */
private fun String.cut(): String =
    when {
        length <= PREVIEW_LIMIT -> this
        this[PREVIEW_LIMIT - 1].isHighSurrogate() -> take(PREVIEW_LIMIT - 1) + '…'
        else -> take(PREVIEW_LIMIT) + '…'
    }

/** An element name as a message may quote it. A `data:` in it is a namespace prefix, so only its length counts. */
internal fun String.issueName(): String =
    if (length <= PREVIEW_LIMIT) {
        this
    } else {
        "${cut()} ($length $LENGTH_UNIT)"
    }

private const val ELEMENT_FEATURE_PREFIX = "element:"

/** The stable feature name of an unsupported element of this name. A long name is cut here too. */
internal fun String.elementFeature(): String = ELEMENT_FEATURE_PREFIX + cut()

private const val AFTER_DATA_URI = "(text after a data URI)"

/** Whether a data URI can start in this style text: a plain search, because it runs over every good style too. */
internal fun String.holdsDataUri(): Boolean = contains(DATA_SCHEME, ignoreCase = true)

/**
 * Where the first data URI of this style text starts, or its length when there is none. A splitter that
 * cuts at `;` can leave payload in every piece that starts after this index.
 */
internal fun String.dataUriStart(): Int {
    val start = indexOf(DATA_SCHEME, ignoreCase = true)
    return if (start < 0) {
        length
    } else {
        start
    }
}

/**
 * Whether this declaration block of a style sheet ends inside a data URI: a brace in it means that
 * its closing one was found in a value, such as an embedded SVG.
 */
internal fun String.endsInDataUri(): Boolean = '{' in this && holdsDataUri()

/** [issueValue] of a [piece] of a style text, or nothing of it when it [followsDataUri] and so can be payload. */
internal fun issueFragment(
    piece: String,
    followsDataUri: Boolean,
): String =
    if (followsDataUri) {
        AFTER_DATA_URI
    } else {
        piece.issueValue()
    }
