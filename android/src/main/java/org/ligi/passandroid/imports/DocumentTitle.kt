package org.ligi.passandroid.imports

import org.ligi.passandroid.model.pass.PassType

/** A text of the document and its letter height. Without a page image, all heights are equal. */
internal data class SizedText(val text: String, val height: Float)

internal object DocumentTitle {

    private const val MAX_LENGTH = 60
    private const val MIN_LETTERS = 3
    /** Texts with nearly the same height count as equal. The first one wins. */
    private const val EQUAL_HEIGHT = 0.8f
    /** An event can have a smaller name than its venue. */
    private const val EVENT_HEIGHT = 0.7f

    private val AMOUNT = Regex("[€\\$£%]|\\d{4,}|\\d[:.,/]\\d")

    /** The largest text that can be a name. For an event, the venue is the title only if there is no other name. */
    fun find(texts: List<SizedText>, type: PassType?): String? {
        val names = texts.filter { isName(it.text) }
        val largest = names.maxOfOrNull { it.height } ?: return null
        val event = names.takeIf { type == PassType.EVENT }.orEmpty()
            .filterNot { DocumentWords.VENUE.containsMatchIn(it.text) }
            .filter { it.height >= largest * EVENT_HEIGHT }
        return firstOfLargest(event) ?: firstOfLargest(names)
    }

    private fun firstOfLargest(names: List<SizedText>): String? {
        val largest = names.maxOfOrNull { it.height } ?: return null
        return names.first { it.height >= largest * EQUAL_HEIGHT }.text
    }

    private fun isName(text: String): Boolean =
        text.length <= MAX_LENGTH && text.count(Char::isLetter) >= MIN_LETTERS &&
            listOf(AMOUNT, DocumentWords.DESCRIPTION, DocumentWords.SELLERS, DocumentWords.STREET).none { it.containsMatchIn(text) }
}
