package com.parsleyj.vektor.samples

private const val INDENT: String = "  "
private const val CLOSE_TAG_PREFIX: String = "</"
private const val DECLARATION_PREFIX: String = "<!"
private const val PROCESSING_PREFIX: String = "<?"
private const val SELF_CLOSING_SUFFIX: String = "/>"
private const val OPEN_TAG_PREFIX: String = "<"
private const val TAG_NAME_EXTRA_CHARS: String = ":_-."
private const val TAG_TEXT: String = "text"
private const val TAG_TSPAN: String = "tspan"
private const val TAG_TEXT_PATH: String = "textPath"
private const val TAG_TITLE: String = "title"
private const val TAG_DESC: String = "desc"
private val VERBATIM_TAG_NAMES: Set<String> = setOf(TAG_TEXT, TAG_TSPAN, TAG_TEXT_PATH, TAG_TITLE, TAG_DESC)

private enum class TokenKind { OPEN, CLOSE, EMPTY, TEXT }

private class SvgToken(
    val kind: TokenKind,
    val raw: String,
    val name: String,
)

/**
 * Re-indents one-line SVG text from the writer, one element per line, two spaces per level.
 *
 * Pure text work, safe because the writer escapes `<` and `>` in text and attribute values, so
 * every raw `<` starts a tag. Character-data elements (`text`, `tspan`, `textPath`, `title`, `desc`)
 * are emitted verbatim: the whole subtree on one line, whitespace-only runs included, so their
 * character data is never altered. An element with non-blank direct text is verbatim too. Blank
 * text between markup-only elements is formatting and is dropped, which makes the function idempotent.
 */
internal fun prettyPrintSvg(svg: String): String {
    val tokens = tokenizeSvg(svg = svg)
    val out = StringBuilder()
    var depth = 0
    var index = 0
    while (index < tokens.size) {
        val token = tokens[index]
        val closing = verbatimEnd(tokens = tokens, openIndex = index)
        if (closing != null) {
            appendLine(
                out = out,
                depth = depth,
                text =
                    tokens
                        .subList(
                            fromIndex = index,
                            toIndex = closing + 1,
                        ).joinToString(separator = "") {
                            it.raw
                        },
            )
            index = closing + 1
            continue
        }
        when (token.kind) {
            TokenKind.OPEN -> {
                appendLine(out = out, depth = depth, text = token.raw)
                depth++
            }

            TokenKind.CLOSE -> {
                depth--
                appendLine(out = out, depth = depth, text = token.raw)
            }

            TokenKind.EMPTY -> {
                appendLine(out = out, depth = depth, text = token.raw)
            }

            TokenKind.TEXT -> {
                if (token.raw.isNotBlank()) {
                    appendLine(out = out, depth = depth, text = token.raw)
                }
            }
        }
        index++
    }
    return out.toString()
}

private fun tokenizeSvg(svg: String): List<SvgToken> {
    val tokens = mutableListOf<SvgToken>()
    var pos = 0
    while (pos < svg.length) {
        val start = svg.indexOf(char = '<', startIndex = pos)
        if (start < 0) {
            tokens += SvgToken(kind = TokenKind.TEXT, raw = svg.substring(startIndex = pos), name = "")
            break
        }
        if (start > pos) {
            tokens +=
                SvgToken(kind = TokenKind.TEXT, raw = svg.substring(startIndex = pos, endIndex = start), name = "")
        }
        val end = tagEnd(svg = svg, start = start)
        val raw = svg.substring(startIndex = start, endIndex = end + 1)
        tokens += SvgToken(kind = tagKind(raw = raw), raw = raw, name = tagName(raw = raw))
        pos = end + 1
    }
    return tokens
}

/** Index of the `>` closing the tag that starts at [start], skipping quoted attribute values. */
private fun tagEnd(
    svg: String,
    start: Int,
): Int {
    var quote: Char? = null
    for (i in start + 1 until svg.length) {
        val c = svg[i]
        when {
            quote != null -> {
                if (c == quote) {
                    quote = null
                }
            }

            c == '"' || c == '\'' -> {
                quote = c
            }

            c == '>' -> {
                return i
            }
        }
    }
    return svg.lastIndex
}

/** The element name of a tag such as `<text x="1">` or `</tspan>`; empty for declarations. */
private fun tagName(raw: String): String =
    raw
        .removePrefix(prefix = CLOSE_TAG_PREFIX)
        .removePrefix(prefix = OPEN_TAG_PREFIX)
        .takeWhile { it.isLetterOrDigit() || it in TAG_NAME_EXTRA_CHARS }

private fun tagKind(raw: String): TokenKind =
    when {
        raw.startsWith(prefix = CLOSE_TAG_PREFIX) -> {
            TokenKind.CLOSE
        }

        raw.startsWith(prefix = DECLARATION_PREFIX) || raw.startsWith(prefix = PROCESSING_PREFIX) ||
            raw.endsWith(suffix = SELF_CLOSING_SUFFIX) -> {
            TokenKind.EMPTY
        }

        else -> {
            TokenKind.OPEN
        }
    }

/**
 * The index of the close tag matching the open tag at [openIndex] when that element is verbatim
 * (a character-data element by name, or one with non-blank direct text), or null when it can be
 * indented.
 */
private fun verbatimEnd(
    tokens: List<SvgToken>,
    openIndex: Int,
): Int? {
    val opening = tokens[openIndex]
    if (opening.kind != TokenKind.OPEN) {
        return null
    }
    val byName = opening.name in VERBATIM_TAG_NAMES
    var depth = 0
    var hasText = false
    for (index in openIndex until tokens.size) {
        val token = tokens[index]
        when (token.kind) {
            TokenKind.OPEN -> {
                depth++
            }

            TokenKind.CLOSE -> {
                depth--
            }

            TokenKind.EMPTY -> {
                Unit
            }

            TokenKind.TEXT -> {
                if (depth == 1 && token.raw.isNotBlank()) {
                    hasText = true
                }
            }
        }
        if (depth == 0) {
            return closeIfVerbatim(closeIndex = index, verbatim = byName || hasText)
        }
    }
    return closeIfVerbatim(closeIndex = tokens.lastIndex, verbatim = byName || hasText)
}

private fun closeIfVerbatim(
    closeIndex: Int,
    verbatim: Boolean,
): Int? {
    if (!verbatim) {
        return null
    }
    return closeIndex
}

private fun appendLine(
    out: StringBuilder,
    depth: Int,
    text: String,
) {
    if (out.isNotEmpty()) {
        out.append('\n')
    }
    repeat(times = depth) { out.append(INDENT) }
    out.append(text)
}
