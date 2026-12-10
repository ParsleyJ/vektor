# Asset loading — `<image href="...">`

The built-in resolver handles `data:` URIs only. For `https://`, `file://`, or
platform resources, supply your own `AssetResolver` and `chain` it:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain

Vektor(doc, assetResolver = DataUriAssetResolver().chain(MyHttpResolver()))
```

Complete, runnable `AssetResolver` recipes per platform:

- [Android (Coil)](recipes/asset-loading-android-coil.md)
- [Desktop (URLConnection)](recipes/asset-loading-desktop-urlconnection.md)
- [iOS (NSURLSession)](recipes/asset-loading-ios-nsurlsession.md)
- [Web (fetch)](recipes/asset-loading-web-fetch.md)
- [Headless JVM (URLConnection)](recipes/asset-loading-headless-jvm-urlconnection.md)
