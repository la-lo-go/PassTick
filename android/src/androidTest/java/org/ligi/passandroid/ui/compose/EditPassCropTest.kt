package org.ligi.passandroid.ui.compose

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.ligi.passandroid.imports.DocumentImportProcessor
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.model.pass.PassType
import org.ligi.passandroid.repository.PassArtworkKind
import org.ligi.passandroid.repository.ThemeMode
import org.ligi.passandroid.ui.state.EditPassAction
import org.ligi.passandroid.ui.state.PassArtworkUiModel
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.theme.PassTheme

@OptIn(ExperimentalTestApi::class)
class EditPassCropTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<EditPassAction>()

    private fun photoPass(source: ImportSource = ImportSource.IMAGE): PassUiModel {
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        return PassUiModel(
            id = "photo",
            description = "Photo ticket",
            creator = null,
            type = PassType.EVENT,
            accentColor = Color.BLUE,
            barcodeFormat = null,
            barcodeMessage = null,
            barcodeAlternativeText = null,
            fields = emptyList(),
            locations = emptyList(),
            calendarEvent = null,
            artwork = listOf(PassArtworkUiModel(PassArtworkKind.STRIP, DocumentImportProcessor.encodePng(bitmap))),
            importSource = source,
        )
    }

    private fun show(pass: PassUiModel) {
        composeRule.setContent { PassTheme(ThemeMode.LIGHT) { EditPassScreen(pass, onAction = actions::add) } }
    }

    private fun openCrop() {
        composeRule.waitUntilAtLeastOneExists(hasText("Crop image"))
        composeRule.onNodeWithText("Crop image").performClick()
        composeRule.onNodeWithTag("crop_corner_TopLeft").assertIsDisplayed()
    }

    private fun dragTopLeft() {
        composeRule.onNodeWithTag("crop_corner_TopLeft").performTouchInput { swipe(center, center + Offset(150f, 100f)) }
    }

    private fun save() = composeRule.onNodeWithContentDescription("Save and go back").performClick()

    private fun savedCrop(): NormalizedRect? =
        (actions.single() as EditPassAction.Save).draft.artworkCrops[PassArtworkKind.STRIP]

    @Test
    fun cropSavesTheNewFrame() {
        show(photoPass())
        openCrop()
        dragTopLeft()
        composeRule.onNodeWithText("Done").performClick()
        assertThat(actions).isEmpty()

        save()

        val crop = checkNotNull(savedCrop())
        assertThat(crop.left).isGreaterThan(0.05f)
        assertThat(crop.top).isGreaterThan(0.05f)
        assertThat(crop.right).isEqualTo(1f)
    }

    @Test
    fun cancelKeepsTheOldFrameAndResetRemovesIt() {
        show(photoPass())
        openCrop()
        dragTopLeft()
        composeRule.onNodeWithText("Cancel").performClick()
        openCrop()
        dragTopLeft()
        composeRule.onNodeWithText("Done").performClick()
        openCrop()
        composeRule.onNodeWithText("Reset").performClick()
        composeRule.onNodeWithText("Done").performClick()

        save()

        // Nothing changed, so the editor closes without a save.
        assertThat(actions.single()).isEqualTo(EditPassAction.Back)
    }

    @Test
    fun discardDropsTheCrop() {
        show(photoPass())
        openCrop()
        dragTopLeft()
        composeRule.onNodeWithText("Done").performClick()

        composeRule.onNodeWithContentDescription("Editor actions").performClick()
        composeRule.onNodeWithText("Discard changes").performClick()

        assertThat(actions.single()).isEqualTo(EditPassAction.Back)
    }

    @Test
    fun imageRowHasACropButton() {
        show(photoPass(ImportSource.PDF))
        composeRule.onNodeWithText("Crop image").assertDoesNotExist()
        composeRule.onNodeWithText("Images").performClick()
        composeRule.waitUntilAtLeastOneExists(hasContentDescription("Crop Banner image"))
        composeRule.onNodeWithContentDescription("Crop Banner image").performClick()
        composeRule.onNodeWithTag("crop_corner_TopLeft").assertIsDisplayed()
    }

    @Test
    fun replacementAndRemovalDropTheCrop() {
        val crop = NormalizedRect(0.2f, 0f, 1f, 1f)
        val draft = photoPass().toEditableDraft().withCrop(PassArtworkKind.STRIP, crop)
        assertThat(draft).isNotEqualTo(photoPass().toEditableDraft())

        assertThat(draft.withImage(PassArtworkKind.STRIP, Uri.EMPTY).artworkCrops).isEmpty()
        assertThat(draft.withoutImage(PassArtworkKind.STRIP, stored = true).artworkCrops).isEmpty()
        assertThat(draft.withCrop(PassArtworkKind.STRIP, NormalizedRect.Full).artworkCrops).isEmpty()
    }
}
