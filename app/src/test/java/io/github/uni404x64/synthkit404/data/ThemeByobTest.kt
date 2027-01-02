package io.github.uni404x64.synthkit404.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeByobTest {
    private val mine = UiState(customColors = mapOf("text" to "#ffffff"), bgSpeed = 70, panelOpacity = 60, blurDp = 4)

    @Test fun anOldThreeKeyThemeStillApplies() {
        val t = ThemeByob.parse("""{"rain":"#ff00ff","accent":"#FF69B4","bg":"#0a0015"}""")!!
        val ui = ThemeByob.apply(mine, t)
        assertEquals(ThemeColors("#ff00ff", "#ff69b4", "#0a0015"), ui.customTheme)
        assertEquals("custom", ui.themeId)
        // names no custom color or knob: the user's stay
        assertEquals(mapOf("text" to "#ffffff"), ui.customColors)
        assertEquals(70, ui.bgSpeed); assertEquals(60, ui.panelOpacity); assertEquals(4, ui.blurDp)
    }

    @Test fun aFullThemeSetsTheWholeDrawer() {
        val t = ThemeByob.parse("""Here you go:
```json
{"rain":"#00ffaa","accent":"#ffd700","bg":"#000d0f","panel":"#07121a","surface":"0e1a22","inputs":"#0a141c",
 "borders":"#1f3a44","text":"#e8fff8","text_dim":"#9cc2b8","speed":"35%","panel_opacity":0.9,"background_blur":"12dp"}
```""")!!
        val ui = ThemeByob.apply(mine, t)
        assertEquals(mapOf("panel" to "#07121a", "surface" to "#0e1a22", "input" to "#0a141c", "border" to "#1f3a44",
            "text" to "#e8fff8", "text2" to "#9cc2b8"), ui.customColors)
        assertEquals(35, ui.bgSpeed); assertEquals(90, ui.panelOpacity); assertEquals(12, ui.blurDp)
        assertTrue(t.ignored.isEmpty())
    }

    @Test fun namedColorsReplaceTheSetAndBlanksGoBackToDefault() {
        val ui = ThemeByob.apply(mine, ThemeByob.parse("""{"rain":"#fff","accent":"#0f0","bg":"#000","panel":"#111111","text":""}""")!!)
        assertEquals(mapOf("panel" to "#111111"), ui.customColors)
    }

    @Test fun badValuesAreClampedOrSkipped() {
        val t = ThemeByob.parse("""{rain:'#ff0000',accent:'#00ff00',bg:'#000000',border:'red',speed:250,panel_opacity:5,background_blur:-3,Text_Dim:'#abcdef'}""")!!
        val ui = ThemeByob.apply(mine, t)
        assertEquals(100, ui.bgSpeed); assertEquals(30, ui.panelOpacity); assertEquals(0, ui.blurDp)
        assertEquals(mapOf("text2" to "#abcdef"), ui.customColors)
        assertTrue(t.ignored.any { it.startsWith("borders") })
        val n = ThemeByob.parse("""{"rain":"#fff","accent":"#0f0","bg":"#000","speed":"fast"}""")!!
        assertEquals(70, ThemeByob.apply(mine, n).bgSpeed)
        assertTrue(n.ignored.any { it.startsWith("speed") })
    }

    @Test fun theThreeRequiredColorsStayRequired() {
        assertNull(ThemeByob.parse("""{"rain":"#fff","accent":"#0f0"}"""))
        assertNull(ThemeByob.parse("""{"rain":"#fff","accent":"#0f0","bg":"black"}"""))
        assertNull(ThemeByob.parse("not json"))
    }

    @Test fun theSpecListsEveryKey() {
        listOf("rain", "accent", "bg", "panel", "surface", "inputs", "borders", "text", "text_dim", "speed", "panel_opacity",
            "background_blur").forEach { assertTrue(it, ThemeByob.SPEC.contains(it)) }
    }
}
