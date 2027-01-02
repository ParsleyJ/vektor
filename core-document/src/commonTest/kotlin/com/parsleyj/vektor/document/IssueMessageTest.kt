package com.parsleyj.vektor.document

import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.line
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.marker
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.write.writeSvg
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IssueMessageTest {
    private val payload = "PRIVATE0".repeat(n = 25_000)
    private val longId = "id".repeat(n = 30) + payload

    @Test
    fun `missing use and paint references quote only a preview`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                use(href = longId)
                rect(x = 0f, y = 0f, width = 4f, height = 4f, style = Style(fill = Paint.Ref(id = longId)))
            }
        val issues = buildList<SvgIssue> { ProjectAssembly.pipeline().renderTree(document = doc, onIssue = ::add) }
        assertTrue(actual = issues.any { "unresolved use" in it.message })
        assertTrue(actual = issues.any { "unresolved paint" in it.message })
        assertBounded(issues = issues)
    }

    @Test
    fun `cycles and unusable gradients quote only a preview of the id`() {
        val box = Rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val size = Length(value = 4f, unit = LengthUnit.USER)
        val drawings =
            mapOf(
                "is recursive" to
                    svgDoc(viewBox = box) {
                        filter(id = "f", primitives = persistentListOf(feImage(href = "#$longId")))
                        rect(
                            id = longId,
                            x = 0f,
                            y = 0f,
                            width = 4f,
                            height = 4f,
                            style = Style(filter = FilterValue.Ref(id = "f")),
                        )
                    },
                "marker cycle" to
                    svgDoc(viewBox = box) {
                        marker(id = longId, markerWidth = size, markerHeight = size) {
                            line(x1 = 0f, y1 = 0f, x2 = 4f, y2 = 4f, style = Style(markerStart = longId))
                        }
                        line(x1 = 0f, y1 = 0f, x2 = 4f, y2 = 4f, style = Style(markerStart = longId))
                    },
                "without a usable inverse" to
                    svgDoc(viewBox = box) {
                        linearGradient(id = longId, gradientTransform = Affine.scale(sx = 0f, sy = 0f)) {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                        rect(x = 0f, y = 0f, width = 4f, height = 4f, style = Style(fill = Paint.Ref(id = longId)))
                    },
                "negative radius" to
                    svgDoc(viewBox = box) {
                        radialGradient(id = longId, r = Length(value = -1f, unit = LengthUnit.USER)) {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                        rect(x = 0f, y = 0f, width = 4f, height = 4f, style = Style(fill = Paint.Ref(id = longId)))
                    },
            )
        for (entry in drawings) {
            val issues =
                buildList<SvgIssue> { ProjectAssembly.pipeline().renderTree(document = entry.value, onIssue = ::add) }
            assertTrue(actual = issues.any { entry.key in it.message }, message = "no issue with '${entry.key}'")
            assertBounded(issues = issues)
        }
    }

    @Test
    fun `a use cycle lists the first ids and the last one each cut on its own`() {
        val shown = "${longId.take(n = 60)}… (${longId.length} characters)"
        assertUseCycle(chain = "a -> $shown -> c -> a", ids = listOf("a", longId, "c"))
        assertUseCycle(chain = "a -> b -> … -> $shown -> a", ids = listOf("a", "b", "c", "d", longId))
    }

    @Test
    fun `every kind of image that does not resolve quotes only a preview of its href`() =
        runTest {
            val href = "data:image/png,$payload"
            val image = Build.image(href = ImageRef.Unresolved(href = href), x = 0f, y = 0f, width = 4f, height = 4f)
            val size = Length(value = 4f, unit = LengthUnit.USER)
            val doc =
                svgDocOf(
                    image,
                    Build.pattern(id = "p", tile = persistentListOf(image), width = size, height = size),
                    Build.filter(id = "f", primitives = persistentListOf(feImage(href = href))),
                )
            val decoder =
                object : ImageDecoder {
                    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
                }
            val issues = mutableListOf<SvgIssue>()
            loadAssets(doc = doc, resolver = { null }, decoder = decoder) { issues += it }
            assertEquals(expected = 3, actual = issues.count { "did not resolve" in it.message })
            assertBounded(issues = issues)
        }

    @Test
    fun `writer bounds element ids attribute names and invalid url targets without changing output ids`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                rect(
                    id = longId,
                    x = 0f,
                    y = 0f,
                    width = 4f,
                    height = 4f,
                    style = Style(fill = Paint.Ref(id = "bad data:,$payload")),
                )
            }
        val edited =
            doc
                .set(
                    svgId = longId,
                    attr = Attributes.data(name = "$longId×"),
                    value = "1",
                ).set(svgId = longId, attr = Attributes.data(name = longId), value = "\u0001")
        val written = writeSvg(doc = edited)
        assertTrue(actual = longId in written.svg)
        assertTrue(actual = written.issues.any { "target id" in it.message })
        assertTrue(actual = written.issues.any { "drops attribute" in it.message })
        assertTrue(actual = written.issues.any { "outside XML 1.0" in it.message })
        assertBounded(issues = written.issues)
    }

    private fun feImage(href: String) =
        FilterPrimitive.Image(
            href = href,
            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
            image = ImageRef.Unresolved(href = href),
        )

    /** Draws groups with these [ids], each of which uses the next one and the last of which uses the first. */
    private fun assertUseCycle(
        chain: String,
        ids: List<String>,
    ) {
        val doc =
            svgDoc {
                defs {
                    ids.forEachIndexed { i, id ->
                        g(id = id) { use(href = "#${ids[(i + 1) % ids.size]}") }
                    }
                }
                use(href = "#${ids.first()}")
            }
        val messages =
            buildList<SvgIssue> {
                ProjectAssembly.pipeline().renderTree(
                    document = doc,
                    onIssue = ::add,
                )
            }.map { it.message }
        assertTrue(
            actual = "use cycle: $chain; dropping the repeating <use>" in messages,
            message = "got ${messages.map { it.take(n = 400) }}",
        )
    }

    private fun assertBounded(issues: List<SvgIssue>) {
        for (issue in issues) {
            assertTrue(actual = issue.message.length <= 300, message = "warning has ${issue.message.length} characters")
            assertTrue(actual = "PRIVATE" !in issue.message)
        }
    }
}
