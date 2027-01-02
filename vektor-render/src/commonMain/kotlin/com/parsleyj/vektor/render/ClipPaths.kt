package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.render.internal.outbound.PathTranslator

/**
 * The clip region of this definition as a Compose [Path], in the local space of the
 * clipped element: the union of its children's fill regions intersected with its chained
 * clip. A fresh [Path] on every call, safe to mutate.
 */
public fun ClipDefinition.toPath(): Path = PathTranslator().buildClipRegion(definition = this)
