package knotary.app

/**
 * ### 4.3 Platform / Hardware Capabilities (`:out-<capability>`)
 *
 * - **`*Engine`** / **`*Codec`**: encapsulates bounded platform/native/binary compute (parsers,
 *   compression codecs, hardware sessions), owning evictable `*Pool`/`*Cache` and explicit
 *   `AutoCloseable` unmanaged handles (`ST-03`).
 * - **Native wrapper (`ST-03`)**: the only form in which a native object (a bitmap, a canvas)
 *   crosses modules, a named type of `:domain` or `:in-facade` that shows it as its one
 *   property, of type `Any`. If the wrapper owns memory, it is `AutoCloseable`, its
 *   documentation names who closes it, and in `:domain` it's an interface. The sample's
 *   `NativePixels` is that interface, and `SkiaPixelsPool` closes the bitmap once.
 *
 * Whoever takes the object out says what it must be, because `as` is banned (`K-02`):
 * `pixels()` checks that the bitmap is a `Bitmap` and names `:infra-photo:out-decoder` when it
 * isn't.
 *
 * Only `:in-*` and `:out-*` fill or open a wrapper. If a caller hands one in through the facade
 * and `:domain` has its own, the step from one to the other is a function in `:in-facade`, and the
 * root module only calls it: `NativeCanvasHandle.toDomain()` and `PhotoEngine.draw`.
 */
public interface Bitmap {
    public fun close()
}

public interface NativePixels : AutoCloseable {
    public val bitmap: Any
}

internal class SkiaPixelsPool(
    override val bitmap: Bitmap,
) : NativePixels {
    private var isClosed: Boolean = false

    override fun close() {
        if (!isClosed) {
            isClosed = true
            bitmap.close()
        }
    }
}

public class NativeCanvas(
    public val canvas: Any,
)

public class NativeCanvasHandle(
    public val canvas: Any,
)

public fun NativeCanvasHandle.toDomain(): NativeCanvas = NativeCanvas(canvas = canvas)

public fun NativePixels.pixels(): Bitmap =
    checkNotNull(value = bitmap as? Bitmap) { "Not decoded by :infra-photo:out-decoder" }

public class PhotoEngine {
    public fun draw(canvas: NativeCanvasHandle): Boolean {
        val domain = canvas.toDomain()
        return domain.canvas !== Unit
    }
}
