package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.enableBackgroundProp

private const val NEW_KEYWORD: String = "new"

/**
 * `enable-background`: `new` or `new x y w h` as a presentation attribute;
 * [EnableBackground.Accumulate] (the initial value) and unset write nothing.
 */
internal fun MutableList<XmlAttribute>.enableBackground(style: Style) {
    attr(name = enableBackgroundProp.cssName, value = style.enableBackground?.let(block = ::enableBackgroundValue))
}

private fun enableBackgroundValue(value: EnableBackground): String? =
    when (value) {
        EnableBackground.Accumulate -> {
            null
        }

        is EnableBackground.New -> {
            val region = value.region
            if (region == null) {
                NEW_KEYWORD
            } else {
                listOf(
                    NEW_KEYWORD,
                    num(v = region.x),
                    num(v = region.y),
                    num(v = region.width),
                    num(v = region.height),
                ).joinToString(separator = " ")
            }
        }
    }
