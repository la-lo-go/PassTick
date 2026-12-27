package org.ligi.passandroid.imports

import org.ligi.passandroid.imports.DocumentWords.DEADLINE
import org.ligi.passandroid.imports.DocumentWords.START
import org.ligi.passandroid.imports.DocumentWords.STREET
import org.ligi.passandroid.imports.DocumentWords.STRONG_TYPE_WORDS
import org.ligi.passandroid.imports.DocumentWords.TYPE_WORDS
import org.ligi.passandroid.imports.DocumentWords.UNRELATED
import org.ligi.passandroid.imports.DocumentWords.VENUE
import org.ligi.passandroid.imports.ocr.RecognizedText
import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime

/** Reads pass data from the text of a document with fixed rules. It prefers no value to a doubtful value. */
object DocumentTextParser {

    private const val CONTEXT_CHARS = 24
    private const val MAX_PLACE_LENGTH = 70
    /** Keeps the time short for a hostile document. The rules read the start of a line again for each date. */
    private const val MAX_TEXT_LENGTH = 20_000

    private val NAME_AND_CITY = Regex("\\p{Lu}[^,:]{3,40}, \\p{Lu}[\\p{L} ]+")
    private const val STRONG_WORD_WEIGHT = 3
    private val CELL_BREAK = Regex(" {2,}|\t")

    /** [page] is the text that was recognized on the first page. It adds the size of the letters. */
    fun parse(text: String, today: LocalDate, page: RecognizedText = RecognizedText.Empty): DocumentDetails {
        val normalized = text.take(MAX_TEXT_LENGTH).replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ')
        val rows = normalized.lines().map { line -> line.split(CELL_BREAK).map(String::trim).filter(String::isNotEmpty) }
        val type = type(normalized)
        val route = if (type == PassType.BOARDING) DocumentRoute.find(rows) else null
        val title = route?.title ?: title(rows, page, type)
        if (type == PassType.LOYALTY) return DocumentDetails(title = title, type = type)
        val date = date(normalized, type, today)
        return DocumentDetails(
            title = title,
            type = type,
            date = date?.value,
            time = date?.let { time(normalized, it) }.takeIf { type?.expires != true },
            place = (route?.origin ?: venue(rows.flatten())).takeIf { type?.expires != true },
        )
    }

    private fun title(rows: List<List<String>>, page: RecognizedText, type: PassType?): String? {
        val sized = page.rows.flatten().map { SizedText(it.text, it.height) }
        return DocumentTitle.find(sized.ifEmpty { rows.flatten().map { SizedText(it, 1f) } }, type)
    }

    private fun type(text: String): PassType? {
        val scores = PassType.entries.associateWith { type ->
            count(TYPE_WORDS[type], text) + STRONG_WORD_WEIGHT * count(STRONG_TYPE_WORDS[type], text)
        }
        val best = scores.maxOf { it.value }
        // A tie has no clear answer.
        return scores.filterValues { it == best }.keys.singleOrNull()?.takeIf { best > 0 }
    }

    private fun count(words: Regex?, text: String): Int =
        words?.findAll(text)?.map { it.value.lowercase() }?.distinct()?.count() ?: 0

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

    private fun venue(cells: List<String>): String? {
        val names = cells.filter { it.length in 4..MAX_PLACE_LENGTH && it.none(Char::isDigit) && !STREET.containsMatchIn(it) }
        return names.firstOrNull(VENUE::containsMatchIn) ?: names.firstOrNull(NAME_AND_CITY::matches)
    }

    private fun lineBefore(text: String, position: Int): String =
        text.substring(text.lastIndexOf('\n', position - 1) + 1, position)

    private fun sameLine(text: String, first: Int, second: Int): Boolean =
        '\n' !in text.substring(minOf(first, second), maxOf(first, second))
}
