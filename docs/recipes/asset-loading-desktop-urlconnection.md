# Asset loading on Desktop (JVM)

Desktop has the full JDK, so `java.net` is the zero-dependency choice. Wrap the
blocking read in `Dispatchers.IO`.

```kotlin
import com.parsleyj.vektor.core.AssetResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

/** Fetches `http(s)` image bytes with the JDK's built-in URL handling. */
class HttpAssetResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        if (!href.startsWith("http://") && !href.startsWith("https://")) {
            return null
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                URI(href).toURL().openConnection().apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                }.getInputStream().use { it.readBytes() }
            }.getOrNull()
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

> For a `file://` resolver, branch on the scheme and read with
> `java.nio.file.Files.readAllBytes(Path.of(URI(href)))`.
