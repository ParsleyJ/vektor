package planted

// the same name as in commonMain, which Kotlin allows
private const val WEEK: Int = 5

public fun desktopCalls(): String {
    println(message = platform(name = here))
    println(message = Reader().twice(from = here.repeat(n = WEEK)))
    println(message = Greeting.of("Ada", 1))
    return Reader().twice(here) // NamedCallArguments
}
