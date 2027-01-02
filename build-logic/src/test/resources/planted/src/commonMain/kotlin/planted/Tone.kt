package planted

public enum class Tone { A, B, C, D, E, F, G, H, I, J, K, L, M, N, O, P }

/** A branch that is one expression doesn't count (`ignoreSimpleWhenEntries`, GL-01). */
public fun simpleTones(tone: Tone): String =
    when (tone) {
        Tone.A -> "a"
        Tone.B -> "b"
        Tone.C -> "c"
        Tone.D -> "d"
        Tone.E -> "e"
        Tone.F -> "f"
        Tone.G -> "g"
        Tone.H -> "h"
        Tone.I -> "i"
        Tone.J -> "j"
        Tone.K -> "k"
        Tone.L -> "l"
        Tone.M -> "m"
        Tone.N -> "n"
        Tone.O -> "o"
        Tone.P -> "p"
    }

public fun blockTones(tone: Tone): String = // CyclomaticComplexMethod
    when (tone) {
        Tone.A -> {
            "a"
        }

        Tone.B -> {
            "b"
        }

        Tone.C -> {
            "c"
        }

        Tone.D -> {
            "d"
        }

        Tone.E -> {
            "e"
        }

        Tone.F -> {
            "f"
        }

        Tone.G -> {
            "g"
        }

        Tone.H -> {
            "h"
        }

        Tone.I -> {
            "i"
        }

        Tone.J -> {
            "j"
        }

        Tone.K -> {
            "k"
        }

        Tone.L -> {
            "l"
        }

        Tone.M -> {
            "m"
        }

        Tone.N -> {
            "n"
        }

        Tone.O -> {
            "o"
        }

        Tone.P -> {
            "p"
        }
    }
