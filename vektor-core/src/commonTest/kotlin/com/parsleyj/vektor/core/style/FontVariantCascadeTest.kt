package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.FontVariant
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `font-variant`.
 *
 * **Design notes:**
 *
 * `fontVariant` is NOT seeded in [Style.INITIAL] (the field defaults to `null`).
 * The cascade wire is `own.fontVariant ?: inherited.fontVariant`. At the resolved
 * boundary [ResolvedStyle.fontVariant] returns `style.fontVariant ?: FontVariant.NORMAL`
 * (the initial value via [SvgInitialValues.FONT_VARIANT]).
 *
 * All three cascade shapes serve as regression guards over the wiring in
 * [CascadeStyle] and [ResolvedStyle], ensuring the plumbing stays connected.
 *
 * The parser side — populating `Style.fontVariant` from SVG source — is
 * covered by `FontVariantParseTest`.
 */
class FontVariantCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset fontVariant → FontVariant.NORMAL
    // ResolvedStyle defaults null → FontVariant.NORMAL
    // via SvgInitialValues.FONT_VARIANT. Regression guard.
    // =========================================================================

    @Test
    fun `unset font-variant resolves to NORMAL at the resolved boundary`() {
        // ResolvedStyle.fontVariant = style.fontVariant ?: FontVariant.NORMAL.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = FontVariant.NORMAL,
            actual = ResolvedStyle(style = child.style).fontVariant,
            message =
                "ResolvedStyle must default unset fontVariant to FontVariant.NORMAL; " +
                    "got ${ResolvedStyle(style = child.style).fontVariant}",
        )
    }

    // =========================================================================
    // Own value passes through ResolvedStyle unchanged.
    // ResolvedStyle.fontVariant = style.fontVariant ?: NORMAL.
    // Confirms the resolved accessor reads whatever the parser sets.
    // =========================================================================

    @Test
    fun `text element with own font-variant SMALL_CAPS passes through ResolvedStyle`() {
        // ResolvedStyle reads own value directly.
        // Build a Style directly, bypassing the parser.
        val style = Style(fontVariant = FontVariant.SMALL_CAPS)
        assertEquals(
            expected = FontVariant.SMALL_CAPS,
            actual = ResolvedStyle(style = style).fontVariant,
            message =
                "ResolvedStyle must return own fontVariant=SMALL_CAPS unchanged; " +
                    "got ${ResolvedStyle(style = style).fontVariant}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's value through the cascade.
    // The cascade wire is own ?: inherited; see CascadeStyle.
    // =========================================================================

    @Test
    fun `unset text child inherits font-variant SMALL_CAPS from parent svg element`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fontVariant = FontVariant.SMALL_CAPS)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = FontVariant.SMALL_CAPS,
            actual = child.style.fontVariant,
            message =
                "text must inherit fontVariant=SMALL_CAPS from parent svg; " +
                    "got ${child.style.fontVariant}",
        )
    }
}
