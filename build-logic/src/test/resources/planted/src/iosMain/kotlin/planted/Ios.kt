package planted

import platform.Foundation.NSDate
import platform.Foundation.NSUUID

public actual fun platform(name: String, twice: Boolean): String = name + twice

public actual val here: String = "ios"

public actual typealias Moment = NSDate

public actual class Reader {
    public actual fun read(from: String): String = from + NSUUID().UUIDString
}

public fun cast(thing: Any): String = thing as String // UnsafeAs

public fun say(name: String, twice: Boolean) {
    if (twice) println(message = name) // MandatoryBraces
}
