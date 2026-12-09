package com.parsleyj.vektor.samples

private const val INDENT: String = "  "
private const val CLOSE_TAG_PREFIX: String = "</"
private const val DECLARATION_PREFIX: String = "<!"
private const val PROCESSING_PREFIX: String = "<?"
private const val SELF_CLOSING_SUFFIX: String = "/>"

private enum class TokenKind { OPEN, CLOSE, EMPTY, TEXT }

private class SvgToken(
    val kind: TokenKind,
    val raw: String,
)

/**
 * Re-indents one-line SVG text from the writer, one element per line, two spaces per level.
 *
 * Pure text work, safe because the writer escapes `<` and `>` in text and attribute values, so
 * every raw `<` starts a tag. An element with non-blank text as a direct child (such as `<text>`)
 * is emitted verbatim on one line, so its character data is never altered. Blank text between
 * tags is formatting and is dropped, which makes the function idempotent.
 */
internal fun prettyPrintSvg(svg: String): String {
    val tokens = tokenizeSvg(svg)
    val out = StringBuilder()
    var depth = 0
    var index = 0
    while (index < tokens.size) {
        val token = tokens[index]
        val closing = verbatimEnd(tokens, index)
        if (closing != null) {
            appendLine(out, depth, tokens.subList(index, closing + 1).joinToString(separator = "") { it.raw })
            index = closing + 1
            continue
        }
        when (token.kind) {
            TokenKind.OPEN -> {
                appendLine(out, depth, token.raw)
                depth++
            }

            TokenKind.CLOSE -> {
                depth--
                appendLine(out, depth, token.raw)
            }

            TokenKind.EMPTY -> {
                appendLine(out, depth, token.raw)
            }

            TokenKind.TEXT -> {
                if (token.raw.isNotBlank()) {
                    appendLine(out, depth, token.raw)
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
        val start = svg.indexOf('<', pos)
        if (start < 0) {
            tokens += SvgToken(TokenKind.TEXT, svg.substring(pos))
            break
        }
        if (start > pos) {
            tokens += SvgToken(TokenKind.TEXT, svg.substring(pos, start))
        }
        val end = tagEnd(svg, start)
        val raw = svg.substring(start, end + 1)
        tokens += SvgToken(tagKind(raw), raw)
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

private fun tagKind(raw: String): TokenKind =
    when {
        raw.startsWith(CLOSE_TAG_PREFIX) -> {
            TokenKind.CLOSE
        }

        raw.startsWith(DECLARATION_PREFIX) || raw.startsWith(PROCESSING_PREFIX) || raw.endsWith(SELF_CLOSING_SUFFIX) -> {
            TokenKind.EMPTY
        }

        else -> {
            TokenKind.OPEN
        }
    }

/**
 * The index of the close tag matching the open tag at [openIndex] when it has non-blank text as
 * a direct child, or null when its children are all markup and it can be indented.
 */
private fun verbatimEnd(
    tokens: List<SvgToken>,
    openIndex: Int,
): Int? {
    if (tokens[openIndex].kind != TokenKind.OPEN) {
        return null
    }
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
            return closeIfText(index, hasText)
        }
    }
    return closeIfText(tokens.lastIndex, hasText)
}

private fun closeIfText(
    closeIndex: Int,
    hasText: Boolean,
): Int? {
    if (!hasText) {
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
    repeat(depth) { out.append(INDENT) }
    out.append(text)
}
