package org.ligi.passandroid.ui.state

import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.ZonedDateTime

sealed interface ImportReviewAction {
    data class SetTitle(val title: String) : ImportReviewAction
    data class SetAccentColor(val color: Int) : ImportReviewAction
    data class SelectCode(val index: Int?) : ImportReviewAction
    data class SetType(val type: PassType) : ImportReviewAction
    data class SetDate(val date: ZonedDateTime?) : ImportReviewAction
    data class SetPlace(val place: String) : ImportReviewAction
    data object Rotate : ImportReviewAction
    data class SetCrop(val crop: NormalizedRect) : ImportReviewAction
    data class SetCropEditing(val editing: Boolean) : ImportReviewAction
    data object Confirm : ImportReviewAction
    data object Discard : ImportReviewAction
}
