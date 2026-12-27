package org.ligi.passandroid.imports

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime

/** All documents are invented. */
class DocumentTextParserTest {

    private val today = LocalDate.of(2026, 12, 26)

    private fun parse(text: String) = DocumentTextParser.parse(text, today)

    @Test
    fun `prefers the start time to the door time`() {
        val details = parse(
            "VETUSTA MORLA\nMovistar Arena, Madrid\nViernes 18 de junio de 2027\nApertura de puertas: 20:00 h\n" +
                "Inicio: 21:30 h\nFila 14\nPedido 2026-11-30.",
        )

        assertThat(details.type).isEqualTo(PassType.EVENT)
        assertThat(details.date).isEqualTo(LocalDate.of(2027, 6, 18))
        assertThat(details.time).isEqualTo(LocalTime.of(21, 30))
        assertThat(details.place).isEqualTo("Movistar Arena, Madrid")
    }

    @Test
    fun `a date without a year uses the next matching day and ignores the purchase date`() {
        val details = parse("Carolina Durante\nVIE 12 FEB\nSala Capitol\nPuertas 20:00 · Show 21:00\nComprado el 02/12/2026")

        assertThat(details.date).isEqualTo(LocalDate.of(2027, 2, 12))
        assertThat(details.time).isEqualTo(LocalTime.of(21, 0))
        assertThat(details.place).isEqualTo("Sala Capitol")
    }

    @Test
    fun `a weekday selects the month-first order`() {
        val monthFirst = parse("Walter Kerr Theatre\nSat 11/06/2027 8PM\nROW K")
        val dayFirst = parse("Walter Kerr Theatre\nFri 11/06/2027 8PM\nROW K")

        assertThat(monthFirst.date).isEqualTo(LocalDate.of(2027, 11, 6))
        assertThat(monthFirst.time).isEqualTo(LocalTime.of(20, 0))
        assertThat(dayFirst.date).isEqualTo(LocalDate.of(2027, 6, 11))
    }

    @Test
    fun `reads dates in several languages`() {
        val dates = mapOf(
            "Divendres 29 de gener de 2027, 19.30 h" to LocalDate.of(2027, 1, 29),
            "Vendredi 5 mars 2027 à 20h30" to LocalDate.of(2027, 3, 5),
            "Samstag, 10. April 2027, 18.00 Uhr" to LocalDate.of(2027, 4, 10),
            "sabato 12 giugno 2027 ore 20:00" to LocalDate.of(2027, 6, 12),
            "Thursday, February 25, 2027 from 6:30 PM" to LocalDate.of(2027, 2, 25),
            "3, 4 y 5 de junio de 2027" to LocalDate.of(2027, 6, 3),
            "1 December 2036" to LocalDate.of(2036, 12, 1),
            "2027-06-18" to LocalDate.of(2027, 6, 18),
        )

        dates.forEach { (text, date) -> assertThat(parse(text).date).describedAs(text).isEqualTo(date) }
    }

    @Test
    fun `a number on the line above is not part of a date`() {
        assertThat(parse("Pista 3\nmar 12 ene 2027\n19:00 - 20:30").date).isEqualTo(LocalDate.of(2027, 1, 12))
    }

    @Test
    fun `a coupon expires at the end of its last day`() {
        val details = parse("Lidl Plus\nCupón -20%\nDel 01/03/2027 al 07/03/2027")
        val zone = ZoneId.of("Europe/Madrid")

        assertThat(details.type).isEqualTo(PassType.COUPON)
        assertThat(details.moment(zone)).isEqualTo(ZonedDateTime.of(2027, 3, 7, 23, 59, 0, 0, zone))
    }

    @Test
    fun `a loyalty card has no date`() {
        val details = parse("DECATHLON\nTarjeta de socio\nPuntos: 320\nMiembro desde 14/06/2018")

        assertThat(details).isEqualTo(DocumentDetails(title = "DECATHLON", type = PassType.LOYALTY))
    }

    @Test
    fun `text without pass data gives no details`() {
        assertThat(parse("")).isEqualTo(DocumentDetails())
        assertThat(parse("Lorem ipsum 99/99/2027 45:90")).isEqualTo(DocumentDetails())
    }
}
