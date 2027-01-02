package com.parsleyj.vektor.feature.rasterize.outbound.render

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable

/** The result of preparing a document for drawing. */
public class PreparedData(
    public val viewBox: Rect?,
    public val tree: List<Renderable>,
    public val resolved: SvgDocument,
    public val dependsOnFontResolver: Boolean,
)
