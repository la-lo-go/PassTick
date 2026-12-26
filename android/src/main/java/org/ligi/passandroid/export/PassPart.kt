package org.ligi.passandroid.export

import org.ligi.passandroid.imports.BoardingPassCode
import org.ligi.passandroid.imports.CodeScan
import org.ligi.passandroid.imports.LocatedCode
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.repository.PassBarcodeSnapshot
import java.io.Serializable

/** What one export holds. A part other than [Whole] can go to another person, so it has no other ticket. */
sealed interface PassPart {
    data object Whole : PassPart

    /**
     * [index] is the position of the code in the codes that the pass shows. [format] and [message] are the code that
     * the user selected, so a changed pass cannot give another code. [page] is the page that the user was offered and
     * did not switch off.
     */
    data class Code(val index: Int, val format: PassBarCodeFormat, val message: String, val page: Int? = null) : PassPart

    data class Page(val index: Int) : PassPart
}

enum class PartScope { WHOLE, CODE, PAGE, SEPARATE }

/** The choice of the user for one export. [Serializable] keeps it through a rotation. */
data class PartSelection(
    val scope: PartScope = PartScope.WHOLE,
    val code: Int = 0,
    val page: Int = 0,
    val separateByPage: Boolean = false,
    /** Lets a code part take its document page, when [pageFor] offers one. */
    val includePage: Boolean = true,
) : Serializable {

    /** True when separate files follow the pages and not the codes. */
    fun splitsByPage(codeCount: Int, pageCount: Int): Boolean = pageCount > 1 && (separateByPage || codeCount <= 1)

    /** [offeredPage] is the page whose switch the user can see for a code. No other page goes into a code part. */
    fun parts(codes: List<PassBarcodeSnapshot>, pageCount: Int, offeredPage: (PassBarcodeSnapshot) -> Int?): List<PassPart> {
        fun codePart(index: Int) = codes[index].let {
            PassPart.Code(index, checkNotNull(it.format), it.message.orEmpty(), offeredPage(it).takeIf { includePage })
        }
        return when (scope.takeIf { it in partScopes(codes.size, pageCount) }) {
            PartScope.CODE -> listOf(codePart(code.coerceIn(codes.indices)))
            PartScope.PAGE -> listOf(PassPart.Page(page.coerceIn(0, pageCount - 1)))
            PartScope.SEPARATE -> if (splitsByPage(codes.size, pageCount)) {
                List(pageCount) { PassPart.Page(it) }
            } else {
                List(codes.size, ::codePart)
            }
            PartScope.WHOLE, null -> listOf(PassPart.Whole)
        }
    }
}

/** The choices for a pass. A pass with one code and at most one page only offers itself. */
fun partScopes(codeCount: Int, pageCount: Int): List<PartScope> {
    if (codeCount <= 1 && pageCount <= 1) return listOf(PartScope.WHOLE)
    return listOfNotNull(
        PartScope.WHOLE,
        PartScope.CODE.takeIf { codeCount > 0 },
        PartScope.PAGE.takeIf { pageCount > 1 },
        PartScope.SEPARATE,
    )
}

/** A code part must not leave before the scan, and so the page switch, is there. */
fun canExport(parts: List<PassPart>, scanLoaded: Boolean): Boolean = scanLoaded || parts.none { it is PassPart.Code }

/** The codes of a part, and the document page that the part can show. */
internal data class PartPlan(val codes: List<PassBarcodeSnapshot>, val page: Int?)

/**
 * The privacy rules of a code or page part. [codes] are the codes that the pass shows. A pass that does not follow the
 * photo rule has no page. [scan] is null when the codes of the document are unknown.
 */
internal fun planPart(part: PassPart, codes: List<PassBarcodeSnapshot>, followsPhotoRule: Boolean, scan: CodeScan?): PartPlan =
    when (part) {
        PassPart.Whole -> error("The whole pass has no plan")
        is PassPart.Code -> {
            val code = codes.getOrNull(part.index)
            check(code != null && code.format == part.format && code.message == part.message) { "The codes of the pass changed" }
            // This scan must agree with the scan of the page switch.
            val found = scan?.takeIf { followsPhotoRule }?.pageFor(code)
            PartPlan(listOf(code), part.page?.takeIf { it == found })
        }
        is PassPart.Page -> {
            val located = scan?.codes.orEmpty().filter { it.pageIndex == part.index }
            PartPlan(codes.filter { code -> located.any { it.isSame(code) } }, part.index)
        }
    }

/**
 * The page that a part with [code] can show: the first scanned page where the scan found only this code. A scan cannot
 * prove that the page has no other code, so the user can still leave the page out.
 */
fun CodeScan.pageFor(code: PassBarcodeSnapshot): Int? = codes
    .filter { it.isSame(code) }
    .map { it.pageIndex }
    .sorted()
    .firstOrNull { page -> page in scannedPages && codes.count { it.pageIndex == page } == 1 }

private fun LocatedCode.isSame(code: PassBarcodeSnapshot) = format == code.format && message == code.message

private const val SHORT_TEXT_LENGTH = 3

/**
 * True when [text] holds no message, no alternative text and no boarding pass data of a code in [outside]. Letter case and the characters
 * between letters and digits do not matter. A text that a code of the part ([own]) also has does not count, and a match
 * inside an exact own text does not count, for example TICKET-1 in TICKET-10.
 */
fun isFreeOf(text: String, outside: List<PassBarcodeSnapshot>, own: List<PassBarcodeSnapshot> = emptyList()): Boolean {
    val folded = text.folded()
    val mine = own.texts()
    val ownEnds = folded.ownEnds(mine)
    return (outside.texts() - mine).none { other -> folded.placesOf(other).any { it.last > ownEnds[it.first] } }
}

/** For each position, the last position of the own texts that start there or before. It is -1 without such a text. */
private fun String.ownEnds(own: Set<String>): IntArray {
    val ends = IntArray(length) { -1 }
    own.forEach { code ->
        occurrences(code).filter(::isWord).forEach { ends[it.first] = maxOf(ends[it.first], it.last) }
    }
    for (i in 1 until length) ends[i] = maxOf(ends[i], ends[i - 1])
    return ends
}

/** The places of the letters and digits of [code], with any other characters between them. */
private fun String.placesOf(code: String): List<IntRange> {
    val wanted = code.filter(Char::isLetterOrDigit)
    if (wanted.isEmpty()) return occurrences(code)
    val positions = indices.filter { this[it].isLetterOrDigit() }
    return filter(Char::isLetterOrDigit).occurrences(wanted)
        .map { positions[it.first]..positions[it.last] }
        // A short text is in many words, so it counts only as a full word.
        .filter { wanted.length > SHORT_TEXT_LENGTH || isWord(it) }
}

private fun String.isWord(range: IntRange) =
    listOf(range.first - 1, range.last + 1).none { getOrNull(it)?.isLetterOrDigit() == true }

/** All places of [wanted], also those that overlap. Knuth-Morris-Pratt keeps the time linear for a hostile pass. */
private fun String.occurrences(wanted: String): List<IntRange> {
    // The length of the longest start of [wanted] that also ends its first n characters.
    val borders = IntArray(wanted.length + 1)
    fun next(matched: Int, char: Char): Int {
        var length = matched
        while (length == wanted.length || length > 0 && wanted[length] != char) length = borders[length]
        return if (wanted[length] == char) length + 1 else 0
    }
    for (i in 1 until wanted.length) borders[i + 1] = next(borders[i], wanted[i])
    var matched = 0
    return indices.filter {
        matched = next(matched, this[it])
        matched == wanted.length
    }.map { it - wanted.length + 1..it }
}

internal fun PassBarcodeSnapshot.boardingPass(): BoardingPassCode? = BoardingPassCode.parse(message.orEmpty())

private fun List<PassBarcodeSnapshot>.texts(): Set<String> =
    flatMap { listOfNotNull(it.message, it.alternativeText) + it.boardingPass()?.texts().orEmpty() }.map { it.trim().folded() }.filter(String::isNotEmpty).toSet()

/** Ignores the letter case and keeps the length, which [String.lowercase] does not always do. */
private fun String.folded() = String(CharArray(length) { this[it].uppercaseChar().lowercaseChar() })

/** The description as a part of the file name of [part]. [codes] are the codes of the whole pass. */
fun namingDescription(description: String, codes: List<PassBarcodeSnapshot>, part: PassPart): String {
    if (part == PassPart.Whole) return description
    val (own, outside) = codes.partition { part is PassPart.Code && it.format == part.format && it.message == part.message }
    return description.takeIf { isFreeOf(it, outside, own) }.orEmpty()
}

/** The pass name as a part of a file name. */
fun exportBaseName(description: String?): String = description.orEmpty()
    .replace(Regex("[^A-Za-z0-9 _-]"), "")
    .replace(Regex("\\s+"), " ")
    .trim()
    .ifBlank { "pass" }
