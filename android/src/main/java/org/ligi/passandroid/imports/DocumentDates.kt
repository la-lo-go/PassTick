package org.ligi.passandroid.imports

import org.threeten.bp.DayOfWeek
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime

/** A value and its position in the text. */
internal data class Located<T>(val value: T, val range: IntRange)

internal object DocumentDates {

    private const val WORD_START = "(?<![\\p{L}\\d])"
    private const val WORD_END = "(?![\\p{L}\\d])"

    // English, Spanish, Catalan, French, German, Italian, and Portuguese names, by month.
    private val MONTHS: Map<String, Int> = listOf(
        "jan january ene enero gen gener gennaio janv janvier januar janeiro",
        "feb february febrero febr febrer febbraio févr février fevrier februar fev fevereiro",
        "mar march marzo març mars mär märz maerz março",
        "apr april abr abril avr avril aprile",
        "may mayo mai maig mag maggio maio",
        "jun june junio juny juin juni giu giugno junho",
        "jul july julio juliol juil juillet juli lug luglio julho",
        "aug august ago agosto agost août aout",
        "sep sept september septiembre setembre septembre set settembre setembro",
        "oct october octubre octobre okt oktober ott ottobre out outubro",
        "nov november noviembre novembre novembro",
        "dec december dic diciembre des desembre déc décembre decembre dez dezember dicembre dezembro",
    ).flatMapIndexed { index, names -> names.split(' ').map { it to index + 1 } }.toMap()

    private val WEEKDAYS: Map<String, DayOfWeek> = listOf(
        "mon monday lun lunes dilluns lundi montag lunedì",
        "tue tuesday martes dimarts mardi dienstag martedì",
        "wed wednesday mié miércoles miercoles dimecres mercredi mittwoch mercoledì",
        "thu thursday jue jueves dijous jeudi donnerstag giovedì",
        "fri friday vie viernes divendres vendredi freitag venerdì",
        "sat saturday sáb sábado sabado dissabte samedi samstag sabato",
        "sun sunday dom domingo diumenge dimanche sonntag domenica",
    ).flatMapIndexed { index, names -> names.split(' ').map { it to DayOfWeek.of(index + 1) } }.toMap()

    private val ISO = Regex("$WORD_START(\\d{4})-(\\d{2})-(\\d{2})(?!\\d)")
    private val NUMERIC = Regex("$WORD_START(\\d{1,2})([/.-])(\\d{1,2})\\2(\\d{4}|\\d{2})(?!\\d)")
    private val DAY_MONTH_NAME = Regex(
        "$WORD_START(\\d{1,2})(?:st|nd|rd|th|º)?(?:(?: *, *\\d{1,2})* +(?:y|i|and|et|und|e) +\\d{1,2})?" +
            "[. /-]*(?:de +|d['’])?(\\p{L}{3,10})(?:\\.?[ ,/-]*(?:(?:de|del) +)?(\\d{4}|\\d{2})(?![\\d:.]))?(?![\\p{L}])",
        RegexOption.IGNORE_CASE,
    )
    private val MONTH_NAME_DAY = Regex(
        "$WORD_START(\\p{L}{3,10})\\.? +(\\d{1,2})(?:st|nd|rd|th)?(?:,? +(\\d{4}))?$WORD_END(?!:)",
        RegexOption.IGNORE_CASE,
    )
    private val DOTTED_DAY_MONTH = Regex("$WORD_START(\\d{1,2})\\.(\\d{1,2})\\.(?!\\d)")
    private val WEEKDAY_BEFORE = Regex("(\\p{L}{3,10})[.,]? *$")

    // Android reads "[:" as the start of a POSIX class, so the colon is not the first character of a set.
    private val CLOCK = Regex("(?<![\\d/.,:])(\\d{1,2})\\s?[h:]\\s?(\\d{2})(?![\\d:])(?:\\s*([ap])\\.?m\\b)?", RegexOption.IGNORE_CASE)
    private val DOTTED_CLOCK = Regex("(?<![\\d/.,:])(\\d{1,2})\\.(\\d{2})\\s*(?:h|uhr)$WORD_END", RegexOption.IGNORE_CASE)
    private val HOUR_ONLY = Regex("(?<![\\d/.,:])(\\d{1,2})\\s*([ap])\\.?m\\b", RegexOption.IGNORE_CASE)

    fun dates(text: String, today: LocalDate): List<Located<LocalDate>> {
        val dated = isoDates(text) + numericDates(text) + namedDates(text, today) + dottedDates(text, today)
        return dated.sortedBy { it.range.first }
            .fold(emptyList()) { kept, next ->
                if (kept.isNotEmpty() && next.range.first <= kept.last().range.last) kept else kept + next
            }
    }

    fun times(text: String): List<Located<LocalTime>> {
        val clocks = CLOCK.findAll(text).mapNotNull { located(it, time(it.number(1), it.number(2), it.groupValues[3])) }
        val dotted = DOTTED_CLOCK.findAll(text).mapNotNull { located(it, time(it.number(1), it.number(2), "")) }
        val hours = HOUR_ONLY.findAll(text).mapNotNull { located(it, time(it.number(1), 0, it.groupValues[2])) }
        return (clocks + dotted + hours).sortedBy { it.range.first }.toList()
    }

    private fun isoDates(text: String) = ISO.findAll(text).mapNotNull { match ->
        located(match, date(match.number(1), match.number(2), match.number(3)))
    }.toList()

    private fun numericDates(text: String) = NUMERIC.findAll(text).mapNotNull { match ->
        val year = fullYear(match.number(4))
        val dayFirst = date(year, match.number(3), match.number(1))
        val monthFirst = date(year, match.number(1), match.number(3)).takeIf { match.groupValues[2] == "/" }
        val weekday = weekdayBefore(text, match.range.first)
        // Day first is the default. A printed weekday that fits only the other order proves a month-first date.
        val preferMonthFirst = monthFirst != null && monthFirst.dayOfWeek == weekday && dayFirst?.dayOfWeek != weekday
        located(match, if (preferMonthFirst) monthFirst else dayFirst ?: monthFirst)
    }.toList()

    private fun namedDates(text: String, today: LocalDate): List<Located<LocalDate>> {
        val dayFirst = DAY_MONTH_NAME.findAll(text).mapNotNull { match ->
            namedDate(text, match, day = match.number(1), month = match.groupValues[2], year = match.groupValues[3], today)
        }
        val monthFirst = MONTH_NAME_DAY.findAll(text).mapNotNull { match ->
            namedDate(text, match, day = match.number(2), month = match.groupValues[1], year = match.groupValues[3], today)
        }
        // "12 mar 14" can match both orders, so the day-first match wins.
        return (dayFirst + monthFirst.filter { month -> dayFirst.none { it.range.last >= month.range.first && it.range.first <= month.range.last } }).toList()
    }

    private fun namedDate(
        text: String,
        match: MatchResult,
        day: Int,
        month: String,
        year: String,
        today: LocalDate,
    ): Located<LocalDate>? {
        val monthNumber = MONTHS[month.lowercase()] ?: return null
        if (year.isNotEmpty()) return located(match, date(fullYear(year.toInt()), monthNumber, day))
        return located(match, dateWithoutYear(text, match, monthNumber, day, today))
    }

    private fun dottedDates(text: String, today: LocalDate) = DOTTED_DAY_MONTH.findAll(text).mapNotNull { match ->
        located(match, dateWithoutYear(text, match, match.number(2), match.number(1), today))
    }.toList()

    private fun dateWithoutYear(text: String, match: MatchResult, month: Int, day: Int, today: LocalDate): LocalDate? {
        val weekday = weekdayBefore(text, match.range.first)
        return inferYear(today) { year -> date(year, month, day)?.takeIf { weekday == null || it.dayOfWeek == weekday } }
            ?: inferYear(today) { year -> date(year, month, day) }
    }

    private fun weekdayBefore(text: String, position: Int): DayOfWeek? =
        WEEKDAY_BEFORE.find(text.substring((position - 14).coerceAtLeast(0), position))
            ?.let { WEEKDAYS[it.groupValues[1].lowercase()] }

    private fun fullYear(year: Int) = if (year < 100) 2000 + year else year

    private fun date(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()

    private fun time(hour: Int, minute: Int, halfDay: String): LocalTime? {
        if (halfDay.isEmpty()) return runCatching { LocalTime.of(hour, minute) }.getOrNull()
        if (hour !in 1..12) return null
        val offset = if (halfDay.equals("p", ignoreCase = true)) 12 else 0
        return runCatching { LocalTime.of(hour % 12 + offset, minute) }.getOrNull()
    }

    private fun MatchResult.number(group: Int): Int = groupValues[group].toInt()

    private fun <T : Any> located(match: MatchResult, value: T?): Located<T>? = value?.let { Located(it, match.range) }
}
