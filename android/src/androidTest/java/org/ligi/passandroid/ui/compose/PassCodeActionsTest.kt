package org.ligi.passandroid.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.imports.CodeScan
import org.ligi.passandroid.imports.LocatedCode
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.model.pass.PassType
import org.ligi.passandroid.repository.ThemeMode
import org.ligi.passandroid.ui.barcode.CodeViewOptions
import org.ligi.passandroid.ui.state.PassBarcodeUiModel
import org.ligi.passandroid.ui.state.PassDetailAction
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.theme.PassTheme

/** The enlarged code and the share action of each code. */
class PassCodeActionsTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<PassDetailAction>()

    private fun pass(vararg codes: Pair<PassBarCodeFormat, String>, isDocument: Boolean = false) = PassUiModel(
        id = "pass",
        description = "Concert",
        creator = "Hall",
        type = PassType.EVENT,
        accentColor = 0xFF2859C5.toInt(),
        barcodeFormat = codes.first().first,
        barcodeMessage = codes.first().second,
        barcodeAlternativeText = null,
        fields = emptyList(),
        locations = emptyList(),
        calendarEvent = null,
        hasDocument = isDocument,
        documentPageCount = if (isDocument) codes.size else 0,
        barcodes = codes.map { (format, message) -> PassBarcodeUiModel(format, message, "Text $message") },
    )

    private fun showDetail(pass: PassUiModel, options: CodeViewOptions = CodeViewOptions()) = composeRule.setContent {
        PassTheme(ThemeMode.LIGHT) { PassDetailScreen(pass, codeViewOptions = options, onAction = actions::add) }
    }

    private fun inDialog(text: String) = composeRule.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    // A pager can keep the page that it left. The merged tree gives the size of the full dialog card, not of the code.
    private fun shown(description: String): SemanticsNodeInteraction {
        val nodes = composeRule.onAllNodesWithContentDescription(description, useUnmergedTree = true)
        return nodes[nodes.fetchSemanticsNodes().indices.first { nodes[it].isDisplayed() }]
    }

    private fun assertEnlarged(format: PassBarCodeFormat, message: String, options: CodeViewOptions = CodeViewOptions()) {
        showDetail(pass(format to message), options)
        assertShownCodeEnlarges()
    }

    private fun assertShownCodeEnlarges() {
        val preview = shown("Pass code. Hold or tap to enlarge")
        val card = preview.fetchSemanticsNode().size

        preview.performClick()

        val enlarged = shown("Expanded pass code").fetchSemanticsNode().size
        assertThat(enlarged.width).isGreaterThanOrEqualTo(card.width)
        assertThat(enlarged.height).isGreaterThanOrEqualTo(card.height)
    }

    @Test
    fun anEnlargedLinearCodeIsNotSmallerThanOnTheCard() = assertEnlarged(PassBarCodeFormat.EAN_13, "4006381333931")

    @Test
    fun anEnlargedLinearCodeWithAQuarterTurnIsNotSmallerThanOnTheCard() =
        assertEnlarged(PassBarCodeFormat.EAN_13, "4006381333931", CodeViewOptions(rotateQuarterTurn = true))

    @Test
    fun anEnlargedLinearCodeBesideASquareCodeIsNotSmallerThanOnTheCard() {
        showDetail(pass(PassBarCodeFormat.QR_CODE to "one", PassBarCodeFormat.EAN_13 to "4006381333931"))
        composeRule.onNodeWithContentDescription("Next code").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertShownCodeEnlarges()
    }

    @Test
    fun anEnlargedSquareCodeIsNotSmallerThanOnTheCard() = assertEnlarged(PassBarCodeFormat.QR_CODE, "ticket-one")

    @Test
    fun theEnlargedCodesTurnWithASwipeAndClose() {
        showDetail(pass(PassBarCodeFormat.QR_CODE to "one", PassBarCodeFormat.QR_CODE to "two", PassBarCodeFormat.QR_CODE to "three"))
        composeRule.onNodeWithContentDescription("Next code").performScrollTo().performClick()
        composeRule.waitForIdle()
        shown("Pass code. Hold or tap to enlarge").performClick()

        inDialog("Concert").assertExists()
        inDialog("Code 2 of 3").assertExists()
        // A finger moves in steps that are smaller than the touch slop.
        shown("Expanded pass code").performTouchInput { swipeLeft(durationMillis = 1_500) }
        composeRule.waitForIdle()
        inDialog("Code 3 of 3").assertExists()
        inDialog("Text three").assertExists()
        shown("Expanded pass code").performClick()
        inDialog("Code 3 of 3").assertExists()

        composeRule.onNodeWithContentDescription("Close code").performClick()
        composeRule.onNodeWithContentDescription("Expanded pass code").assertDoesNotExist()
    }

    @Test
    fun eachCodeOfAGroupHasItsOwnShareAction() {
        showDetail(pass(PassBarCodeFormat.QR_CODE to "one", PassBarCodeFormat.QR_CODE to "two"))
        composeRule.onNodeWithContentDescription("Next code").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Share code 2").performScrollTo().performClick()

        assertThat(actions).contains(PassDetailAction.ShareCode(1))
    }

    @Test
    fun aSingleCodeUsesTheShareActionOfThePass() {
        showDetail(pass(PassBarCodeFormat.QR_CODE to "one"))

        composeRule.onNodeWithContentDescription("Share code 1").assertDoesNotExist()
        composeRule.onNodeWithText("Share").assertExists()
    }

    private fun showSheet(confirmed: MutableList<List<PassPart>>) {
        val codes = listOf("one", "two").mapIndexed { page, message ->
            LocatedCode(PassBarCodeFormat.QR_CODE, message, page, NormalizedRect(0.1f, 0.1f, 0.4f, 0.4f))
        }
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) {
                PartSheet(
                    pass = pass(PassBarCodeFormat.QR_CODE to "one", PassBarCodeFormat.QR_CODE to "two", isDocument = true),
                    saves = false,
                    codeScan = { CodeScan(codes, setOf(0, 1)) },
                    onDismiss = {},
                    onConfirm = confirmed::add,
                    code = 1,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun theSheetOfOneCodeSharesOnlyThatCodeWithItsPage() {
        val confirmed = mutableListOf<List<PassPart>>()
        showSheet(confirmed)
        composeRule.onNodeWithText("Code 2 · Page 2").assertExists()
        composeRule.onNodeWithText("Whole pass").assertDoesNotExist()
        composeRule.onNodeWithText("Code 1", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Check that the page shows only this ticket.").assertExists()
        composeRule.onNodeWithText("A part is a copy without the issuer signature.").assertExists()

        composeRule.onNodeWithText("Share pass").performClick()

        assertThat(confirmed.single()).containsExactly(PassPart.Code(1, PassBarCodeFormat.QR_CODE, "two", page = 1))
    }

    @Test
    fun theSheetOfOneCodeCanLeaveThePageOut() {
        val confirmed = mutableListOf<List<PassPart>>()
        showSheet(confirmed)

        composeRule.onNodeWithText("Include the PDF page").performClick()
        composeRule.onNodeWithText("Share pass").performClick()

        assertThat(confirmed.single()).containsExactly(PassPart.Code(1, PassBarCodeFormat.QR_CODE, "two", page = null))
    }
}
