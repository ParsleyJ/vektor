package com.parsleyj.vektor.document.projection

import com.parsleyj.vektor.document.InternalVektorApi
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.rangeOfComposedCharacterSequenceAtIndex

/** By the composed character sequences of Foundation. */
@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
@InternalVektorApi
public actual fun graphemes(text: String): List<String> {
    val string = NSString.create(string = text)
    return buildList {
        var start = 0
        while (start < text.length) {
            val end =
                string
                    .rangeOfComposedCharacterSequenceAtIndex(
                        start.toULong(),
                    ).useContents { (location + length).toInt() }
            add(text.substring(start, end))
            start = end
        }
    }
}
