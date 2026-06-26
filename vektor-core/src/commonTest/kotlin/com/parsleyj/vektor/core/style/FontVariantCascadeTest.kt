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
 * Cascade tests for `font-variant` (TXT-6).
 *
 * **Design notes:**
 *
 * `fontVariant` is NOT seeded in [Style.INITIAL] (the field defaults to `null`).
 * The cascade wire is `own.fontVariant ?: inherited.fontVariant`. At the resolved
 * boundary [ResolvedStyle.fontVariant] returns `style.fontVariant ?: FontVariant.NORMAL`
 * (the initial value via [SvgInitialValues.FONT_VARIANT]).
 *
 * All three cascade shapes are **GREEN-at-scaffold** because the wiring already
 * exists in [CascadeStyle] and [ResolvedStyle]. They serve as regression guards,
 * ensuring the plumbing stays connected once the GREEN parser populates the field.
 *
 * The parser tests (in `FontVariantParseTest`) are the genuine RED tests —
 * the stubs return `null` so no SVG source can populate `Style.fontVariant` yet.
 */
class FontVariantCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset fontVariant → FontVariant.NORMAL
    // GREEN-AT-SCAFFOLD: ResolvedStyle already defaults null → FontVariant.NORMAL
    // via SvgInitialValues.FONT_VARIANT. Regression guard.
    // =========================================================================

    @Test
    fun `unset font-variant resolves to NORMAL at the resolved boundary`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle.fontVariant = style.fontVariant ?: FontVariant.NORMAL.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            FontVariant.NORMAL,
            ResolvedStyle(child.style).fontVariant,
            "ResolvedStyle must default unset fontVariant to FontVariant.NORMAL; " +
                "got ${ResolvedStyle(child.style).fontVariant}",
        )
    }

    // =========================================================================
    // Own value passes through ResolvedStyle unchanged.
    // GREEN-AT-SCAFFOLD: ResolvedStyle.fontVariant = style.fontVariant ?: NORMAL.
    // Confirms the resolved accessor reads whatever the parser eventually sets.
    // =========================================================================

    @Test
    fun `text element with own font-variant SMALL_CAPS passes through ResolvedStyle`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle reads own value directly.
        // Build a Style directly, bypassing the parser stub.
        val style = Style(fontVariant = FontVariant.SMALL_CAPS)
        assertEquals(
            FontVariant.SMALL_CAPS,
            ResolvedStyle(style).fontVariant,
            "ResolvedStyle must return own fontVariant=SMALL_CAPS unchanged; " +
                "got ${ResolvedStyle(style).fontVariant}",
        )
    }

    // =========================================================================
    // Unset child inherits parent's value through the cascade.
    // GREEN-AT-SCAFFOLD: cascade wire is own ?: inherited; confirmed in CascadeStyle.
    // =========================================================================

    @Test
    fun `unset text child inherits font-variant SMALL_CAPS from parent svg element`() {
        // GREEN-AT-SCAFFOLD: fontVariant = own ?: inherited wire confirmed.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fontVariant = FontVariant.SMALL_CAPS)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            FontVariant.SMALL_CAPS,
            child.style.fontVariant,
            "text must inherit fontVariant=SMALL_CAPS from parent svg; " +
                "got ${child.style.fontVariant}",
        )
    }
}
