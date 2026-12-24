# Asset loading — `<image href="...">`

The built-in resolver handles `data:` URIs only. For `https://`, `file://`, or
platform resources, supply your own `AssetResolver` and `chain` it:

```kotlin
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.chain

Vektor(doc, assetResolver = DataUriAssetResolver().chain(MyHttpResolver()))
```

A resolver returns `null` for an href it does not handle, so that the next one in the
chain can try, and may throw when a load fails. Either way VeKTor leaves the picture
out, draws the rest and reports a warning through `onIssue`; after an exception the
warning says why. A timeout inside the resolver is such a failure too, and so is an
exception from an `ImageDecoder` or while drawing an SVG picture. Only cancelling the
caller ends the load.

Complete, runnable `AssetResolver` recipes per platform:

- [Android (Coil)](recipes/asset-loading-android-coil.md)
- [Desktop (URLConnection)](recipes/asset-loading-desktop-urlconnection.md)
- [iOS (NSURLSession)](recipes/asset-loading-ios-nsurlsession.md)
- [Web (fetch)](recipes/asset-loading-web-fetch.md)
- [Headless JVM (URLConnection)](recipes/asset-loading-headless-jvm-urlconnection.md)
