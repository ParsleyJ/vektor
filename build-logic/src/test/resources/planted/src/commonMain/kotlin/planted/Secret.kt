package planted

public sealed interface Secret

public data object Open : Secret

private data object Hidden : Secret

/** In this file the private subtype can be named. */
public fun known(secret: Secret): Int =
    when (secret) {
        is Open -> 1
        else -> 0 // SealedWhenElse
    }
