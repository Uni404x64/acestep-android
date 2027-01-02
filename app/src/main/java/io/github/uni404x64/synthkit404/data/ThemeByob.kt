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
 * user's custom colors alone. Every number (speed, the four layer opacities, corners,
 * outline width, inset shadow, glow) and the two effect colors are optional too: left
 * out, the user's setting stays. Values past a control's range are clamped.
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
        "surfaceopacity" to "surface_opacity", "inputsopacity" to "inputs_opacity", "inputopacity" to "inputs_opacity",
        "bordersopacity" to "borders_opacity", "borderopacity" to "borders_opacity",
        "borderradius" to "border_radius", "radius" to "border_radius", "cornerradius" to "border_radius",
        "borderwidth" to "border_width",
        "insetshadowblur" to "inset_shadow_blur", "insetshadowspread" to "inset_shadow_spread",
        "insetshadowcolor" to "inset_shadow_color",
        "glowradius" to "glow_radius", "glowopacity" to "glow_opacity", "glowcolor" to "glow_color",
    )

    /** A number key: its UiState field is set through [set], inside [min]..[max]. */
    private class Knob(val key: String, val min: Int, val max: Int, val percent: Boolean, val set: (UiState, Int) -> UiState)

    val KNOBS: List<Pair<String, IntRange>> get() = knobs.map { it.key to (it.min..it.max) }

    private val knobs = listOf(
        Knob("speed", 0, 100, true) { u, v -> u.copy(bgSpeed = v) },
        Knob("panel_opacity", 0, 100, true) { u, v -> u.copy(panelOpacity = v) },
        Knob("surface_opacity", 0, 100, true) { u, v -> u.copy(surfaceOpacity = v) },
        Knob("inputs_opacity", 0, 100, true) { u, v -> u.copy(inputsOpacity = v) },
        Knob("borders_opacity", 0, 100, true) { u, v -> u.copy(bordersOpacity = v) },
        Knob("background_blur", 0, 24, false) { u, v -> u.copy(blurDp = v) },
        Knob("border_radius", 0, 24, false) { u, v -> u.copy(cornerRadius = v) },
        Knob("border_width", 0, 4, false) { u, v -> u.copy(borderWidth = v) },
        Knob("inset_shadow_blur", 0, 24, false) { u, v -> u.copy(insetBlur = v) },
        Knob("inset_shadow_spread", 0, 12, false) { u, v -> u.copy(insetSpread = v) },
        Knob("glow_radius", 0, 24, false) { u, v -> u.copy(glowRadius = v) },
        Knob("glow_opacity", 0, 100, true) { u, v -> u.copy(glowOpacity = v) },
    )

    /** bg has to stay dark: WCAG relative luminance at most this (about #303030; #25003a is 0.007). */
    const val BG_MAX_LUMINANCE = 0.03

    class Parsed(
        val theme: ThemeColors,
        /** Null when the theme names no custom color (the user's stay). Otherwise the whole set. */
        val colors: Map<String, String>?,
        /** Number keys the theme set, clamped: key -> value. */
        val numbers: Map<String, Int>,
        /** inset_shadow_color / glow_color when given: "" = back to default. */
        val insetColor: String?,
        val glowColor: String?,
        /** Fields that were there but unusable, with why, for the toast. */
        val ignored: List<String>,
        /** Notes for the toast that changed nothing, like a bright bg. */
        val notes: List<String> = emptyList(),
    ) {
        val speed: Int? get() = numbers["speed"]
        val panelOpacity: Int? get() = numbers["panel_opacity"]
        val blurDp: Int? get() = numbers["background_blur"]
    }

    val SPEC = """Create a color theme for a dark music generation UI. Return ONLY one JSON object.

Required, hex colors:
- rain: particle/trail color (the animated background elements)
- accent: UI highlight color (buttons, active states, links)
- bg: page background color. It must be dark: relative luminance 0.03 or lower (about as bright as #303030). Deep saturated darks like #25003a are fine.

Optional, hex colors ("" or left out = the app's default):
- panel: glass panel color, behind the cards
- surface: cards and rows on the panels
- inputs: text boxes and fields
- borders: panel, card and field outlines
- text: main text
- text_dim: secondary text and hints

Optional, numbers (left out = the user's current setting):
- speed: background animation speed, 0-100 (percent)
- panel_opacity: how solid the glass panels are, 0-100 (percent)
- surface_opacity: cards and rows, 0-100 (percent)
- inputs_opacity: text boxes and fields, 0-100 (percent)
- borders_opacity: the outlines, 0-100 (percent)
- background_blur: blur of the background animation, 0-24 (dp)
- border_radius: corner rounding of panels, cards, fields and buttons, 0-24 (dp; 3 = sharp)
- border_width: outline width, 0-4 (dp; 0 = no outlines, 1 = hairline)
- inset_shadow_blur: inner shadow softness inside panels, cards and fields, 0-24 (dp; 0 with spread 0 = off)
- inset_shadow_spread: inner shadow thickness, 0-12 (dp)
- glow_radius: outer glow around panels, cards and highlighted buttons, 0-24 (dp; 0 = off)
- glow_opacity: glow strength, 0-100 (percent)

Optional, hex colors for the effects ("" = default):
- inset_shadow_color: inner shadow color (default #000000)
- glow_color: glow color (default: the accent)

Example: {"rain":"#ff00ff","accent":"#ff69b4","bg":"#25003a","panel":"#120022","text":"#f4e8ff","text_dim":"#b89cc8","panel_opacity":70,"surface_opacity":85,"border_radius":3,"border_width":1,"inset_shadow_blur":8,"inset_shadow_spread":3,"glow_radius":10,"glow_opacity":50}

Rules: panel, surface and inputs should stay dark too, and text must be easy to read on them. rain and accent should complement each other. Very low panel, surface or inputs opacity makes text hard to read over the moving background. Colors are hex strings, numbers are plain numbers."""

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
        val numbers = LinkedHashMap<String, Int>()
        for (k in knobs) {
            if (!fields.containsKey(k.key)) continue
            val v = fields[k.key]?.let { number(it, k.percent) }
            if (v == null) { ignored += "${k.key} (not a number, kept yours)"; continue }
            numbers[k.key] = Math.round(v).toInt().coerceIn(k.min, k.max)
        }
        fun effect(key: String): String? {
            if (!fields.containsKey(key)) return null
            val v = fields[key]?.trim().orEmpty()
            if (v.isEmpty()) return ""
            return hex(v) ?: run { ignored += "$key (not a hex color, kept yours)"; null }
        }
        val notes = ArrayList<String>()
        if (luminance(theme.bg) > BG_MAX_LUMINANCE) notes += "bg is brighter than the dark limit, text may be hard to read"
        Parsed(
            theme = theme,
            colors = colors,
            numbers = numbers,
            insetColor = effect("inset_shadow_color"),
            glowColor = effect("glow_color"),
            ignored = ignored,
            notes = notes,
        )
    }.getOrNull()

    fun apply(ui: UiState, t: Parsed): UiState {
        var u = ui.copy(
            customTheme = t.theme,
            themeId = "custom",
            customColors = t.colors ?: ui.customColors,
            insetColor = t.insetColor ?: ui.insetColor,
            glowColor = t.glowColor ?: ui.glowColor,
        )
        for (k in knobs) t.numbers[k.key]?.let { u = k.set(u, it) }
        return u
    }

    /** WCAG relative luminance of a hex color, 0 (black) to 1 (white). */
    fun luminance(hexColor: String): Double {
        val h = hex(hexColor)?.removePrefix("#") ?: return 0.0
        val rgb = when (h.length) {
            3 -> h.map { "$it$it" }.joinToString("")
            8 -> h.substring(2)
            else -> h
        }
        fun ch(i: Int): Double {
            val c = rgb.substring(i, i + 2).toInt(16) / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(0) + 0.7152 * ch(2) + 0.0722 * ch(4)
    }
}
