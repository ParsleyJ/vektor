package planted

// Every line that ends in the name of a rule is found by that rule, and no other line by any.

public expect fun platform(name: String, twice: Boolean = false): String

public expect val here: String

public expect class Moment

public expect class Reader() {
    public fun read(from: String): String
}

public fun useExpected(moment: Moment): String {
    println(message = moment)
    println(message = platform(name = here))
    return platform(here, twice = true) // NamedCallArguments
}

public fun useReader(reader: Reader): String {
    reader.read(from = "a")
    return reader.read("a") // NamedCallArguments
}

public fun nullable(text: String?): String {
    println(message = "text $text") // NullableToStringCall
    println(message = "text ${text.orEmpty()}")
    return text!! // UnsafeCallOnNullableType
}

public fun casts(thing: Any): String {
    println(message = thing as? String)
    println(message = 1 as String) // UnsafeAs UnsafeCast
    return thing as String // UnsafeAs
}
