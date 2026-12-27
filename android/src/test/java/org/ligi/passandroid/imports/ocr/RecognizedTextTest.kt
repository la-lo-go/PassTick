package org.ligi.passandroid.imports.ocr

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class RecognizedTextTest {

    @Test
    fun `orders the lines as rows from the top and from the left`() {
        val page = RecognizedText.of(listOf(line("Fila 9", 300, 102), line("Teatro Real", 0, 0), line("Asiento 4", 0, 100)))

        assertThat(page.text).isEqualTo("Teatro Real\nAsiento 4   Fila 9")
    }

    @Test
    fun `joins each label with the value below it`() {
        val page = RecognizedText.of(
            listOf(line("Date", 0, 0), line("Boarding", 200, 0), line("28 MAY", 2, 40), line("13:05", 201, 40)),
        )

        assertThat(page.text).isEqualTo("Date 28 MAY\nBoarding 13:05")
    }

    @Test
    fun `keeps the rows of a tilted photo`() {
        val tilt = 0.1f
        val page = RecognizedText.of(
            listOf(line("Salida", 0, 0), line("Destino", 600, 0), line("Vigo", 0, 40), line("Lugo", 600, 40)).map { it.turned(tilt) },
        )

        assertThat(page.rows.map { row -> row.map(TextCell::text) }).containsExactly(listOf("Salida", "Destino"), listOf("Vigo", "Lugo"))
    }

    private fun line(text: String, left: Int, top: Int) = TextLine(text, TextBox(left.toFloat(), top.toFloat(), 1f, 0f, 100f, 20f))

    private fun TextLine.turned(angle: Float) = copy(
        box = box.copy(
            left = box.left * cos(angle) - box.top * sin(angle),
            top = box.left * sin(angle) + box.top * cos(angle),
            directionX = cos(angle),
            directionY = sin(angle),
        ),
    )
}
