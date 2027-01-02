package com.parsleyj.vektor.document.internal.domain
import com.parsleyj.vektor.document.InternalVektorApi

/** Prefix of a same-document reference such as `#id`. */
@InternalVektorApi
public const val FRAGMENT_PREFIX: String = "#"

/** Prefix of an href that carries its bytes in its own text. */
@InternalVektorApi
public const val DATA_URI_SCHEME: String = "data:"

/** CSS keyword for the computed `color` property. */
@InternalVektorApi
public const val CURRENT_COLOR_KEYWORD: String = "currentColor"

@InternalVektorApi
public const val HEX_COLOR_PREFIX: String = "#"
@InternalVektorApi
public const val RGB_FUNCTION_PREFIX: String = "rgb("
@InternalVektorApi
public const val RGBA_FUNCTION_PREFIX: String = "rgba("
