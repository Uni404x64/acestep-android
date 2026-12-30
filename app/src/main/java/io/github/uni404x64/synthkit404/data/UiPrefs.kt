package io.github.uni404x64.synthkit404.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Look-and-feel settings from the Customize panel, plus small UI memory. */
@Serializable
data class UiState(
    val firstRunDone: Boolean = false,
    val themeId: String = "midnight",
    val light: Boolean = false,
    /** BYOB custom theme: rain / accent / bg as #RRGGBB. */
    val customTheme: ThemeColors? = null,
    val bgMode: String = "neural", // neural | matrix
    val bgOn: Boolean = true,
    val bgSpeed: Int = 50, // 0..100
    val nodeCount: Int = 40,
    val nodeBrightness: Int = 85, // 0..100
    val connRange: Int = 140, // dp
    val panelOpacity: Int = 82, // 30..100
    val blurDp: Int = 0, // 0..24, background canvas only
    /** Overrides for panel, text, text2, border, surface, input. */
    val customColors: Map<String, String> = emptyMap(),
    val autoPlay: Boolean = false,
    val byobIncludeSettings: Boolean = true,
    /** Phone → Engine: "Allow engine overrides in BYOB (Advanced)". Off = engine fields are reported and ignored. */
    val byobEngine: Boolean = false,
    val lastByob: String = "",
    val collapsedCategories: Set<String> = emptySet(),
    val favoriteTracks: Set<String> = emptySet(),
    val listenedTracks: Set<String> = emptySet(),
)

@Serializable
data class ThemeColors(val rain: String, val accent: String, val bg: String)

class UiPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<UiState> = _state.asStateFlow()
    val value: UiState get() = _state.value

    fun update(block: (UiState) -> UiState) {
        val next = block(_state.value)
        if (next == _state.value) return
        _state.value = next
        prefs.edit().putString("state", json.encodeToString(next)).apply()
    }

    private fun load(): UiState = prefs.getString("state", null)
        ?.let { runCatching { json.decodeFromString<UiState>(it) }.getOrNull() }
        ?: UiState()
}
