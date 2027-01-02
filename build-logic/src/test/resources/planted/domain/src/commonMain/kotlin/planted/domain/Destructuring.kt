package planted.domain

public class Destructuring {
    public fun size(pair: Pair<Int, Int>): Int {
        val (width, height) = pair // DomainDestructuring
        return width + height
    }
}
