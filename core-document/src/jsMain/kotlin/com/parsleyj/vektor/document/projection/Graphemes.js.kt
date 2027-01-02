package com.parsleyj.vektor.document.projection

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.projection.internal.outbound.SPLIT_GRAPHEMES_JS

@JsFun(SPLIT_GRAPHEMES_JS)
private external fun splitGraphemes(text: String): Array<String>

/** By `Intl.Segmenter`, or by code points where the browser has none. */
@InternalVektorApi
public actual fun graphemes(text: String): List<String> = splitGraphemes(text).asList()
