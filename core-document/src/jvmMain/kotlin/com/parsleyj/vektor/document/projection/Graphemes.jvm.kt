package com.parsleyj.vektor.document.projection

import com.parsleyj.vektor.document.InternalVektorApi

private const val EXTENDED_GRAPHEME = "\\X"
private val graphemePattern = Regex(pattern = EXTENDED_GRAPHEME)

/** By `\X` of the regular expressions of the JVM. */
@InternalVektorApi
public actual fun graphemes(text: String): List<String> =
    graphemePattern.findAll(input = text).map { it.value }.toList()
