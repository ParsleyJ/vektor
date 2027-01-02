package com.parsleyj.vektor.document.projection

import com.parsleyj.vektor.document.InternalVektorApi

/** Split [text] at the platform's extended grapheme boundaries. */
@InternalVektorApi
public expect fun graphemes(text: String): List<String>
