package org.ligi.passandroid.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.repository.ThemeMode
import org.ligi.passandroid.ui.state.EditPassAction
import org.ligi.passandroid.ui.state.ImportReviewAction
import org.ligi.passandroid.ui.state.ImportReviewUiState
import org.ligi.passandroid.ui.theme.PassTheme

/** System Back and the arrow follow one rule: they ask before the work of the user is lost. */
class DiscardQuestionTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun systemBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun showImport(isBusy: Boolean = false): List<ImportReviewAction> {
        val actions = mutableListOf<ImportReviewAction>()
        val state = ImportReviewUiState(
            draftId = "draft",
            source = ImportSource.PDF,
            title = "Ticket",
            accentColor = 0,
            suggestedAccentColor = 0,
            pageCount = 1,
            previewPng = ByteArray(0),
            detectedCodes = emptyList(),
            selectedCodeIndices = emptySet(),
            isBusy = isBusy,
        )
        composeRule.setContent { PassTheme(ThemeMode.LIGHT) { ImportReviewScreen(state, actions::add) } }
        return actions
    }

    private fun showNewPass(): List<EditPassAction> {
        val actions = mutableListOf<EditPassAction>()
        composeRule.setContent { PassTheme(ThemeMode.LIGHT) { EditPassScreen(pass = null, onAction = actions::add) } }
        return actions
    }

    @Test
    fun systemBackAsksBeforeAnImportIsLost() {
        val actions = showImport()

        systemBack()
        composeRule.onNodeWithText("Discard import?").assertExists()
        assertThat(actions).isEmpty()
        composeRule.onNodeWithText("Keep editing").performClick()
        composeRule.onNodeWithText("Discard import?").assertDoesNotExist()
        assertThat(actions).isEmpty()

        systemBack()
        composeRule.onNodeWithText("Discard").performClick()
        assertThat(actions).containsExactly(ImportReviewAction.Discard)
    }

    @Test
    fun anImportThatIsSavedCannotBeDiscarded() {
        val actions = showImport(isBusy = true)

        systemBack()

        composeRule.onNodeWithText("Discard import?").assertDoesNotExist()
        assertThat(actions).isEmpty()
    }

    @Test
    fun anEmptyNewPassClosesWithoutAQuestion() {
        val actions = showNewPass()

        systemBack()

        assertThat(actions).containsExactly(EditPassAction.Back)
    }

    @Test
    fun systemBackAndTheArrowAskBeforeANewPassIsLost() {
        val actions = showNewPass()
        composeRule.onNode(hasText("Name") and hasSetTextAction()).performTextInput("Gym")

        systemBack()
        composeRule.onNodeWithText("Discard this pass?").assertExists()
        composeRule.onNodeWithText("Keep editing").performClick()
        composeRule.onNode(hasText("Gym") and hasSetTextAction()).assertExists()
        assertThat(actions).isEmpty()

        composeRule.onNodeWithContentDescription("Discard changes").performClick()
        composeRule.onNodeWithText("Discard").performClick()
        assertThat(actions).containsExactly(EditPassAction.Back)
    }
}
