package com.soundflow.remote

import com.soundflow.remote.model.DeckButton
import com.soundflow.remote.widget.SoundFlowDeckWidgetProvider
import com.soundflow.remote.widget.WidgetCommandDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {

    @Test
    fun maxPinnedButtons_isEight() {
        assertEquals(8, WidgetCommandDispatcher.MAX_WIDGET_PINNED_BUTTONS)
    }

    @Test
    fun resolveGridSpec_handlesOneRowSizes() {
        val w2x1 = SoundFlowDeckWidgetProvider.resolveGridSpec(minWidthDp = 160, minHeightDp = 70)
        assertFalse(w2x1.useTwoRows)
        assertEquals(2, w2x1.colsPerRow)
        assertEquals(2, w2x1.maxSlots)
        assertFalse(w2x1.showSubtitles)

        val w4x1 = SoundFlowDeckWidgetProvider.resolveGridSpec(minWidthDp = 280, minHeightDp = 70)
        assertFalse(w4x1.useTwoRows)
        assertEquals(4, w4x1.colsPerRow)
        assertEquals(4, w4x1.maxSlots)
        assertFalse(w4x1.showSubtitles)
    }

    @Test
    fun resolveGridSpec_handlesTwoRowSizesAndSubtitles() {
        val w2x2 = SoundFlowDeckWidgetProvider.resolveGridSpec(minWidthDp = 160, minHeightDp = 140)
        assertTrue(w2x2.useTwoRows)
        assertEquals(2, w2x2.colsPerRow)
        assertEquals(4, w2x2.maxSlots)
        assertTrue(w2x2.showSubtitles)

        val w3x2 = SoundFlowDeckWidgetProvider.resolveGridSpec(minWidthDp = 250, minHeightDp = 140)
        assertTrue(w3x2.useTwoRows)
        assertEquals(3, w3x2.colsPerRow)
        assertEquals(6, w3x2.maxSlots)
        assertTrue(w3x2.showSubtitles)

        val w4x2 = SoundFlowDeckWidgetProvider.resolveGridSpec(minWidthDp = 320, minHeightDp = 140)
        assertTrue(w4x2.useTwoRows)
        assertEquals(4, w4x2.colsPerRow)
        assertEquals(8, w4x2.maxSlots)
        assertTrue(w4x2.showSubtitles)

        val w4x2Compact = SoundFlowDeckWidgetProvider.resolveGridSpec(minWidthDp = 320, minHeightDp = 115)
        assertTrue(w4x2Compact.useTwoRows)
        assertEquals(4, w4x2Compact.colsPerRow)
        assertEquals(8, w4x2Compact.maxSlots)
        assertFalse(w4x2Compact.showSubtitles)
    }

    @Test
    fun actionSubtitle_coversAllActionTypes() {
        fun subtitle(actionType: String): String =
            WidgetCommandDispatcher.actionSubtitle(DeckButton(id = "id", label = "Pad", actionType = actionType))

        assertEquals("Mute", subtitle("TOGGLE_INPUT_MUTE"))
        assertEquals("Mute", subtitle("TOGGLE_OUTPUT_MUTE"))
        assertEquals("Solo", subtitle("TOGGLE_INPUT_SOLO"))
        assertEquals("FX", subtitle("TOGGLE_INPUT_FX"))
        assertEquals("SFX", subtitle("PLAY_SFX"))
        assertEquals("Parar SFX", subtitle("STOP_ALL_SFX"))
        assertEquals("Mídia", subtitle("MEDIA"))
        assertEquals("Macro", subtitle("MACRO"))
        assertEquals("Rota", subtitle("TOGGLE_ROUTE"))
        assertEquals("Volume", subtitle("SET_INPUT_VOLUME"))
        assertEquals("Volume", subtitle("ADJUST_INPUT_VOLUME"))
        assertEquals("Volume", subtitle("ADJUST_OUTPUT_VOLUME"))
        assertEquals("Preset", subtitle("APPLY_PERSONA"))
        assertEquals("Efeito", subtitle("TOGGLE_DSP_NODE"))
        assertEquals("Atalho", subtitle("UNKNOWN_ACTION"))
    }

    @Test
    fun iconResForKey_mapsAllElevenKeysDistinctlyAndFallsBackToBolt() {
        val keys = listOf(
            "mic",
            "volume",
            "headphones",
            "soundboard",
            "fx",
            "play",
            "next",
            "prev",
            "route",
            "sparkle",
            "bolt",
        )
        val mapped = keys.map { key -> SoundFlowDeckWidgetProvider.iconResForKey(key) }
        mapped.forEach { resId -> assertNotEquals(0, resId) }
        assertEquals(keys.size, mapped.toSet().size)
        assertEquals(
            SoundFlowDeckWidgetProvider.iconResForKey("bolt"),
            SoundFlowDeckWidgetProvider.iconResForKey("non_existent_icon"),
        )
    }
}
