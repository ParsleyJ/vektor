package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Cascade tests for `font-kerning` (TXT-6).
 *
 * **Design notes:**
 *
 * `fontKerning` is NOT seeded in [Style.INITIAL] (the field defaults to `null`).
 * The cascade wire is `own.fontKerning ?: inherited.fontKerning`. At the resolved
 * boundary [ResolvedStyle.fontKerning] returns `style.fontKerning ?: FontKerning.AUTO`
 * (the initial value via [SvgInitialValues.FONT_KERNING]).
 *
 * All three cascade shapes are **GREEN-at-scaffold** because the wiring already
 * exists in [CascadeStyle] and [ResolvedStyle]. They serve as regression guards,
 * ensuring the plumbing stays connected once the GREEN parser populates the field.
 *
 * The parser tests (in `FontKerningParseTest`) are the genuine RED tests —
 * the stubs return `null` so no SVG source can populate `Style.fontKerning` yet.
 */
class FontKerningCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset fontKerning → FontKerning.AUTO
    // GREEN-AT-SCAFFOLD: ResolvedStyle already defaults null → FontKerning.AUTO
    // via SvgInitialValues.FONT_KERNING. Regression guard.
    // =========================================================================

    @Test
    fun `unset font-kerning resolves to AUTO at the resolved boundary`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle.fontKerning = style.fontKerning ?: FontKerning.AUTO.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            FontKerning.AUTO,
            ResolvedStyle(child.style).fontKerning,
            "ResolvedStyle must default unset fontKerning to FontKerning.AUTO; " +
                "got ${ResolvedStyle(child.style).fontKerning}",
        )
    }

    // =========================================================================
    // Own value passes through ResolvedStyle unchanged.
    // GREEN-AT-SCAFFOLD: ResolvedStyle.fontKerning = style.fontKerning ?: AUTO.
    // Confirms the resolved accessor reads whatever the parser eventually sets.
    // =========================================================================

    @Test
    fun `text element with own font-kerning NONE passes through ResolvedStyle`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle reads own value directly.
        // Build a Style directly, bypassing the parser stub.
        val style = Style(fontKerning = FontKerning.NONE)
        assertEquals(
            FontKerning.NONE,
            ResolvedStyle(style).fontKerning,
            "ResolvedStyle must return own fontKerning=NONE unchanged; " +
                "got ${ResolvedStyle(style).fontKerning}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's value through the cascade.
    // GREEN-AT-SCAFFOLD: cascade wire is own ?: inherited; confirmed in CascadeStyle.
    // =========================================================================

    @Test
    fun `unset text child inherits font-kerning NONE from parent svg element`() {
        // GREEN-AT-SCAFFOLD: fontKerning = own ?: inherited wire confirmed.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fontKerning = FontKerning.NONE)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            FontKerning.NONE,
            child.style.fontKerning,
            "text must inherit fontKerning=NONE from parent svg; " +
                "got ${child.style.fontKerning}",
        )
    }
}
