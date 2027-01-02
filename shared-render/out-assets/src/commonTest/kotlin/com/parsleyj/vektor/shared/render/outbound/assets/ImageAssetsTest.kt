package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.DataUriAssetResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The [DataUriAssetResolver] part of the `<image>` asset machinery (RFC 2397).
 */
class ImageAssetsTest {
    @Test
    fun `base64 data uri round-trips to the encoded bytes`() =
        runTest {
            val bytes = DataUriAssetResolver().resolve(href = pngDataUri).let { checkNotNull(value = it) }
            assertEquals(expected = 80, actual = bytes.size)
            // PNG magic.
            assertEquals(expected = 0x89.toByte(), actual = bytes[0])
            assertEquals(expected = 'P'.code.toByte(), actual = bytes[1])
        }

    @Test
    fun `percent-encoded data uri decodes`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(
                        href = "data:image/svg+xml,%3Csvg%3E%20ok",
                    ).let { checkNotNull(value = it) }
            assertEquals(expected = "<svg> ok", actual = bytes.decodeToString())
        }

    @Test
    fun `data uri preserves unicode runs around escapes and handles incomplete endings`() =
        runTest {
            val resolver = DataUriAssetResolver()
            val prefix = "data:image/svg+xml,"
            assertNull(actual = resolver.resolve(href = "${prefix}abc%4"))
            assertContentEquals(
                expected = "abc\uD83D".encodeToByteArray(),
                actual = resolver.resolve(href = "${prefix}abc\uD83D"),
            )
            assertContentEquals(
                expected = "<svg>😀 é</svg>".encodeToByteArray(),
                actual = resolver.resolve(href = "$prefix<svg>😀%20é</svg>"),
            )
        }

    @Test
    fun `plus and literal characters survive the percent decode`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(
                        href = "data:text/plain,a+b%2Bc",
                    ).let { checkNotNull(value = it) }
            // RFC 2397 rides on URL syntax where '+' is literal in the path.
            assertEquals(expected = "a+b+c", actual = bytes.decodeToString())
        }

    @Test
    fun `malformed and foreign hrefs resolve to null`() =
        runTest {
            val r = DataUriAssetResolver()
            assertNull(actual = r.resolve(href = "https://example.com/icon.png"), message = "not a data: URI")
            assertNull(actual = r.resolve(href = "data:image/png;base64,@@@not-base64@@@"), message = "broken base64")
            assertNull(actual = r.resolve(href = "data:no-comma"), message = "missing the comma separator")
        }

    @Test
    fun `charset parameter is ignored for text payloads`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(href = "data:text/plain;charset=utf-8,Hi")
                    .let { checkNotNull(value = it) }
            assertEquals(expected = "Hi", actual = bytes.decodeToString())
        }

    @Test
    fun `bare utf8 token parameter is ignored`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(href = "data:text/plain;utf8,Hi")
                    .let { checkNotNull(value = it) }
            assertEquals(expected = "Hi", actual = bytes.decodeToString())
        }

    @Test
    fun `base64 detected even with an intervening parameter`() =
        runTest {
            // ;charset before ;base64 must NOT defeat base64 detection: any
            // token in the parameter list equal to "base64" triggers base64
            // decoding.
            val bytes =
                DataUriAssetResolver()
                    .resolve(href = "data:image/png;charset=x;base64,$pngBase64")
                    .let { checkNotNull(value = it) }
            assertEquals(expected = 80, actual = bytes.size)
            assertEquals(expected = 0x89.toByte(), actual = bytes[0]) // PNG magic byte survives
        }
}
