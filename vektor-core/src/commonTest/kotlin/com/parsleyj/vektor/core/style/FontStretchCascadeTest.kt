package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.FontStretch
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import kotlin.test.Test
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `font-stretch`.
 *
 * **Design notes:**
 *
 * `fontStretch` is NOT seeded in [Style.INITIAL] (the field defaults to `null`).
 * The cascade wire is `own.fontStretch ?: inherited.fontStretch`. At the resolved
 * boundary [ResolvedStyle.fontStretch] returns `style.fontStretch ?: FontStretch.Normal`
 * (the CSS initial value via [SvgInitialValues.FONT_STRETCH]).
 *
 * All three cascade shapes serve as regression guards over the wiring in
 * [CascadeStyle] and [ResolvedStyle], ensuring the plumbing stays connected.
 *
 * The parser side — populating `Style.fontStretch` from SVG source — is
 * covered by `FontStretchParseTest`.
 */
class FontStretchCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset fontStretch → FontStretch.Normal
    // ResolvedStyle defaults null → FontStretch.Normal
    // via SvgInitialValues.FONT_STRETCH. Regression guard.
    // =========================================================================

    @Test
    fun `unset font-stretch resolves to Normal at the resolved boundary`() {
        // ResolvedStyle.fontStretch = style.fontStretch ?: FontStretch.Normal.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertIs<FontStretch.Normal>(
            value = ResolvedStyle(style = child.style).fontStretch,
            message =
                "ResolvedStyle must default unset fontStretch to FontStretch.Normal; " +
                    "got ${ResolvedStyle(style = child.style).fontStretch}",
        )
    }

    // =========================================================================
    // Own value passes through ResolvedStyle unchanged.
    // ResolvedStyle.fontStretch = style.fontStretch ?: Normal.
    // Confirms the resolved accessor reads whatever the parser sets.
    // =========================================================================

    @Test
    fun `text element with own font-stretch Condensed passes through ResolvedStyle`() {
        // ResolvedStyle reads own value directly.
        // Build a Style directly, bypassing the parser.
        val style = Style(fontStretch = FontStretch.Condensed)
        assertIs<FontStretch.Condensed>(
            value = ResolvedStyle(style = style).fontStretch,
            message =
                "ResolvedStyle must return own fontStretch=Condensed unchanged; " +
                    "got ${ResolvedStyle(style = style).fontStretch}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's value through the cascade.
    // The cascade wire is own ?: inherited; see CascadeStyle.
    // =========================================================================

    @Test
    fun `unset text child inherits font-stretch ExtraCondensed from parent svg element`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fontStretch = FontStretch.ExtraCondensed)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertIs<FontStretch.ExtraCondensed>(
            value = child.style.fontStretch,
            message =
                "text must inherit fontStretch=ExtraCondensed from parent svg; " +
                    "got ${child.style.fontStretch}",
        )
    }
}
