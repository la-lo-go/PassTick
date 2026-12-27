package org.ligi.passandroid.imports

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.ligi.passandroid.model.pass.PassType

class DocumentTitleTest {

    @Test
    fun `uses the largest name`() {
        val texts = listOf(SizedText("Gira de invierno", 20f), SizedText("LA HABITACIÓN ROJA", 60f), SizedText("Fila 4", 90f))

        assertThat(DocumentTitle.find(texts, PassType.EVENT)).isEqualTo("LA HABITACIÓN ROJA")
    }

    @Test
    fun `prefers the event to a venue with larger letters`() {
        val texts = listOf(SizedText("Teatro Real", 50f), SizedText("Carmen", 40f))

        assertThat(DocumentTitle.find(texts, PassType.EVENT)).isEqualTo("Carmen")
        assertThat(DocumentTitle.find(texts.take(1), PassType.EVENT)).isEqualTo("Teatro Real")
    }

    @Test
    fun `ignores amounts, sellers, and kinds of document`() {
        val texts = listOf("25,00 €", "Ticketmaster", "Tarjeta regalo", "Calle Mayor 3").map { SizedText(it, 30f) }

        assertThat(DocumentTitle.find(texts, PassType.VOUCHER)).isNull()
    }
}
