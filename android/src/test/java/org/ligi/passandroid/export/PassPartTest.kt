package org.ligi.passandroid.export

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import org.ligi.passandroid.imports.CodeScan
import org.ligi.passandroid.imports.LocatedCode
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.model.pass.PassBarCodeFormat.QR_CODE
import org.ligi.passandroid.repository.PassBarcodeSnapshot

/**
 * Failures covered: a page that shows another ticket, a page with an unknown or incomplete scan, a code without a page,
 * a repeated code, a pass that is not a document, wrong codes on a page, wrong parts for a selection, and equal names.
 * For the texts: another notation or a position next to other text hides a code, the own code hides another one, a short
 * code matches in a longer word, a shared text counts, and a long text takes too much time.
 */
class PassPartTest {

    private val codes = listOf("one", "two", "three").map { PassBarcodeSnapshot(QR_CODE, it, null) }

    private fun at(message: String, page: Int) = LocatedCode(QR_CODE, message, page, NormalizedRect.Full)

    private fun scan(vararg located: LocatedCode, scanned: Set<Int> = setOf(0, 1, 2)) = CodeScan(located.toList(), scanned)

    private fun part(index: Int, page: Int? = index) =
        PassPart.Code(index, QR_CODE, codes[index].message!!, page)

    private fun pageOfSecondCode(scan: CodeScan?) = planPart(part(1), codes, followsPhotoRule = true, scan).page

    @Test
    fun aCodeThatIsAloneOnItsPageKeepsThePage() {
        val plan = planPart(part(1), codes, followsPhotoRule = true, scan(at("one", 0), at("two", 1), at("three", 2)))

        assertThat(plan.codes).containsExactly(codes[1])
        assertThat(plan.page).isEqualTo(1)
    }

    @Test
    fun aPageWithAnotherCodeIsLeftOut() {
        assertThat(pageOfSecondCode(scan(at("one", 0), at("two", 0)))).isNull()
        assertThat(pageOfSecondCode(scan(at("two", 1), at("not in the pass", 1)))).isNull()
    }

    @Test
    fun aPageThatWasNotScannedCompletelyIsLeftOut() {
        assertThat(pageOfSecondCode(scan(at("two", 1), scanned = setOf(0, 2)))).isNull()
        assertThat(pageOfSecondCode(null)).isNull()
    }

    @Test
    fun aCodeWithoutALocationHasNoPage() {
        assertThat(pageOfSecondCode(scan(at("one", 0)))).isNull()
    }

    @Test
    fun aRepeatedCodeTakesItsFirstSafePage() {
        assertThat(pageOfSecondCode(scan(at("one", 0), at("two", 0), at("two", 2), at("two", 1)))).isEqualTo(1)
    }

    @Test
    fun aPageGoesOutOnlyWhenTheOfferedAndTheFoundPageAgree() {
        assertThat(planPart(part(1, page = 2), codes, followsPhotoRule = true, scan(at("two", 1))).page).isNull()
        assertThat(planPart(part(1, page = null), codes, followsPhotoRule = true, scan(at("two", 1))).page).isNull()
    }

    @Test
    fun theSameCodeTwiceOnOnePageLeavesThePageOut() {
        assertThat(pageOfSecondCode(scan(at("two", 1), at("two", 1)))).isNull()
    }

    @Test
    fun theUserCanLeaveThePageOut() {
        val plan = planPart(part(1, page = null), codes, followsPhotoRule = true, scan(at("two", 1)))

        assertThat(plan.page).isNull()
        assertThat(PartSelection(PartScope.SEPARATE, includePage = false).parts(codes.take(2), 0, codes::indexOf))
            .containsExactly(part(0, page = null), part(1, page = null))
    }

    @Test
    fun aPassThatIsNotADocumentNeverHasAPage() {
        assertThat(planPart(part(1), codes, followsPhotoRule = false, scan(at("two", 0))).page).isNull()
    }

    @Test
    fun aPagePartHasOnlyTheCodesOfThePage() {
        val scan = scan(at("one", 0), at("three", 0), at("two", 1), at("not in the pass", 0))

        assertThat(planPart(PassPart.Page(0), codes, followsPhotoRule = true, scan)).isEqualTo(PartPlan(listOf(codes[0], codes[2]), 0))
        assertThat(planPart(PassPart.Page(2), codes, followsPhotoRule = true, scan)).isEqualTo(PartPlan(emptyList(), 2))
        assertThat(planPart(PassPart.Page(1), codes, followsPhotoRule = true, null)).isEqualTo(PartPlan(emptyList(), 1))
    }

    @Test
    fun theChoicesFollowTheCodesAndPages() {
        assertThat(partScopes(codeCount = 1, pageCount = 1)).containsExactly(PartScope.WHOLE)
        assertThat(partScopes(codeCount = 1, pageCount = 0)).containsExactly(PartScope.WHOLE)
        assertThat(partScopes(3, 0)).containsExactly(PartScope.WHOLE, PartScope.CODE, PartScope.SEPARATE)
        assertThat(partScopes(0, 3)).containsExactly(PartScope.WHOLE, PartScope.PAGE, PartScope.SEPARATE)
        assertThat(partScopes(1, 3)).containsExactlyElementsOf(PartScope.entries)
    }

    @Test
    fun aSelectionGivesItsParts() {
        assertThat(PartSelection().parts(codes, 3) { codes.indexOf(it) }).containsExactly(PassPart.Whole)
        assertThat(PartSelection(PartScope.CODE, code = 2).parts(codes, 3) { codes.indexOf(it) }).containsExactly(part(2))
        assertThat(PartSelection(PartScope.PAGE, page = 1).parts(codes, 3) { codes.indexOf(it) }).containsExactly(PassPart.Page(1))
        assertThat(PartSelection(PartScope.SEPARATE).parts(codes.take(2), 3) { codes.indexOf(it) }).containsExactly(part(0), part(1))
        assertThat(PartSelection(PartScope.SEPARATE, separateByPage = true).parts(codes.take(2), 2) { codes.indexOf(it) })
            .containsExactly(PassPart.Page(0), PassPart.Page(1))
        assertThat(PartSelection(PartScope.SEPARATE).parts(codes.take(1), 2) { codes.indexOf(it) }).containsExactly(PassPart.Page(0), PassPart.Page(1))
    }

    @Test
    fun aSelectionThatThePassDoesNotOfferGivesTheWholePass() {
        assertThat(PartSelection(PartScope.CODE, code = 2).parts(codes.take(1), 1) { codes.indexOf(it) }).containsExactly(PassPart.Whole)
        assertThat(PartSelection(PartScope.PAGE).parts(codes, 0) { codes.indexOf(it) }).containsExactly(PassPart.Whole)
        assertThat(PartSelection(PartScope.CODE, code = 5).parts(codes.take(2), 0) { codes.indexOf(it) }).containsExactly(part(1))
    }

    @Test
    fun aCodePartTakesNoPageWithoutAnOfferedSwitch() {
        val onlySecond: (PassBarcodeSnapshot) -> Int? = { if (it == codes[1]) 1 else null }

        assertThat(PartSelection(PartScope.SEPARATE).parts(codes, 0, onlySecond))
            .containsExactly(part(0, page = null), part(1), part(2, page = null))
        assertThat(PartSelection(PartScope.CODE, code = 1).parts(codes, 0) { null })
            .containsExactly(part(1, page = null))
    }

    @Test
    fun codePartsWaitForTheScan() {
        assertThat(canExport(listOf(part(0)), scanLoaded = false)).isFalse()
        assertThat(canExport(listOf(part(0)), scanLoaded = true)).isTrue()
        assertThat(canExport(listOf(PassPart.Whole), scanLoaded = false)).isTrue()
        assertThat(canExport(listOf(PassPart.Page(0)), scanLoaded = false)).isTrue()
    }

    @Test
    fun aCodePartFailsWhenThePassHasAnotherCodeThere() {
        assertThatThrownBy { planPart(part(1), listOf(codes[0], codes[2]), followsPhotoRule = true, null) }
            .hasMessageContaining("changed")
        assertThatThrownBy { planPart(part(2), codes.take(2), followsPhotoRule = true, null) }.hasMessageContaining("changed")
    }

    private fun other(message: String, alternativeText: String? = null) =
        listOf(PassBarcodeSnapshot(QR_CODE, message, alternativeText))

    @Test
    fun spacesDashesAndLetterCaseDoNotHideACode() {
        assertThat(isFreeOf("Ticket 1234 5678 9012", other("123456789012"))).isFalse()
        assertThat(isFreeOf("1234-5678-9012", other("123456789012"))).isFalse()
        assertThat(isFreeOf("ref abc123", other("ABC123"))).isFalse()
        assertThat(isFreeOf("ref ABC123", other(" abc123\r\n"))).isFalse()
        assertThat(isFreeOf("a ### b", other("###"))).isFalse()
        assertThat(isFreeOf("a b", other("###"))).isTrue()
    }

    @Test
    fun aTextOfTheOwnCodeDoesNotCount() {
        assertThat(isFreeOf("Adult 1", other("x-9", "Adult"), own = other("x-1", "Adult"))).isTrue()
        assertThat(isFreeOf("TICKET-10", other("TICKET-1"), own = other("TICKET-10"))).isTrue()
        assertThat(isFreeOf("TICKET-10 and TICKET-1", other("TICKET-1"), own = other("TICKET-10"))).isFalse()
        assertThat(isFreeOf("ABC123", other("ABC123"), own = other("x", "1"))).isFalse()
    }

    @Test
    fun aShortTextCountsOnlyAsAFullWord() {
        assertThat(isFreeOf("Gate 12, row 21", other("x-9", "1"))).isTrue()
        assertThat(isFreeOf("Price Adults", other("x-9", "Ad"))).isTrue()
        assertThat(isFreeOf("Seat: 1.", other("x-9", "1"))).isFalse()
        assertThat(isFreeOf("Seat A-1", other("x-9", "A-1"))).isFalse()
        assertThat(isFreeOf("TICKET-10", other("x-9", "10"), own = other("TICKET-10"))).isTrue()
    }

    @Test
    fun aTextAroundACodeDoesNotHideIt() {
        assertThat(isFreeOf("Seat A 12", other("A 12"))).isFalse()
        assertThat(isFreeOf("Seat:A-1", other("A-1"))).isFalse()
        assertThat(isFreeOf("1234 5678 9012", other("123456789012"))).isFalse()
        assertThat(isFreeOf("Concert 2027", other("1"))).isTrue()
        assertThat(isFreeOf("Row 1", other("1"))).isFalse()
    }

    @Test
    fun theOwnCodeDoesNotHideAnotherCode() {
        assertThat(isFreeOf("A-1/A-2", other("A-2"), own = other("A-1"))).isFalse()
        assertThat(isFreeOf("TICKET-1 05.12", other("TICKET-1"), own = other("TICKET-10"))).isFalse()
        assertThat(isFreeOf("Seat 11-1", other("11-1"), own = other("1-11"))).isFalse()
        assertThat(isFreeOf("Seat A-1", other("A-1"), own = other("x", "1"))).isFalse()
        assertThat(isFreeOf("1 - 2", other("1-2"), own = other("x", "-"))).isFalse()
        assertThat(isFreeOf("xTICKET-10", other("TICKET-1"), own = other("TICKET-10"))).isFalse()
    }

    @Test(timeout = 2_000)
    fun aLongTextIsSearchedFast() {
        val field = "a-".repeat(2_000)
        val message = "a".repeat(3_999) + "b"

        assertThat(isFreeOf(field, other(message), own = other(field.dropLast(2) + "b"))).isTrue()
        assertThat(isFreeOf("$field b", other("a".repeat(2_000) + "b"))).isFalse()
        assertThat(isFreeOf("#".repeat(4_000), other("#".repeat(3_999) + "-"))).isTrue()
    }

    @Test
    fun aFileNameDoesNotTellAnotherCode() {
        assertThat(namingDescription("Concert two", codes, part(0))).isEmpty()
        assertThat(namingDescription("Concert two", codes, part(1))).isEqualTo("Concert two")
        assertThat(namingDescription("Concert two", codes, PassPart.Page(1))).isEmpty()
        assertThat(namingDescription("Concert two", codes, PassPart.Whole)).isEqualTo("Concert two")
    }

    @Test
    fun fileBaseNamesAreSafeAndNeverEmpty() {
        assertThat(exportBaseName("Rock / Pop:  2027")).isEqualTo("Rock Pop 2027")
        assertThat(exportBaseName("..")).isEqualTo("pass")
        assertThat(exportBaseName(null)).isEqualTo("pass")
    }

    @Test
    fun aTextWithDataOfAnotherBoardingPassIsNotFree() {
        val ana = PassBarcodeSnapshot(QR_CODE, "M1GARCIA LOPEZ/ANA    EK7PQ2M MADLHRIB 3166 073Y012A0045 100", null)
        val luis = PassBarcodeSnapshot(QR_CODE, "M1PEREZ RUIZ/LUIS     EX4TR9Z BCNLHRVY 8020 075Y014C0046 100", null)

        listOf("MAD → LHR · IB3166", "Booking K7PQ2M", "Flight of Ana Garcia Lopez", "GARCIA LOPEZ/ANA", "Seat 12A", "MAD")
            .forEach { assertThat(isFreeOf(it, listOf(ana), listOf(luis))).describedAs(it).isFalse() }
        listOf("BCN → LHR · VY8020", "Holidays", "PEREZ RUIZ/LUIS", "Madness", "Seat 112A")
            .forEach { assertThat(isFreeOf(it, listOf(ana), listOf(luis))).describedAs(it).isTrue() }
        assertThat(namingDescription("MAD → LHR · IB3166", listOf(ana, luis), PassPart.Code(1, QR_CODE, luis.message!!))).isEmpty()
    }
}
