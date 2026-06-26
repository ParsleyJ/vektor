package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgText
import kotlin.test.Test
import kotlin.test.assertIs

/**
 * Cascade tests for `font-stretch` (TXT-6).
 *
 * **Design notes:**
 *
 * `fontStretch` is NOT seeded in [Style.INITIAL] (the field defaults to `null`).
 * The cascade wire is `own.fontStretch ?: inherited.fontStretch`. At the resolved
 * boundary [ResolvedStyle.fontStretch] returns `style.fontStretch ?: FontStretch.Normal`
 * (the CSS initial value via [SvgInitialValues.FONT_STRETCH]).
 *
 * All three cascade shapes are **GREEN-at-scaffold** because the wiring already
 * exists in [CascadeStyle] and [ResolvedStyle]. They serve as regression guards,
 * ensuring the plumbing stays connected once the GREEN parser populates the field.
 *
 * The parser tests (in `FontStretchParseTest`) are the genuine RED tests —
 * the stubs return `null` so no SVG source can populate `Style.fontStretch` yet.
 */
class FontStretchCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset fontStretch → FontStretch.Normal
    // GREEN-AT-SCAFFOLD: ResolvedStyle already defaults null → FontStretch.Normal
    // via SvgInitialValues.FONT_STRETCH. Regression guard.
    // =========================================================================

    @Test
    fun `unset font-stretch resolves to Normal at the resolved boundary`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle.fontStretch = style.fontStretch ?: FontStretch.Normal.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertIs<FontStretch.Normal>(
            ResolvedStyle(child.style).fontStretch,
            "ResolvedStyle must default unset fontStretch to FontStretch.Normal; " +
                "got ${ResolvedStyle(child.style).fontStretch}",
        )
    }

    // =========================================================================
    // Own value passes through ResolvedStyle unchanged.
    // GREEN-AT-SCAFFOLD: ResolvedStyle.fontStretch = style.fontStretch ?: Normal.
    // Confirms the resolved accessor reads whatever the parser eventually sets.
    // =========================================================================

    @Test
    fun `text element with own font-stretch Condensed passes through ResolvedStyle`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle reads own value directly.
        // Build a Style directly, bypassing the parser stub.
        val style = Style(fontStretch = FontStretch.Condensed)
        assertIs<FontStretch.Condensed>(
            ResolvedStyle(style).fontStretch,
            "ResolvedStyle must return own fontStretch=Condensed unchanged; " +
                "got ${ResolvedStyle(style).fontStretch}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's value through the cascade.
    // GREEN-AT-SCAFFOLD: cascade wire is own ?: inherited; confirmed in CascadeStyle.
    // =========================================================================

    @Test
    fun `unset text child inherits font-stretch ExtraCondensed from parent svg element`() {
        // GREEN-AT-SCAFFOLD: fontStretch = own ?: inherited wire confirmed.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fontStretch = FontStretch.ExtraCondensed)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertIs<FontStretch.ExtraCondensed>(
            child.style.fontStretch,
            "text must inherit fontStretch=ExtraCondensed from parent svg; " +
                "got ${child.style.fontStretch}",
        )
    }
}
