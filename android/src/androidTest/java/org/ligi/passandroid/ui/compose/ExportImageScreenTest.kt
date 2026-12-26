package org.ligi.passandroid.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.model.pass.PassType
import org.ligi.passandroid.repository.PassExportSettings
import org.ligi.passandroid.repository.ThemeMode
import org.ligi.passandroid.ui.state.PassBarcodeUiModel
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.theme.PassTheme

class ExportImageScreenTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aPartThatCannotBeBuiltShowsAReadableText() {
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) {
                ExportImageScreen(
                    pass = passWithTwoCodes(),
                    settings = PassExportSettings(),
                    codeOnTop = false,
                    isBusy = false,
                    partPass = { _, _ -> null },
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("One code").performScrollTo().performClick()

        composeRule.onNodeWithText("This part cannot be exported.").assertIsDisplayed()
        composeRule.onNodeWithText("%1\$s", substring = true).assertDoesNotExist()
    }

    private fun passWithTwoCodes() = PassUiModel(
        id = "pass",
        description = "Concert",
        creator = "Example issuer",
        type = PassType.EVENT,
        accentColor = 0xFF2859C5.toInt(),
        barcodeFormat = null,
        barcodeMessage = null,
        barcodeAlternativeText = null,
        fields = emptyList(),
        locations = emptyList(),
        calendarEvent = null,
        barcodes = listOf("one", "two").map { PassBarcodeUiModel(PassBarCodeFormat.QR_CODE, it, null) },
    )
}
