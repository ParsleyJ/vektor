@file:OptIn(ExperimentalWasmJsInterop::class)

package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.SvgIssue
import kotlinx.coroutines.await
import kotlinx.coroutines.test.runTest
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.Promise
import kotlin.js.js
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertSame
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/** Rejects like `fetch` on an offline page: nothing listens on this port. */
private fun fetchWithoutConnection(): Promise<JsAny?> = js("fetch('http://localhost:1/logo.png')")

private fun throwTypeError(): JsAny? = js("(function() { throw new TypeError('bad address') })()")

/**
 * JavaScript errors out of an [AssetResolver] count as "image not loaded" like Kotlin exceptions.
 * On JS a rejected `fetch` arrives as the browser's own `TypeError`, a [Throwable] that is neither
 * [Exception] nor [Error]; on Wasm `await` wraps it in an [Exception], but JavaScript that throws
 * directly arrives as `JsException`, which is neither.
 */
class ImageAssetsWebTest {
    @Test
    fun `a rejected fetch leaves the picture unresolved with one warning`() =
        assertPictureLeftOut(reason = "Failed to fetch") {
            fetchWithoutConnection().await<JsAny?>()
            fail("the request must fail")
        }

    @Test
    fun `a thrown JavaScript error leaves the picture unresolved with one warning`() =
        assertPictureLeftOut(reason = "bad address") {
            throwTypeError()
            fail("the script must throw")
        }

    private fun assertPictureLeftOut(
        reason: String,
        resolver: AssetResolver,
    ) = runTest {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(href = "logo.png", x = 0f, y = 0f, width = 4f, height = 4f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        assertSame(doc, loadAssets(doc, resolver, NoDecoder) { issues += it })
        val message = issues.single().message
        assertContains(message, "image href 'logo.png' did not resolve (")
        assertContains(message, reason)
    }
}

private object NoDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
}
