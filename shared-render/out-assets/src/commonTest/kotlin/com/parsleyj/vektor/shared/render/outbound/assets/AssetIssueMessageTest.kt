package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Asset-load warnings never quote the whole payload of an href. */
class AssetIssueMessageTest {
    private val payload = "PRIVATE0".repeat(n = 25_000)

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

    private fun feImage(href: String): FilterPrimitive.Image =
        FilterPrimitive.Image(
            href = href,
            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
            image = ImageRef.Unresolved(href = href),
        )

    private fun assertBounded(issues: List<SvgIssue>) {
        for (issue in issues) {
            assertTrue(actual = issue.message.length <= 300, message = "warning has ${issue.message.length} characters")
            assertTrue(actual = "PRIVATE" !in issue.message)
        }
    }
}
