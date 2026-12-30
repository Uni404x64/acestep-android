package io.github.uni404x64.synthkit404.data

import java.util.Locale

/** Key / meter helpers for the Tune screen, kept free of Compose so they unit-test on the JVM. */
object KeyScale {
    val ROOTS = listOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    val METERS = listOf("2" to "2/4", "3" to "3/4", "4" to "4/4", "6" to "6/8")
    private val ENHARMONIC = mapOf(
        "Db" to "C#", "D#" to "Eb", "Gb" to "F#", "G#" to "Ab", "A#" to "Bb",
        "Cb" to "B", "Fb" to "E", "E#" to "F", "B#" to "C",
    )

    /** "A minor" -> ("A", true); blank or unknown -> (null, false). Accepts "Am", "a min", "F#m", "Db major". */
    fun parse(s: String): Pair<String?, Boolean> {
        val t = s.trim()
        if (t.isEmpty()) return null to false
        val m = Regex("^([A-Ga-g])([#b\u266F\u266D]?)\\s*(.*)$").find(t) ?: return null to false
        val letter = m.groupValues[1].uppercase()
        val acc = when (m.groupValues[2]) { "#", "\u266F" -> "#"; "b", "\u266D" -> "b"; else -> "" }
        val rest = m.groupValues[3].trim().lowercase()
        // Only a mode word may follow the root, so "auto" isn't A + "uto".
        if (rest.isNotEmpty() && rest != "m" && !rest.startsWith("maj") && !rest.startsWith("min")) return null to false
        val minor = rest.startsWith("min") || rest == "m"
        val raw = letter + acc
        val root = ENHARMONIC[raw] ?: raw
        return root.takeIf { it in ROOTS } to minor
    }

    /** Beats-per-bar value -> "3/4"; blank -> null. */
    fun meterLabel(ts: String): String? {
        val n = ts.substringBefore('/').trim()
        return METERS.firstOrNull { it.first == n }?.second ?: n.ifBlank { null }?.let { "$it beats" }
    }

    /** Request values are always written with a dot, whatever the phone's language. */
    fun f1(v: Float): String = String.format(Locale.US, "%.1f", v)
    fun f2(v: Float): String = String.format(Locale.US, "%.2f", v)
}
