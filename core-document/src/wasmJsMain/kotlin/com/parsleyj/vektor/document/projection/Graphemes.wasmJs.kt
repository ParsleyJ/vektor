package com.parsleyj.vektor.document.projection

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.projection.internal.outbound.SPLIT_GRAPHEMES_JS
import kotlin.js.JsArray
import kotlin.js.JsString
import kotlin.js.toJsString
import kotlin.js.toList

@JsFun(SPLIT_GRAPHEMES_JS)
private external fun splitGraphemes(text: JsString): JsArray<JsString>

/** By `Intl.Segmenter`, or by code points where the browser has none. */
@InternalVektorApi
public actual fun graphemes(text: String): List<String> =
    splitGraphemes(text.toJsString()).toList().map { it.toString() }
