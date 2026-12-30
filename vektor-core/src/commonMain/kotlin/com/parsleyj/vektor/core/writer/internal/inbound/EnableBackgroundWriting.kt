package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.enableBackgroundProp

private const val NEW_KEYWORD: String = "new"

/**
 * `enable-background`: `new` or `new x y w h` as a presentation attribute;
 * [EnableBackground.Accumulate] (the initial value) and unset write nothing.
 */
internal fun MutableList<XmlAttribute>.enableBackground(style: Style) {
    attr(enableBackgroundProp.cssName, style.enableBackground?.let(::enableBackgroundValue))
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
                listOf(NEW_KEYWORD, num(region.x), num(region.y), num(region.width), num(region.height)).joinToString(" ")
            }
        }
    }
