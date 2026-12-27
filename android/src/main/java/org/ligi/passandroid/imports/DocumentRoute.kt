package org.ligi.passandroid.imports

import org.ligi.passandroid.imports.DocumentWords.DESTINATION_LABELS
import org.ligi.passandroid.imports.DocumentWords.NOT_A_PLACE
import org.ligi.passandroid.imports.DocumentWords.ORIGIN_LABELS

/** The start and the end of a trip. */
internal data class DocumentRoute(val origin: String, val destination: String?) {

    val title: String? get() = destination?.let { "$origin → $it" }

    companion object {
        private const val MAX_NAME_LENGTH = 45
        private const val MIN_NAME_LETTERS = 3

        private val CLOCK = Regex("(?i)(?<!\\d)\\d{1,2}\\s?[h:.]\\s?\\d{2}(?!\\d)(?:\\s?h|\\s?uhr|\\s?[ap]\\.?m\\.?)?")
        private val TERMINAL = Regex("(?i)\\b(?:terminal \\w|T\\d\\w?)\\b|\\([A-Z]{3}\\)")
        private val AIRPORT = Regex("^([A-Z]{3})(?: (.*))?$")
        private val SIGN = Regex(" *(?: [-–—] |[→➔>]) *")
        private val WORD = Regex(" (?:to|nach|a|à) (?=\\p{Lu})")
        private val ORIGIN = Regex("^(?:$ORIGIN_LABELS)(?: *: *| +|$)(.*)", RegexOption.IGNORE_CASE)
        private val DESTINATION = Regex("^(?:$DESTINATION_LABELS)(?: *: *| +|$)(.*)", RegexOption.IGNORE_CASE)

        /** Tries the clearest notation first. [rows] are the lines of the document, as texts that are apart on the page. */
        fun find(rows: List<List<String>>): DocumentRoute? {
            val cells = rows.flatten()
            return labeled(cells) ?: joined(cells) ?: airports(cells) ?: timed(rows) ?: sideBySide(rows)
        }

        private fun labeled(cells: List<String>): DocumentRoute? {
            val origin = valueAfter(cells, ORIGIN) ?: return null
            return DocumentRoute(origin, valueAfter(cells, DESTINATION))
        }

        private fun valueAfter(cells: List<String>, label: Regex): String? = cells.withIndex().firstNotNullOfOrNull { (index, cell) ->
            label.find(cell)?.groupValues?.get(1)?.let { value -> placeName(value.ifBlank { cells.getOrNull(index + 1).orEmpty() }) }
        }

        private fun joined(cells: List<String>): DocumentRoute? = listOf(SIGN, WORD).firstNotNullOfOrNull { separator ->
            cells.firstNotNullOfOrNull { cell ->
                val names = cell.split(separator).map(::placeName)
                if (names.size < 2 || null in names) null else DocumentRoute(names.first()!!, names.last())
            }
        }

        /** Two airport codes, each with the name of the city or without it. */
        private fun airports(cells: List<String>): DocumentRoute? {
            val airports = cells.mapNotNull(AIRPORT::find)
            if (airports.size != 2) return null
            val (origin, destination) = airports.map { placeName(it.groupValues[2]) ?: it.groupValues[1] }
            return DocumentRoute(origin, destination)
        }

        /** Two stops with a time. The name is in the same row, or in the row before a time that is alone. */
        private fun timed(rows: List<List<String>>): DocumentRoute? {
            val stops = rows.mapIndexedNotNull { index, row ->
                if (row.count(CLOCK::containsMatchIn) != 1) return@mapIndexedNotNull null
                row.firstNotNullOfOrNull(::placeName)
                    ?: rows.getOrNull(index - 1)?.takeIf { row.size == 1 }?.singleOrNull()?.let(::placeName)
            }
            return if (stops.size < 2) null else DocumentRoute(stops[0], stops[1])
        }

        /** A row with two names, next to a row with two times. */
        private fun sideBySide(rows: List<List<String>>): DocumentRoute? = rows.indices.firstNotNullOfOrNull { index ->
            val names = rows[index].map(::placeName)
            val neighbors = listOfNotNull(rows.getOrNull(index - 1), rows.getOrNull(index + 1))
            val hasTimes = neighbors.any { row -> row.count(CLOCK::containsMatchIn) == 2 }
            if (names.size == 2 && null !in names && hasTimes) DocumentRoute(names[0]!!, names[1]) else null
        }

        private fun placeName(text: String): String? = text
            .replace(CLOCK, " ").replace(TERMINAL, " ")
            .replace(Regex("^ *(?:$ORIGIN_LABELS|$DESTINATION_LABELS)(?= )", RegexOption.IGNORE_CASE), " ")
            .replace(Regex(" {2,}"), " ")
            .trim { !it.isLetterOrDigit() && it != '.' && it != ')' }
            .takeIf { name ->
                name.length <= MAX_NAME_LENGTH && name.count(Char::isLetter) >= MIN_NAME_LETTERS &&
                    name.none(Char::isDigit) && name.first().isUpperCase() && !NOT_A_PLACE.containsMatchIn(name)
            }
    }
}
