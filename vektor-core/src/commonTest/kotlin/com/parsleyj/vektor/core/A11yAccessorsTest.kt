package com.parsleyj.vektor.core

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.desc
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.metadata
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Issue #68 — core a11y accessor tests (RED phase).
 *
 * Specifies `SvgDocument.title`, `SvgDocument.description`, and
 * `SvgDocument.metadata` extension vals — all of which currently stub-return
 * `null`. Every test below therefore fails until the GREEN impl is wired.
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
                    title("Hello")
                }
            }
        assertEquals("Hello", doc.title)
    }

    @Test
    fun `description returns first root desc text`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    desc("A detailed description")
                }
            }
        assertEquals("A detailed description", doc.description)
    }

    @Test
    fun `metadata returns first root metadata rawXml`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    metadata("<x/>")
                }
            }
        assertEquals("<x/>", doc.metadata)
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
        assertNull(doc.title)
    }

    @Test
    fun `description is null when absent`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        assertNull(doc.description)
    }

    @Test
    fun `metadata is null when absent`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        assertNull(doc.metadata)
    }

    // -------------------------------------------------------------------------
    // First-wins with multiples
    // -------------------------------------------------------------------------

    @Test
    fun `title is first-wins with multiple root titles`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title("A")
                    title("B")
                }
            }
        assertEquals("A", doc.title)
    }

    @Test
    fun `description is first-wins with multiple root descs`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    desc("First")
                    desc("Second")
                }
            }
        assertEquals("First", doc.description)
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
                        title("inner")
                    }
                }
            }
        assertNull(doc.title)
    }

    @Test
    fun `nested title is ignored when root title exists`() {
        // When a root <title> AND a nested <title> both appear,
        // the root title wins and the nested one is ignored.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title("outer")
                    g {
                        title("inner")
                    }
                }
            }
        assertEquals("outer", doc.title)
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
                    title("a  b")
                }
            }
        assertEquals("a  b", doc.title)
    }

    // -------------------------------------------------------------------------
    // Independence of title and description
    // -------------------------------------------------------------------------

    @Test
    fun `title and description are independent when both present`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title("The Title")
                    desc("The Description")
                }
            }
        val title = doc.title.let(::assertNotNull)
        val description = doc.description.let(::assertNotNull)
        assertEquals("The Title", title)
        assertEquals("The Description", description)
    }
}
