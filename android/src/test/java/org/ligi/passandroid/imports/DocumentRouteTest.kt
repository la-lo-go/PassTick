package org.ligi.passandroid.imports

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** All documents are invented. */
class DocumentRouteTest {

    @Test
    fun `reads labels, with the value in the same text or in the next text`() {
        assertThat(route("Origen: Málaga Centro", "Destino: Fuengirola")).isEqualTo(DocumentRoute("Málaga Centro", "Fuengirola"))
        assertThat(route("From", "Leeds", "To", "York")).isEqualTo(DocumentRoute("Leeds", "York"))
    }

    @Test
    fun `reads two names with a sign or a word between them`() {
        assertThat(route("Madrid Puerta de Atocha - Sevilla")).isEqualTo(DocumentRoute("Madrid Puerta de Atocha", "Sevilla"))
        assertThat(route("London St Pancras to Paris Gare du Nord"))
            .isEqualTo(DocumentRoute("London St Pancras", "Paris Gare du Nord"))
    }

    @Test
    fun `reads airport codes with their cities`() {
        assertThat(route("FRA Frankfurt", "BCN Barcelona")).isEqualTo(DocumentRoute("Frankfurt", "Barcelona"))
        assertThat(route("MAD", "LHR")?.title).isEqualTo("MAD → LHR")
    }

    @Test
    fun `reads two stops with a time`() {
        val rows = listOf(listOf("07:30", "Wien Hbf"), listOf("09:52", "Salzburg Hbf"))

        assertThat(DocumentRoute.find(rows)).isEqualTo(DocumentRoute("Wien Hbf", "Salzburg Hbf"))
    }

    @Test
    fun `a field of the ticket is not a place`() {
        assertThat(route("Coche - Asiento", "Tarifa 3 - Clase 2")).isNull()
    }

    private fun route(vararg cells: String) = DocumentRoute.find(cells.map(::listOf))
}
