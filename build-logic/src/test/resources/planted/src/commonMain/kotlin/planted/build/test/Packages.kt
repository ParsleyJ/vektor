package planted.build.test

// The names of folders below src hide nothing: these packages are neither what Gradle built nor tests.

internal const val SPOKEN: String = "say \"a\" and \"b\"" // StringShouldBeRawString

internal fun greeting(name: String): String = SPOKEN + name

internal val greeted: String = greeting("a") // NamedCallArguments
