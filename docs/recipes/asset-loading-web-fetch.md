# Asset loading on Web (Wasm/JS)

In the browser, use the `fetch` API and convert the resulting `ArrayBuffer` to a
`ByteArray`. The recipe lives in your web source set (`wasmJsMain`).

```kotlin
import com.parsleyj.vektor.core.AssetResolver
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.get

/** Fetches image bytes through the browser `fetch` API. */
class HttpAssetResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        val response = window.fetch(href).await()
        if (!response.ok) {
            return null
        }
        val buffer: ArrayBuffer = response.arrayBuffer().await()
        val view = Int8Array(buffer)
        return ByteArray(view.length) { i -> view[i] }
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

> Cross-origin image hosts must send permissive CORS headers, or `fetch` rejects
> and the resolver returns `null` (VeKTor then leaves the `<image>` unresolved and
> records a warning via `onIssue`).
