package planted

public sealed interface Shape

public data object Round : Shape

public data class Box(
    val side: Int,
) : Shape,
    Named

public enum class Kind { ONE, TWO }

public fun sealedTypes(
    shape: Shape,
    maybe: Shape?,
    thing: Any,
) {
    when (shape) {
        is Box -> println(message = shape.side)
        else -> Unit // SealedWhenElse
    }
    val side =
        when (val found = maybe) {
            is Box -> found.side
            else -> 0 // SealedWhenElse
        }
    println(message = side)
    if (thing is Shape) {
        when (thing) {
            is Box -> println(message = thing.side)
            else -> println(message = thing) // SealedWhenElse
        }
    }
}

public interface Named

public fun alsoSealed(named: Named) {
    if (named is Shape) {
        when (named) {
            is Box -> println(message = named.side)
            else -> Unit // SealedWhenElse
        }
    }
}

/** Nobody outside its file can name `Hidden`, so the compiler demands an `else`. */
public fun notAllNamed(secret: Secret): Int =
    when (secret) {
        is Open -> 1
        else -> 0
    }

public fun otherTypes(
    shape: Shape,
    kind: Kind,
    thing: Any,
): Int {
    when (shape) {
        is Box -> {
            println(message = shape.side)
            println(message = shape)
        }

        is Round -> Unit
    }
    when (kind) {
        Kind.ONE -> println(message = kind)
        else -> Unit
    }
    return when (thing) {
        is Box -> thing.side
          else -> 0
    }
}
