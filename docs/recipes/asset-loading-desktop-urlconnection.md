# Asset loading on Desktop and headless JVM

Desktop and headless JVM have the full JDK, so `java.net` is the zero-dependency
choice. Wrap the blocking read in `Dispatchers.IO`.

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

Usage — chain the built-in `data:` resolver in front:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain
import com.parsleyj.vektor.compose.Vektor

Vektor(doc, assetResolver = DataUriAssetResolver().chain(HttpAssetResolver()))
```

For server-side or build-time rasterize pipelines, depend on `:vektor-render`
(no Compose runtime) and pass the resolver to the headless rasterize entry point:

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

> For a `file://` resolver, branch on the scheme and read with
> `java.nio.file.Files.readAllBytes(Path.of(URI(href)))`.
