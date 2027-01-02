package planted

// K-08 covers only :domain, so this destructuring outside a domain module is not found.
public fun outsideDomain(pair: Pair<Int, Int>): Int {
    val (first, second) = pair
    return first + second
}
