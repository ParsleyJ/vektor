package planted

import kotlin.math.abs

// A comment may be as long as a line of code may be, and this one is longer than that, so its author has to break it. // LongComments
// A link stays whole: https://kotlinlang.org/docs/multiplatform/multiplatform-discover-project.html#source-sets-and-the-dependencies

/**
 * The same goes for a comment on a declaration, however good the reasons are that it gives for its own great length. // LongComments
 */
public val longTexts: List<String> =
    listOf(
        "short",
        "A line that holds only a string may be as long as it likes, because a string that somebody has cut up can't be searched for.",
    )

public fun longLine(text: String): String = text.replace(oldValue = "a", newValue = "b").replace(oldValue = "c", newValue = "d")
