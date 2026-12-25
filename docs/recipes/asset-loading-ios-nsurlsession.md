# Asset loading on iOS

On Kotlin/Native, use `NSURLSession` and bridge its completion-handler callback to
a coroutine. The recipe lives in your iOS source set (`iosMain`).

```kotlin
import com.parsleyj.vektor.core.AssetResolver
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.dataTaskWithURL
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fetches `http(s)` image bytes via NSURLSession. */
@OptIn(ExperimentalForeignApi::class)
class HttpAssetResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        if (!href.startsWith("http://") && !href.startsWith("https://")) {
            return null
        }
        val url = NSURL.URLWithString(href) ?: return null
        return suspendCancellableCoroutine { cont ->
            val task = NSURLSession.sharedSession.dataTaskWithURL(url) { data, response, error ->
                val status = (response as? NSHTTPURLResponse)?.statusCode
                if (error != null || data == null) {
                    cont.resumeWithException(IllegalStateException(error?.localizedDescription ?: "no data"))
                } else if (status != null && status !in 200L..299L) {
                    cont.resumeWithException(IllegalStateException("HTTP $status"))
                } else {
                    cont.resume(data.toByteArray())
                }
            }
            cont.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) {
        return ByteArray(0)
    }
    return ByteArray(size).apply {
        usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    }
}
```

Usage — chain the built-in `data:` resolver in front:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain
import com.parsleyj.vektor.compose.Vektor

Vektor(doc, assetResolver = DataUriAssetResolver().chain(HttpAssetResolver()))
```
