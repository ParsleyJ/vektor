package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.infra.draw.assembly.FontLookup

/** Adapts the Compose-side [FontResolver] to the drawing module's [FontLookup]. */
@InternalVektorApi
public fun FontResolver.asFontLookup(): FontLookup =
    FontLookup { family, weight, style -> resolve(family = family, weight = weight, style = style) }
