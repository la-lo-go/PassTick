package org.ligi.passandroid.imports.ocr

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

internal data class TextLine(val text: String, val box: TextBox)

/** A piece of text and its place on the page after the tilt of the photo is removed. */
data class TextCell(val text: String, val left: Float, val centerY: Float, val height: Float)

/** The text of a page as rows of cells, from top to bottom and from left to right. */
class RecognizedText(val rows: List<List<TextCell>>) {

    /**
     * One line of text for each row. A row of labels above a row of values, as in a boarding pass, becomes one
     * line for each label with its value.
     */
    val text: String
        get() = buildList {
            var index = 0
            while (index < rows.size) {
                val pairs = rows.getOrNull(index + 1)?.let { pairWithLabels(rows[index], it) }
                addAll(pairs ?: listOf(rows[index].joinToString(CELL_SEPARATOR) { it.text }))
                index += if (pairs == null) 1 else 2
            }
        }.joinToString("\n")

    private fun pairWithLabels(labels: List<TextCell>, values: List<TextCell>): List<String>? {
        if (labels.size < 2 || values.size < 2 || labels.any { cell -> cell.text.any(Char::isDigit) }) return null
        val valueByLabel = values.groupBy { value ->
            labels.minBy { label -> abs(label.left - value.left) }
                .takeIf { label -> abs(label.left - value.left) < value.height * MAX_OFFSET_IN_HEIGHTS }
                ?: return null
        }
        return labels.map { label -> (listOf(label) + valueByLabel[label].orEmpty()).joinToString(" ") { it.text } }
    }

    companion object {
        /** Separates texts of one row that are apart on the page. */
        internal const val CELL_SEPARATOR = "   "
        private const val SAME_ROW_IN_HEIGHTS = 0.6f
        private const val MAX_OFFSET_IN_HEIGHTS = 1.5f

        val Empty = RecognizedText(emptyList())

        internal fun of(lines: List<TextLine>): RecognizedText {
            if (lines.isEmpty()) return Empty
            // Long lines show the tilt of the page better than short lines.
            val longest = lines.sortedByDescending { it.box.width / it.box.height }.take((lines.size + 1) / 2)
            val tilt = longest.map { atan2(it.box.directionY, it.box.directionX) }.sorted()[longest.size / 2]
            val rows = ArrayList<MutableList<TextCell>>()
            for (cell in lines.map { it.leveled(tilt) }.sortedBy { it.centerY }) {
                val row = rows.lastOrNull()
                if (row != null && cell.centerY - row.last().centerY < cell.height * SAME_ROW_IN_HEIGHTS) row += cell
                else rows += mutableListOf(cell)
            }
            return RecognizedText(rows.map { row -> row.sortedBy { it.left } })
        }

        private fun TextLine.leveled(tilt: Float): TextCell {
            val centerX = box.centerX * cos(tilt) + box.centerY * sin(tilt)
            val centerY = box.centerY * cos(tilt) - box.centerX * sin(tilt)
            return TextCell(text, centerX - box.width / 2, centerY, box.height)
        }
    }
}
