package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.desc
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.metadata
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.document.model.SvgDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Core a11y accessor tests.
 *
 * Specifies `SvgDocument.title`, `SvgDocument.description`, and
 * `SvgDocument.metadata` extension vals.
 *
 * Fixtures are built with `Build.document { svg { ... } }`. The DSL
 * `ContainerScope` methods `title(text)`, `desc(text)`, `metadata(rawXml)`,
 * and `g { ... }` are used; no `!!`, no local functions.
 */
class A11yAccessorsTest {
    // -------------------------------------------------------------------------
    // Positive: title
    // -------------------------------------------------------------------------

    @Test
    fun `title returns first root title text`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title(text = "Hello")
                }
            }
        assertEquals(expected = "Hello", actual = doc.title)
    }

    @Test
    fun `description returns first root desc text`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    desc(text = "A detailed description")
                }
            }
        assertEquals(expected = "A detailed description", actual = doc.description)
    }

    @Test
    fun `metadata returns first root metadata rawXml`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    metadata(rawXml = "<x/>")
                }
            }
        assertEquals(expected = "<x/>", actual = doc.metadata)
    }

    // -------------------------------------------------------------------------
    // Null when absent
    // -------------------------------------------------------------------------

    @Test
    fun `title is null when absent`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        assertNull(actual = doc.title)
    }

    @Test
    fun `description is null when absent`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        assertNull(actual = doc.description)
    }

    @Test
    fun `metadata is null when absent`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        assertNull(actual = doc.metadata)
    }

    // -------------------------------------------------------------------------
    // First-wins with multiples
    // -------------------------------------------------------------------------

    @Test
    fun `title is first-wins with multiple root titles`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title(text = "A")
                    title(text = "B")
                }
            }
        assertEquals(expected = "A", actual = doc.title)
    }

    @Test
    fun `description is first-wins with multiple root descs`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    desc(text = "First")
                    desc(text = "Second")
                }
            }
        assertEquals(expected = "First", actual = doc.description)
    }

    // -------------------------------------------------------------------------
    // Nesting rules: only direct children of root count
    // -------------------------------------------------------------------------

    @Test
    fun `nested title under g is NOT the document title`() {
        // A <title> nested inside a <g> is not a direct child of <svg>;
        // it must NOT be surfaced as the document title.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    g {
                        title(text = "inner")
                    }
                }
            }
        assertNull(actual = doc.title)
    }

    @Test
    fun `nested title is ignored when root title exists`() {
        // When a root <title> AND a nested <title> both appear,
        // the root title wins and the nested one is ignored.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title(text = "outer")
                    g {
                        title(text = "inner")
                    }
                }
            }
        assertEquals(expected = "outer", actual = doc.title)
    }

    // -------------------------------------------------------------------------
    // Verbatim storage (ruling A — no extra trim/collapse)
    // -------------------------------------------------------------------------

    @Test
    fun `accessor returns stored string verbatim with interior spaces`() {
        // The parser trims leading/trailing whitespace at parse time,
        // but interior double-spaces must survive storage unchanged.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title(text = "a  b")
                }
            }
        assertEquals(expected = "a  b", actual = doc.title)
    }

    // -------------------------------------------------------------------------
    // Independence of title and description
    // -------------------------------------------------------------------------

    @Test
    fun `title and description are independent when both present`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title(text = "The Title")
                    desc(text = "The Description")
                }
            }
        val title = doc.title.let(block = ::assertNotNull)
        val description = doc.description.let(block = ::assertNotNull)
        assertEquals(expected = "The Title", actual = title)
        assertEquals(expected = "The Description", actual = description)
    }
}
