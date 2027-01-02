package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.FontKerning
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `font-kerning`.
 *
 * **Design notes:**
 *
 * `fontKerning` is NOT seeded in [Style.INITIAL] (the field defaults to `null`).
 * The cascade wire is `own.fontKerning ?: inherited.fontKerning`. At the resolved
 * boundary [ResolvedStyle.fontKerning] returns `style.fontKerning ?: FontKerning.AUTO`
 * (the initial value via [SvgInitialValues.FONT_KERNING]).
 *
 * All three cascade shapes serve as regression guards over the wiring in
 * [CascadeStyle] and [ResolvedStyle], ensuring the plumbing stays connected.
 *
 * The parser side — populating `Style.fontKerning` from SVG source — is
 * covered by `FontKerningParseTest`.
 */
class FontKerningCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset fontKerning → FontKerning.AUTO
    // ResolvedStyle defaults null → FontKerning.AUTO
    // via SvgInitialValues.FONT_KERNING. Regression guard.
    // =========================================================================

    @Test
    fun `unset font-kerning resolves to AUTO at the resolved boundary`() {
        // ResolvedStyle.fontKerning = style.fontKerning ?: FontKerning.AUTO.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = FontKerning.AUTO,
            actual = ResolvedStyle(style = child.style).fontKerning,
            message =
                "ResolvedStyle must default unset fontKerning to FontKerning.AUTO; " +
                    "got ${ResolvedStyle(style = child.style).fontKerning}",
        )
    }

    // =========================================================================
    // Own value passes through ResolvedStyle unchanged.
    // ResolvedStyle.fontKerning = style.fontKerning ?: AUTO.
    // Confirms the resolved accessor reads whatever the parser sets.
    // =========================================================================

    @Test
    fun `text element with own font-kerning NONE passes through ResolvedStyle`() {
        // ResolvedStyle reads own value directly.
        // Build a Style directly, bypassing the parser.
        val style = Style(fontKerning = FontKerning.NONE)
        assertEquals(
            expected = FontKerning.NONE,
            actual = ResolvedStyle(style = style).fontKerning,
            message =
                "ResolvedStyle must return own fontKerning=NONE unchanged; " +
                    "got ${ResolvedStyle(style = style).fontKerning}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's value through the cascade.
    // The cascade wire is own ?: inherited; see CascadeStyle.
    // =========================================================================

    @Test
    fun `unset text child inherits font-kerning NONE from parent svg element`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fontKerning = FontKerning.NONE)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = FontKerning.NONE,
            actual = child.style.fontKerning,
            message =
                "text must inherit fontKerning=NONE from parent svg; " +
                    "got ${child.style.fontKerning}",
        )
    }
}
