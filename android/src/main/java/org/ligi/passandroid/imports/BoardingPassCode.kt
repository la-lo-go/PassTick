package org.ligi.passandroid.imports

import org.threeten.bp.LocalDate

/** The mandatory items of the first leg in an IATA Resolution 792 bar coded boarding pass. */
data class BoardingPassCode(
    val passenger: String,
    val bookingReference: String,
    val origin: String,
    val destination: String,
    val flight: String,
    val dayOfYear: Int,
    val seat: String?,
) {
    /** The code stores only the day of the year. */
    fun date(today: LocalDate): LocalDate? = inferYear(today) { year ->
        runCatching { LocalDate.ofYearDay(year, dayOfYear) }.getOrNull()
    }

    /** The texts that tell whose ticket or which flight this is. */
    fun texts(): List<String> = listOfNotNull(
        passenger,
        // The code has the last name first. A person can write the first name first.
        passenger.split('/').reversed().joinToString(" "),
        bookingReference,
        origin,
        destination,
        flight,
        seat,
    )

    companion object {
        private val FIRST_LEG = Regex(
            "^M[1-9](.{20})[E ]([A-Z0-9 ]{7})([A-Z]{3})([A-Z]{3})([A-Z0-9 ]{3})(\\d{4}[A-Z ])(\\d{3})[A-Z ]([0-9A-Z ]{4}).*",
            RegexOption.DOT_MATCHES_ALL,
        )

        fun parse(message: String): BoardingPassCode? {
            val items = FIRST_LEG.matchEntire(message)?.groupValues?.map(String::trim) ?: return null
            val dayOfYear = items[7].toInt()
            if (dayOfYear !in 1..366) return null
            return BoardingPassCode(
                passenger = items[1],
                bookingReference = items[2],
                origin = items[3],
                destination = items[4],
                flight = items[5] + items[6].trimStart('0'),
                dayOfYear = dayOfYear,
                seat = items[8].trimStart('0').takeIf { seat -> seat.any(Char::isDigit) },
            )
        }
    }
}
