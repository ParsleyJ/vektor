package com.parsleyj.vektor.parser.internal.inbound.svg

private const val PREVIEW_LIMIT = 60

/** How much of a value is read: the preview, and room for a media type that starts inside it. */
private const val HEAD_LIMIT = 120
private const val DATA_SCHEME = "data:"
private const val MISSING_TYPE = "(no media type)"
private const val LENGTH_UNIT = "characters"
private const val COMMENT_OPEN = "/*"
private const val COMMENT_CLOSE = "*/"

/** The start of a data URI: its scheme in any case, then its media type as group 1, empty when there is none. */
private const val DATA_URI_PATTERN = """\bdata:\s*([a-z-]+/[a-z0-9.+_-]*)?"""
private val DATA_URI: Regex = Regex(pattern = DATA_URI_PATTERN, option = RegexOption.IGNORE_CASE)

/**
 * This text of the file as a message may quote it: whole up to 60 characters, else its start and its length.
 * Of a data URI, which can sit inside a longer text, only the media type shows: the rest is the user's data.
 * A scheme written with CSS escapes (`dat\61:`) is not recognised: such a text is only cut. A scheme split
 * by a comment (`da/*…*/ta:`) is looked through, so that the payload never reaches a message.
 */
internal fun String.issueValue(): String {
    val head = take(n = HEAD_LIMIT)
    val direct = DATA_URI.find(input = head)
    val searched =
        if (direct == null) {
            head.withoutCssComments()
        } else {
            head
        }
    val dataUri = direct ?: DATA_URI.find(input = searched)
    if (dataUri == null && length <= PREVIEW_LIMIT) {
        return this
    }
    val preview =
        if (dataUri == null) {
            this
        } else {
            searched.take(n = dataUri.range.first).trimStart() + DATA_SCHEME +
                dataUri.groupValues[1].ifEmpty { MISSING_TYPE }
        }
    return "${preview.cut()} ($length $LENGTH_UNIT)"
}

/** [this] without its CSS comments, so that a word a comment splits reads whole; quotes are not honoured. */
private fun String.withoutCssComments(): String {
    if (COMMENT_OPEN !in this) {
        return this
    }
    val out = StringBuilder(length)
    var copied = 0
    var pos = 0
    while (pos < length) {
        if (startsWith(prefix = COMMENT_OPEN, startIndex = pos)) {
            val close = indexOf(string = COMMENT_CLOSE, startIndex = pos + COMMENT_OPEN.length)
            val after =
                if (close < 0) {
                    length
                } else {
                    close + COMMENT_CLOSE.length
                }
            out.append(this, copied, pos)
            copied = after
            pos = after
        } else {
            pos++
        }
    }
    return out.append(this, copied, length).toString()
}

/** This text, or its first 60 characters and an ellipsis when it is longer; never half of a surrogate pair. */
private fun String.cut(): String =
    when {
        length <= PREVIEW_LIMIT -> this
        this[PREVIEW_LIMIT - 1].isHighSurrogate() -> take(n = PREVIEW_LIMIT - 1) + '…'
        else -> take(n = PREVIEW_LIMIT) + '…'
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
internal fun String.holdsDataUri(): Boolean = contains(other = DATA_SCHEME, ignoreCase = true)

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

/** The [detail] about an unreadable [value] as the end of a message; nothing when it can quote a data URI's payload. */
internal fun unreadableReason(
    value: String,
    detail: String?,
): String =
    if (detail == null || value.holdsDataUri()) {
        ""
    } else {
        " ($detail)"
    }
