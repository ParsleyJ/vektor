package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.model.SvgG
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val MATCHING_EN = listOf("en", "en,it", "en, it", "it,en", " it , en ", "it,,en", "en-US", "EN-gb", "it,en-US")

// An empty list names no language, and only commas separate tags: "it en" is one unknown tag.
private val OTHER_THAN_EN = listOf("", " ", ",", "it", "it,fr", "eng", "it en")

// The user's language may be a prefix of a listed tag, not the other way round.
private val MATCHING_EN_US = listOf("en-US", "it,en-US", "en-US-posix")
private val OTHER_THAN_EN_US = listOf("en", "en,it", "en-GB")

/**
 * How an authored `systemLanguage` value is split into tags and matched against
 * the user's language, on a bare element and on a `<switch>` branch.
 */
class SystemLanguageTest {
    /** @covers SVG11.5.8.05, SVG11.5.8.06 */
    @Test
    fun `a bare element is drawn when one tag of its list matches`() =
        runTest {
            assertEquals(
                expected = MATCHING_EN,
                actual =
                    (MATCHING_EN + OTHER_THAN_EN).filter {
                        isBareElementDrawn(languages = it, preference = "en")
                    },
            )
            assertEquals(
                expected = MATCHING_EN_US,
                actual =
                    (MATCHING_EN_US + OTHER_THAN_EN_US).filter {
                        isBareElementDrawn(languages = it, preference = "en-US")
                    },
            )
        }

    /** @covers SVG11.5.8.02, SVG11.5.8.05 */
    @Test
    fun `a switch takes the first branch with one tag of its list matching`() =
        runTest {
            assertEquals(
                expected = MATCHING_EN,
                actual =
                    (MATCHING_EN + OTHER_THAN_EN).filter {
                        isBranchTaken(languages = it, preference = "en")
                    },
            )
            assertEquals(
                expected = MATCHING_EN_US,
                actual =
                    (MATCHING_EN_US + OTHER_THAN_EN_US).filter {
                        isBranchTaken(languages = it, preference = "en-US")
                    },
            )
        }
}

private suspend fun isBareElementDrawn(
    languages: String,
    preference: String,
): Boolean =
    parseWith(
        xml = """<svg><rect width="1" height="1" systemLanguage="$languages"/></svg>""",
        systemLanguages = listOf(element = preference),
    ).doc.root.children
        .isNotEmpty()

private suspend fun isBranchTaken(
    languages: String,
    preference: String,
): Boolean {
    val root =
        parseWith(
            xml =
                """<svg><switch>""" +
                    """<rect id="branch" width="1" height="1" systemLanguage="$languages"/>""" +
                    """<rect id="fallback" width="1" height="1"/>""" +
                    """</switch></svg>""",
            systemLanguages = listOf(element = preference),
        ).doc.root
    val group = assertIs<SvgG>(value = root.children.single())
    return group.children.single().id == "branch"
}
