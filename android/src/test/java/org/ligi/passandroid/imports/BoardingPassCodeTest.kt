package org.ligi.passandroid.imports

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime

class BoardingPassCodeTest {

    private val message = "M1GARCIA LOPEZ/ANA    EK7PQ2M MADLHRIB 3166 073Y012A0045 100"

    @Test
    fun `reads the mandatory items of the first leg`() {
        val code = requireNotNull(BoardingPassCode.parse(message))

        assertThat(code.passenger).isEqualTo("GARCIA LOPEZ/ANA")
        assertThat(code.bookingReference).isEqualTo("K7PQ2M")
        assertThat(code.origin).isEqualTo("MAD")
        assertThat(code.destination).isEqualTo("LHR")
        assertThat(code.flight).isEqualTo("IB3166")
        assertThat(code.seat).isEqualTo("12A")
    }

    @Test
    fun `infers the year that the code does not store`() {
        val code = requireNotNull(BoardingPassCode.parse(message))

        assertThat(code.date(LocalDate.of(2026, 12, 26))).isEqualTo(LocalDate.of(2027, 3, 14))
        assertThat(code.date(LocalDate.of(2027, 3, 14))).isEqualTo(LocalDate.of(2027, 3, 14))
        assertThat(code.date(LocalDate.of(2027, 4, 1))).isEqualTo(LocalDate.of(2027, 3, 14))
    }

    @Test
    fun `ignores codes with another format`() {
        assertThat(BoardingPassCode.parse("https://example.com/ticket/M1")).isNull()
        assertThat(BoardingPassCode.parse("")).isNull()
        assertThat(BoardingPassCode.parse(message.replace(" 073Y", " 400Y"))).isNull()
    }

    @Test
    fun `a boarding pass without a seat has no seat`() {
        val code = requireNotNull(BoardingPassCode.parse(message.replace("012A", "INF ")))

        assertThat(code.seat).isNull()
    }

    @Test
    fun `the code sets the day and the text adds the time`() {
        val codes = listOf(DetectedCode(PassBarCodeFormat.AZTEC, message))
        val text = "IBERIA\nTarjeta de embarque\nFecha\n14MAR27\nHora límite embarque\n07:35\nSalida\n08:10"

        val details = readDocumentDetails(codes, text, LocalDate.of(2026, 12, 26))

        assertThat(details.title).isEqualTo("MAD → LHR · IB3166")
        assertThat(details.type).isEqualTo(PassType.BOARDING)
        assertThat(details.date).isEqualTo(LocalDate.of(2027, 3, 14))
        assertThat(details.time).isEqualTo(LocalTime.of(8, 10))
        assertThat(details.place).isEqualTo("MAD")
    }

    @Test
    fun `a time of another day is not used`() {
        val codes = listOf(DetectedCode(PassBarCodeFormat.AZTEC, message))

        val details = readDocumentDetails(codes, "Salida 15/03/2027 08:10", LocalDate.of(2026, 12, 26))

        assertThat(details.date).isEqualTo(LocalDate.of(2027, 3, 14))
        assertThat(details.time).isNull()
    }
}
