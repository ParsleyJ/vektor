package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.ConditionalProcessing
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.parser.internal.domain.SUPPORTED_SVG_FEATURES
import com.parsleyj.vektor.parser.internal.domain.evaluateConditional
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `<switch>` conditional processing — evaluator truth table: unit tests on
 * [evaluateConditional] directly, covering all three conditional attributes
 * and the BCP-47 primary-subtag matching of `systemLanguage`.
 *
 * `<switch>` lowers to a transparent [SvgG]; after the CSS cascade,
 * `applyConditionalProcessing` evaluates the conditional-processing attributes
 * (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) and prunes the
 * tree (SVG conditional processing). Split from the original SwitchConditionalTest by
 * scenario; the shared parse helper lives in ConditionalTestSupport.kt.
 */
class ConditionalEvaluatorTest {
    // -------------------------------------------------------------------------
    // §1 — Evaluator truth table
    // -------------------------------------------------------------------------

    /**
     * Null cp → always passes: the spec says null means all-absent → pass.
     * This is a regression guard.
     */
    @Test
    fun `evaluateConditional - null cp always passes`() {
        assertTrue(
            actual = evaluateConditional(cp = null, systemLanguages = listOf(element = "en")),
            message = "A null ConditionalProcessing must always pass (no attrs = everything passes).",
        )
    }

    /**
     * All-null fields (all three attrs absent) → passes — all absent = pass.
     * @covers SVG11.5.8.01
     */
    @Test
    fun `evaluateConditional - all-null fields passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "All-null fields (all attrs absent) must pass.",
        )
    }

    /**
     * requiredExtensions present with one URI → MUST return false.
     */
    @Test
    fun `evaluateConditional - non-empty requiredExtensions fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = persistentListOf("http://example.com/ext"),
                systemLanguage = null,
            )
        assertEquals(
            expected = false,
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Any non-empty requiredExtensions must fail (unknown extension → always unsupported).",
        )
    }

    /**
     * requiredExtensions absent → passes.
     */
    @Test
    fun `evaluateConditional - absent requiredExtensions passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Absent requiredExtensions must pass.",
        )
    }

    /**
     * requiredFeatures with a known supported URI → passes.
     * Regression guard.
     */
    @Test
    fun `evaluateConditional - supported requiredFeatures passes`() {
        val supported = SUPPORTED_SVG_FEATURES.first()
        val cp =
            ConditionalProcessing(
                requiredFeatures = persistentListOf(supported),
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "A feature URI in SUPPORTED_SVG_FEATURES must pass: $supported",
        )
    }

    /**
     * requiredFeatures with an unknown URI → MUST return false.
     * @covers SVG11.5.8.03
     */
    @Test
    fun `evaluateConditional - unsupported requiredFeatures fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = persistentListOf("http://www.w3.org/TR/SVG11/feature#NonexistentThing"),
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertEquals(
            expected = false,
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "A feature URI not in SUPPORTED_SVG_FEATURES must fail.",
        )
    }

    /**
     * requiredFeatures absent → passes.
     */
    @Test
    fun `evaluateConditional - absent requiredFeatures passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Absent requiredFeatures must pass.",
        )
    }

    /**
     * systemLanguage ["is"] against config ["en"] → MUST return false.
     */
    @Test
    fun `evaluateConditional - systemLanguage is against en config fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("is"),
            )
        assertEquals(
            expected = false,
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Language tag 'is' must not match config 'en'.",
        )
    }

    /**
     * systemLanguage ["en"] against config ["en"] → passes.
     */
    @Test
    fun `evaluateConditional - systemLanguage en against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("en"),
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Language tag 'en' must match config 'en'.",
        )
    }

    /**
     * systemLanguage ["en-US"] against config ["en"] → passes (BCP-47 primary-subtag match).
     * The evaluator must implement prefix matching.
     *
     * Combined with the failing cases, this forms the complete truth table.
     * @covers SVG11.5.8.05
     */
    @Test
    fun `evaluateConditional - systemLanguage en-US against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("en-US"),
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Language tag 'en-US' must match config 'en' via primary-subtag prefix.",
        )
    }

    /**
     * systemLanguage ["en-GB"] against config ["en"] → passes.
     * Prefix match guard.
     */
    @Test
    fun `evaluateConditional - systemLanguage en-GB against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("en-GB"),
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Language tag 'en-GB' must match config 'en'.",
        )
    }

    /**
     * systemLanguage ["ru", "en"] against config ["en"] → passes (any match suffices).
     * Any-match guard.
     */
    @Test
    fun `evaluateConditional - systemLanguage ru en against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("ru", "en"),
            )
        assertTrue(
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "At least one matching tag ('en') in the list must cause the condition to pass.",
        )
    }

    /**
     * systemLanguage ["ru-RU"] against config ["en"] → MUST return false.
     */
    @Test
    fun `evaluateConditional - systemLanguage ru-RU against en config fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("ru-RU"),
            )
        assertEquals(
            expected = false,
            actual = evaluateConditional(cp = cp, systemLanguages = listOf(element = "en")),
            message = "Language tag 'ru-RU' must not match config 'en'.",
        )
    }
}
