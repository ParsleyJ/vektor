# Asset loading on Android

VeKTor's `AssetResolver` returns the **raw encoded bytes** (PNG/JPEG/…) of an
`<image href="…">`; VeKTor decodes them itself. Coil is a decoder, so for raw
bytes use the HTTP client Coil already wraps — OkHttp. This resolver can share the
very `OkHttpClient` your Coil `ImageLoader` uses.

```kotlin
import com.parsleyj.vektor.core.AssetResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches `http(s)` image bytes via OkHttp — the same network stack Coil uses,
 * so you can pass in your app's shared client.
 */
class HttpAssetResolver(
    private val client: OkHttpClient = OkHttpClient(),
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        if (!href.startsWith("http://") && !href.startsWith("https://")) {
            return null
        }
        return withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(href).build()).execute().use { response ->
                check(response.isSuccessful) { "HTTP ${response.code}" }
                response.body?.bytes()
            }
        }
    }
}
```

Usage — chain the `data:` resolver in front so inline images still work:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain
import com.parsleyj.vektor.compose.Vektor

Vektor(doc, assetResolver = DataUriAssetResolver().chain(HttpAssetResolver()))
```

> Returning `null` for non-HTTP schemes lets a *later* resolver in the chain handle
> `file://`, `content://`, or app-resource hrefs. Add those branches as needed.

> The resolver needs no `catch`: when OkHttp throws an `IOException` offline, or
> `Request.Builder().url(…)` rejects an invalid address, VeKTor leaves that picture
> out and reports the exception as a warning via `onIssue`.
