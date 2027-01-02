package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import androidx.compose.ui.geometry.Size
import com.parsleyj.vektor.document.geometry.Rect

/**
 * Maps a document's viewBox extent to a Compose [Size]: returns the viewBox
 * width × height, or [Size.Unspecified] when [viewBox] is `null` (signals
 * Compose to size the painter entirely from layout constraints).
 */
@InternalVektorApi
public fun intrinsicSizeOf(viewBox: Rect?): Size =
    viewBox?.let { Size(width = it.width, height = it.height) } ?: Size.Unspecified
