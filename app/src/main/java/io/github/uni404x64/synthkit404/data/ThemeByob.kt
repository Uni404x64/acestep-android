package io.github.uni404x64.synthkit404.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The Customize panel's BYOB theme: a chatbot's JSON for the whole drawer. rain, accent
 * and bg are required, as they always were (old 3-key themes still apply as before). The
 * six custom colors are optional: a theme that names any of them sets all six, the ones
 * it leaves out or blanks going back to default; a theme that names none leaves the
 * user's custom colors alone. speed, panel_opacity and background_blur are optional too:
 * left out, the user's setting stays. Values past a control's range are clamped.
 */
object ThemeByob {
    /** JSON key -> key in [UiState.customColors], and the Customize label. */
    val COLOR_KEYS = listOf(
        Triple("panel", "panel", "Panel"),
        Triple("surface", "surface", "Surface"),
        Triple("inputs", "input", "Inputs"),
        Triple("borders", "border", "Borders"),
        Triple("text", "text", "Text"),
        Triple("text_dim", "text2", "Text Dim"),
    )
    /** Spellings a bot may use instead, by the key they stand for. */
    private val ALIASES = mapOf(
        "input" to "inputs", "border" to "borders", "text2" to "text_dim", "textdim" to "text_dim",
        "panelopacity" to "panel_opacity", "opacity" to "panel_opacity",
        "backgroundblur" to "background_blur", "blur" to "background_blur",
    )

    const val SPEED_MIN = 0
    const val SPEED_MAX = 100
    const val OPACITY_MIN = 30
    const val OPACITY_MAX = 100
    const val BLUR_MIN = 0
    const val BLUR_MAX = 24

    class Parsed(
        val theme: ThemeColors,
        /** Null when the theme names no custom color (the user's stay). Otherwise the whole set. */
        val colors: Map<String, String>?,
        val speed: Int?,
        val panelOpacity: Int?,
        val blurDp: Int?,
        /** Fields that were there but unusable, with why, for the toast. */
        val ignored: List<String>,
    )

    val SPEC = """Create a color theme for a dark music generation UI. Return ONLY one JSON object.

Required, hex colors:
- rain: particle/trail color (the animated background elements)
- accent: UI highlight color (buttons, active states, links)
- bg: page background color (should be very dark, near-black)

Optional, hex colors ("" or left out = the app's default):
- panel: glass panel color, behind the cards
- surface: cards and rows on the panels
- inputs: text boxes and fields
- borders: panel and card outlines
- text: main text
- text_dim: secondary text and hints

Optional, numbers (left out = the user's current setting):
- speed: background animation speed, 0-100 (percent)
- panel_opacity: how solid the glass panels are, 30-100 (percent)
- background_blur: blur of the background animation, 0-24 (dp)

Example: {"rain":"#ff00ff","accent":"#ff69b4","bg":"#0a0015","panel":"#120022","text":"#f4e8ff","text_dim":"#b89cc8","speed":40,"panel_opacity":80,"background_blur":6}

Rules: bg must be very dark (#000-#1a range). panel, surface and inputs should stay dark too, and text must be easy to read on them. rain and accent should complement each other. Colors are hex strings, numbers are plain numbers."""

    fun hex(s: String?): String? {
        val h = s?.trim()?.removePrefix("#") ?: return null
        if (h.length !in listOf(3, 6, 8) || h.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
        return "#" + h.lowercase()
    }

    /** "60", "60%", 0.6 (a fraction) -> 60; "12dp" -> 12. */
    private fun number(raw: String, percent: Boolean): Double? {
        val t = raw.trim().lowercase().removeSuffix("%").removeSuffix("dp").removeSuffix("px").trim()
        val v = t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        return if (percent && t.contains('.') && v > 0.0 && v <= 1.0) v * 100.0 else v
    }

    fun parse(raw: String): Parsed? = runCatching {
        var s = raw.trim()
        Regex("```[a-zA-Z]*\\s*([\\s\\S]*?)```").find(s)?.let { s = it.groupValues[1].trim() }
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a >= 0 && b > a) s = s.substring(a, b + 1)
        s = s.replace('\'', '"').replace(Regex("""([{,]\s*)(\w+)\s*:"""), "$1\"$2\":")
        val obj = Json.parseToJsonElement(s).jsonObject
        val fields = HashMap<String, String?>()
        for ((k, v) in obj) {
            val n = k.lowercase().trim().replace(' ', '_').replace('-', '_')
            val key = ALIASES[n.replace("_", "")] ?: ALIASES[n] ?: n
            fields[key] = (v as? JsonPrimitive)?.contentOrNull
        }
        val theme = ThemeColors(
            rain = hex(fields["rain"]) ?: return null,
            accent = hex(fields["accent"]) ?: return null,
            bg = hex(fields["bg"]) ?: return null,
        )
        val ignored = ArrayList<String>()
        val named = COLOR_KEYS.filter { fields.containsKey(it.first) }
        val colors: Map<String, String>? = if (named.isEmpty()) null else buildMap<String, String> {
            for ((json, store, _) in COLOR_KEYS) {
                val v = fields[json]?.trim().orEmpty()
                if (v.isEmpty()) continue
                val h = hex(v)
                if (h != null) put(store, h) else ignored += "$json (not a hex color, left at default)"
            }
        }
        fun int(key: String, min: Int, max: Int, percent: Boolean): Int? {
            if (!fields.containsKey(key)) return null
            val v = fields[key]?.let { number(it, percent) }
            if (v == null) { ignored += "$key (not a number, kept yours)"; return null }
            return Math.round(v).toInt().coerceIn(min, max)
        }
        Parsed(
            theme = theme,
            colors = colors,
            speed = int("speed", SPEED_MIN, SPEED_MAX, true),
            panelOpacity = int("panel_opacity", OPACITY_MIN, OPACITY_MAX, true),
            blurDp = int("background_blur", BLUR_MIN, BLUR_MAX, false),
            ignored = ignored,
        )
    }.getOrNull()

    fun apply(ui: UiState, t: Parsed): UiState = ui.copy(
        customTheme = t.theme,
        themeId = "custom",
        customColors = t.colors ?: ui.customColors,
        bgSpeed = t.speed ?: ui.bgSpeed,
        panelOpacity = t.panelOpacity ?: ui.panelOpacity,
        blurDp = t.blurDp ?: ui.blurDp,
    )
}
