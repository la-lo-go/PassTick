package org.ligi.passandroid.ui.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.ligi.passandroid.R
import org.ligi.passandroid.functions.getHumanCategoryString
import org.ligi.passandroid.imports.BoardingPassCode
import org.ligi.passandroid.imports.expires
import org.ligi.passandroid.ui.state.ImportReviewAction
import org.ligi.passandroid.ui.state.ImportReviewUiState

/** The type, date, and place that the import read from the document. The user can correct each one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImportReviewDetails(state: ImportReviewUiState, onAction: (ImportReviewAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.edit_pass_type), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EditorPassTypes.forEach { type ->
                FilterChip(
                    selected = state.type == type,
                    onClick = { onAction(ImportReviewAction.SetType(type)) },
                    enabled = !state.isBusy,
                    label = { Text(stringResource(getHumanCategoryString(type))) },
                )
            }
        }
    }
    val dateLabel = if (state.type.expires) R.string.import_review_expires else R.string.import_review_start
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(dateLabel), style = MaterialTheme.typography.labelLarge)
        DatePickerField(
            label = stringResource(dateLabel),
            value = state.date,
            onValueChange = { onAction(ImportReviewAction.SetDate(it)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    OutlinedTextField(
        value = state.place,
        onValueChange = { onAction(ImportReviewAction.SetPlace(it)) },
        label = { Text(stringResource(R.string.import_review_place)) },
        singleLine = true,
        enabled = !state.isBusy,
        modifier = Modifier.fillMaxWidth(),
    )
    state.boardingPass?.let { boardingPass ->
        Text(
            text = stringResource(R.string.import_review_from_code, boardingPass.summary()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun BoardingPassCode.summary(): String =
    listOfNotNull(flight, seat, passenger, bookingReference).filter(String::isNotBlank).joinToString(" · ")
