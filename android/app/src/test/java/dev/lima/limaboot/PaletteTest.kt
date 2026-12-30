package dev.lima.limaboot

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

/** WCAG 2.2 contrast for every pair the screens use. Text aims for AAA, because a TV is read from a couch. */
class PaletteTest {
    private fun contrast(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + .05f) / (low + .05f)
    }

    private fun check(least: Float, inks: List<Color>, grounds: List<Color>) {
        for (ink in inks) for (ground in grounds) {
            val ratio = contrast(ink, ground)
            assertTrue("$ink on $ground is $ratio", ratio >= least)
        }
    }

    private val grounds = listOf(Color.Black, card, raised)

    @Test fun textIsReadableOnEverySurface() = check(7f, listOf(Color.White, ash) + Tone.entries.map { it.ink } + coral, grounds)

    @Test fun filledButtonsKeepDarkText() = check(7f, listOf(Color.Black), listOf(sky, coral))

    @Test fun controlEdgesAndDisabledLabelsStayVisible() = check(4.5f, listOf(steel), grounds)

    /** Color is a second signal. The shape and the words must tell the states apart without it. */
    @Test fun everyToneHasItsOwnShapeAndWords() {
        assertEquals(Tone.entries.size, Tone.entries.map { it.symbol }.toSet().size)
        assertEquals(Tone.entries.size, Tone.entries.map { it.label }.toSet().size)
    }
}
