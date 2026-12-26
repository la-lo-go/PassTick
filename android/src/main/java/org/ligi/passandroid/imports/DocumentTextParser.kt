package org.ligi.passandroid.imports

import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime

/** Reads pass data from the text of a document with fixed rules. It prefers no value to a doubtful value. */
object DocumentTextParser {

    private const val CONTEXT_CHARS = 24
    private const val MAX_PLACE_LENGTH = 70
    /** Keeps the time short for a hostile document. The rules read the start of a line again for each date. */
    private const val MAX_TEXT_LENGTH = 20_000

    private val TYPE_WORDS: Map<PassType, Regex> = linkedMapOf(
        PassType.BOARDING to words(
            "boarding|embarque|embarquement|airways|airlines|bordkarte|imbarco|flight|vuelo|vol|gate|billete|tren|train|bahn|ice|bahnhof|hbf|treno|" +
                "carrozza|coche|andén|platform|estación|gleis|autobús|autobuses|bus|flixbus|renfe|ferry|seat|asiento",
        ),
        PassType.COUPON to words("cupón|coupon|cupom|gutschein|voucher code|descuento|discount|rabatt|\\d+ ?% off|-\\d+ ?%|oferta"),
        PassType.VOUCHER to words("gift card|tarjeta regalo|geschenkkarte|carte cadeau|gift code|cheque regalo"),
        PassType.LOYALTY to words(
            "socio|socia|member|membership|membership card|loyalty|puntos|club card|fidelidad|tarjeta cliente|member since|" +
                "socio desde|family",
        ),
        PassType.EVENT to words(
            "entrada|entradas|concierto|concert|gira|tour|festival|teatro|teatre|theatre|theater|théâtre|comédie|salle|ópera|opera|opéra|cine|cinema|película|sesión|" +
                "butaca|fila|row|platea|museo|museum|musée|estadio|stadium|partido|puertas|doors|show|admission|visita|" +
                "conference|admit|sala|abono|reihe|parkett",
        ),
        PassType.GENERIC to words(
            "factura|invoice|rechnung|parking|aparcamiento|reserva|booking confirmation|check-out|hotel|pista",
        ),
    )

    // A date or time after one of these words is not the moment when the pass is used.
    private val UNRELATED = words(
        "compra|comprado|comprada|emitido|emitida|emisión|emesso|issued|pedido|ordered|order date|gebucht|booked|venta|cargo|" +
            "factura|periodo|período|desde|since|purchased|purchase date|check-in realizado|nacimiento|birth|" +
            "return|vuelta|regreso|check-out|cierra|vencimiento",
    )
    private val DEADLINE = words(
        "puertas|doors|límite|limite|closes|embarque|boarding|llegada|arrives|arrival|arrivo|ankunft|hasta|until|presentación",
    )
    private val START = words("salida|departs|departure|partenza|abfahrt|ab|inicio|start|starts|show|hora|entry|sesión|comienzo|ore")
    private val VENUE = words(
        "teatro|teatre|theatre|theater|théâtre|comédie|sala|estadio|stadium|auditorio|auditorium|arena|museo|museum|musée|palacio|palau|" +
            "pabellón|cinesa|cines|cinema|centro|center|centre|campus|hotel|alhambra|parc|parque|recinto|hall|" +
            "estación|station|hbf|aeropuerto|airport|bahnhof",
    )
    private val STREET = Regex("(?i)^(c/|calle|avda|avenida|plaza|paseo|rue|via |la rambla)|\\d+(st|nd|rd|th) street|\\b\\d{5}\\b")

    fun parse(text: String, today: LocalDate): DocumentDetails {
        val normalized = text.take(MAX_TEXT_LENGTH).replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ')
        val type = type(normalized)
        if (type == PassType.LOYALTY) return DocumentDetails(type = type)
        val date = date(normalized, type, today)
        return DocumentDetails(
            type = type,
            date = date?.value,
            time = date?.let { time(normalized, it) }.takeIf { type?.expires != true },
            place = place(normalized).takeIf { type?.expires != true },
        )
    }

    private fun type(text: String): PassType? {
        val scores = TYPE_WORDS.mapValues { (_, words) -> words.findAll(text).map { it.value.lowercase() }.distinct().count() }
        val best = scores.maxOf { it.value }
        // A tie has no clear answer.
        return scores.filterValues { it == best }.keys.singleOrNull()?.takeIf { best > 0 }
    }

    private fun date(text: String, type: PassType?, today: LocalDate): Located<LocalDate>? {
        val candidates = DocumentDates.dates(text, today).filterNot { UNRELATED.containsMatchIn(lineBefore(text, it.range.first)) }
        return if (type?.expires == true) candidates.maxByOrNull { it.value } else candidates.firstOrNull()
    }

    private fun time(text: String, date: Located<LocalDate>): LocalTime? {
        val times = DocumentDates.times(text)
        val ranked = times.mapIndexedNotNull { index, time ->
            val previousEnd = times.getOrNull(index - 1)?.range?.last?.plus(1) ?: 0
            val context = text.substring(maxOf(previousEnd, time.range.first - CONTEXT_CHARS, 0), time.range.first)
            if (UNRELATED.containsMatchIn(lineBefore(text, time.range.first))) return@mapIndexedNotNull null
            time to rank(context, sameLine(text, date.range.first, time.range.first))
        }
        return ranked.maxByOrNull { it.second }?.first?.value
    }

    private fun rank(context: String, onDateLine: Boolean): Int {
        val label = if (START.containsMatchIn(context)) 2 else 0
        val deadline = if (DEADLINE.containsMatchIn(context)) -3 else 0
        return label + deadline + if (onDateLine) 1 else 0
    }

    private fun place(text: String): String? = text.lineSequence()
        .map(String::trim)
        .filter { it.length in 4..MAX_PLACE_LENGTH && VENUE.containsMatchIn(it) && !STREET.containsMatchIn(it) }
        .firstOrNull { line -> line.none(Char::isDigit) }

    private fun lineBefore(text: String, position: Int): String =
        text.substring(text.lastIndexOf('\n', position - 1) + 1, position)

    private fun sameLine(text: String, first: Int, second: Int): Boolean =
        '\n' !in text.substring(minOf(first, second), maxOf(first, second))

    private fun words(alternatives: String) =
        Regex("(?<![\\p{L}\\d])(?:$alternatives)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
}
