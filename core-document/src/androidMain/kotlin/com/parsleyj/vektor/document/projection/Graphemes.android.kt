package com.parsleyj.vektor.document.projection

import android.icu.text.BreakIterator
import com.parsleyj.vektor.document.InternalVektorApi
import java.util.Locale

/** By the ICU rules of the system. */
@InternalVektorApi
public actual fun graphemes(text: String): List<String> {
    val iterator: BreakIterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(text)
    return buildList {
        var start: Int = iterator.first()
        var end: Int = iterator.next()
        while (end != BreakIterator.DONE) {
            add(element = text.substring(startIndex = start, endIndex = end))
            start = end
            end = iterator.next()
        }
    }
}
