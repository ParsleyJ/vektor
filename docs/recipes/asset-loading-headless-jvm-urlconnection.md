# Asset loading on headless JVM

For server-side or build-time rasterize pipelines you depend on `:vektor-render`
(no Compose runtime) and pass the resolver to `VektorRasterizer.rasterize` / `rasterizeToPng`. The
implementation is the same JDK `java.net` approach as Desktop.

```kotlin
import com.parsleyj.vektor.core.AssetResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

/** Fetches `http(s)` image bytes with the JDK's built-in URL handling. */
class HttpAssetResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        if (!href.startsWith("http://") && !href.startsWith("https://")) {
            return null
        }
        return withContext(Dispatchers.IO) {
            val connection = URI(href).toURL().openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            connection.inputStream.use { it.readBytes() }
        }
    }
}
```

Usage — pass the resolver to the headless rasterize entry point:

```kotlin
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain

suspend fun renderToPng(svgXml: String): ByteArray =
    VektorRasterizer.rasterizeToPng(
        document = VektorParser.parse(svgXml).doc,
        size = IntSize(512, 512),
        assetResolver = DataUriAssetResolver().chain(HttpAssetResolver()),
    )
```

> `rasterize`/`rasterizeToPng` resolve assets eagerly before drawing, so the PNG
> contains every successfully-fetched `<image>`. Hrefs that fail to resolve are
> left blank and reported through the `onIssue` callback.
