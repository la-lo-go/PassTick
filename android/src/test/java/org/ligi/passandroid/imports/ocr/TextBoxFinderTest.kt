package org.ligi.passandroid.imports.ocr

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.Test

class TextBoxFinderTest {

    @Test
    fun `finds each area of text with a margin around it`() {
        val boxes = boxes { x, y -> x in 10..49 && y in 10..19 || x in 60..89 && y in 60..69 }

        assertThat(boxes).hasSize(2)
        val first = boxes.minBy { it.centerY }
        assertThat(first.centerX).isCloseTo(30f, within(1f))
        assertThat(first.centerY).isCloseTo(15f, within(1f))
        assertThat(first.width).isBetween(41f, 60f)
        assertThat(first.height).isBetween(11f, 30f)
    }

    @Test
    fun `follows the tilt of the text`() {
        // A band that goes down one pixel for each four pixels to the right.
        val box = boxes { x, y -> x in 10..89 && y - x / 4 in 20..29 }.single()

        assertThat(box.directionY / box.directionX).isCloseTo(0.25f, within(0.05f))
    }

    @Test
    fun `ignores spots and areas with a low probability`() {
        assertThat(boxes { x, y -> x == 5 && y == 5 }).isEmpty()
        assertThat(boxes(probability = 0.3f) { x, y -> x in 10..49 && y in 10..19 }).isEmpty()
    }

    private fun boxes(probability: Float = 0.9f, isText: (Int, Int) -> Boolean): List<TextBox> {
        val map = FloatArray(SIDE * SIDE) { if (isText(it % SIDE, it / SIDE)) probability else 0f }
        return TextBoxFinder(map, SIDE, SIDE).boxes()
    }

    private companion object {
        const val SIDE = 100
    }
}
