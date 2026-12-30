package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.InternalVektorApi

/** Split [text] at the platform's extended grapheme boundaries. */
@InternalVektorApi
public expect fun graphemes(text: String): List<String>
