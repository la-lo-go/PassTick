package org.ligi.passandroid.imports

import org.ligi.passandroid.imports.ocr.RecognizedText
import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime

private val END_OF_DAY: LocalTime = LocalTime.of(23, 59)

/** Pass data read from a document. A null value means that the document does not state it clearly. */
data class DocumentDetails(
    val title: String? = null,
    val type: PassType? = null,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val place: String? = null,
    val boardingPass: BoardingPassCode? = null,
) {
    /** The start of the event, or the end of the validity for a type that expires. */
    fun moment(zone: ZoneId): ZonedDateTime? {
        val day = date ?: return null
        val defaultTime = if (type?.expires == true) END_OF_DAY else LocalTime.MIDNIGHT
        return ZonedDateTime.of(day, time ?: defaultTime, zone)
    }
}

/** The date of these types is the last valid day, not the start of an event. */
val PassType.expires: Boolean get() = this == PassType.COUPON || this == PassType.VOUCHER

/**
 * Combines the barcodes, the text layer, and the recognized text of the first page. The text layer is exact, so the
 * recognized text replaces it only when it is empty. The boarding pass code wins because its format is fixed.
 */
fun readDocumentDetails(
    codes: List<DetectedCode>,
    text: String,
    today: LocalDate,
    page: RecognizedText = RecognizedText.Empty,
): DocumentDetails {
    val fromText = DocumentTextParser.parse(text.ifBlank { page.text }, today, page)
    val boardingPass = codes.firstBoardingPass() ?: return fromText
    return fromText.withBoardingPass(boardingPass, today)
}

fun List<DetectedCode>.firstBoardingPass(): BoardingPassCode? = firstNotNullOfOrNull { BoardingPassCode.parse(it.message) }

/** Replaces the data that a boarding pass code states. */
fun DocumentDetails.withBoardingPass(boardingPass: BoardingPassCode, today: LocalDate): DocumentDetails {
    val date = boardingPass.date(today)
    return copy(
        title = "${boardingPass.origin} → ${boardingPass.destination} · ${boardingPass.flight}",
        type = PassType.BOARDING,
        date = date,
        // The code has no time. The text time is safe only when both sources agree on the day.
        time = time.takeIf { this.date == date },
        place = boardingPass.origin,
        boardingPass = boardingPass,
    )
}

/** The first matching year that starts no more than [PAST_DAYS] before today: tickets are imported before use. */
internal fun inferYear(today: LocalDate, dateInYear: (Int) -> LocalDate?): LocalDate? =
    (today.year - 1..today.year + 1)
        .mapNotNull(dateInYear)
        .firstOrNull { !it.isBefore(today.minusDays(PAST_DAYS)) }

private const val PAST_DAYS = 60L
