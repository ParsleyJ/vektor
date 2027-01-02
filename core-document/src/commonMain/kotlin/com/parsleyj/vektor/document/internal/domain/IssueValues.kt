package com.parsleyj.vektor.document.internal.domain
import com.parsleyj.vektor.document.InternalVektorApi

private const val PREVIEW_LIMIT = 60

/** How much of a value is read: the preview, and room for a media type that starts inside it. */
private const val HEAD_LIMIT = 120
private const val MISSING_TYPE = "(no media type)"
private const val LENGTH_UNIT = "characters"

/** The start of a data URI: its scheme in any case, then its media type as group 1, empty when there is none. */
private const val DATA_URI_PATTERN = """\bdata:\s*([a-z-]+/[a-z0-9.+_-]*)?"""
private val DATA_URI: Regex = Regex(pattern = DATA_URI_PATTERN, option = RegexOption.IGNORE_CASE)

/**
 * This text of the file as a message may quote it: whole up to 60 characters, else its start and its length.
 * Of a data URI, which can sit inside a longer text, only the media type shows: the rest is the user's data.
 * A scheme written with CSS escapes (`dat\61:`) is not recognised: such a text is only cut.
 */
@InternalVektorApi
public fun String.issueValue(): String {
    val dataUri = DATA_URI.find(input = take(n = HEAD_LIMIT))
    if (dataUri == null && length <= PREVIEW_LIMIT) {
        return this
    }
    val preview =
        if (dataUri == null) {
            this
        } else {
            take(n = dataUri.range.first).trimStart() + DATA_URI_SCHEME +
                dataUri.groupValues[1].ifEmpty { MISSING_TYPE }
        }
    return "${preview.cut()} ($length $LENGTH_UNIT)"
}

/** This text, or its first 60 characters and an ellipsis when it is longer; never half of a surrogate pair. */
private fun String.cut(): String =
    when {
        length <= PREVIEW_LIMIT -> this
        this[PREVIEW_LIMIT - 1].isHighSurrogate() -> take(n = PREVIEW_LIMIT - 1) + '…'
        else -> take(n = PREVIEW_LIMIT) + '…'
    }
