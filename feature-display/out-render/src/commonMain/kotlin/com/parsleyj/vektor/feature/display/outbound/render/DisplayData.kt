package com.parsleyj.vektor.feature.display.outbound.render

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable

/**
 * The result of preparing a document for drawing.
 *
 * @property viewBox the resolved root's viewBox.
 * @property tree the viewBox-space projection output.
 * @property resolved the document after its pictures were loaded.
 * @property dependsOnFontResolver whether the tree depends on the caller's font resolver.
 */
public class DisplayPrepared(
    public val viewBox: Rect?,
    public val tree: List<Renderable>,
    public val resolved: SvgDocument,
    public val dependsOnFontResolver: Boolean,
)

/**
 * The result of parsing SVG markup for display.
 *
 * @property doc the parsed document.
 * @property issues every issue raised during parsing.
 */
public class DisplayParseResult(
    public val doc: SvgDocument,
    public val issues: List<SvgIssue>,
)
