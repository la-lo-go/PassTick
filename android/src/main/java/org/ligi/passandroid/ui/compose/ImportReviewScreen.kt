package org.ligi.passandroid.ui.compose

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.ligi.passandroid.R
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.ui.state.ImportReviewAction
import org.ligi.passandroid.ui.state.ImportReviewUiState

private const val CodeTagMaxChars = 30
private val PreviewMinHeight = 240.dp
private val PreviewMaxHeight = 520.dp

private val AccentPalette = listOf(
    0xFF3D73E9.toInt(),
    0xFF006C4C.toInt(),
    0xFF6750A4.toInt(),
    0xFFB3261E.toInt(),
    0xFFE07A00.toInt(),
    0xFF00639B.toInt(),
    0xFF6D4C41.toInt(),
    0xFF546E7A.toInt(),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportReviewScreen(
    state: ImportReviewUiState,
    onAction: (ImportReviewAction) -> Unit,
) {
    var discardConfirmationVisible by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.import_review_title)) },
                navigationIcon = {
                    IconButton(onClick = { discardConfirmationVisible = true }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.import_review_discard))
                    }
                },
            )
        },
        floatingActionButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallFloatingActionButton(
                    onClick = { if (!state.isBusy) discardConfirmationVisible = true },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Icon(Icons.Default.Close, stringResource(R.string.import_review_discard))
                }
                ExtendedFloatingActionButton(
                    onClick = { if (!state.isBusy) onAction(ImportReviewAction.Confirm) },
                ) {
                    if (state.isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Check, null)
                    }
                    Text(stringResource(R.string.import_review_save))
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Preview(state, onAction)
            TitleField(state, onAction)
            AccentColorRow(state, onAction)
            CodeSection(state, onAction)
        }
    }
    if (discardConfirmationVisible) {
        DiscardConfirmationDialog(
            onConfirm = {
                discardConfirmationVisible = false
                onAction(ImportReviewAction.Discard)
            },
            onDismiss = { discardConfirmationVisible = false },
        )
    }
}

@Composable
private fun Preview(state: ImportReviewUiState, onAction: (ImportReviewAction) -> Unit) {
    val bytes = if (state.cropEditing) state.previewPng else state.displayPng
    val image = remember(bytes) {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val imageAspect = image?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height } ?: 1.5f
        val frameHeight = (maxWidth / imageAspect).coerceIn(PreviewMinHeight, PreviewMaxHeight)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(frameHeight)
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            if (image != null) {
                if (state.cropEditing) {
                    CropPreview(
                        bitmap = image,
                        crop = state.crop,
                        onCropChange = { onAction(ImportReviewAction.SetCrop(it)) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    ZoomablePreview(bitmap = image, modifier = Modifier.fillMaxSize())
                }
            }
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                shadowElevation = 4.dp,
            ) {
                Row(Modifier.padding(horizontal = 4.dp)) {
                    IconButton(
                        onClick = { onAction(ImportReviewAction.Rotate) },
                        enabled = !state.isBusy,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, stringResource(R.string.import_review_rotate))
                    }
                    if (state.cropEditing) {
                        FilledIconButton(
                            onClick = { onAction(ImportReviewAction.SetCropEditing(false)) },
                            enabled = !state.isBusy,
                            colors = IconButtonDefaults.filledIconButtonColors(),
                        ) {
                            Icon(Icons.Default.Check, stringResource(R.string.import_review_crop_done))
                        }
                    } else {
                        IconButton(
                            onClick = { onAction(ImportReviewAction.SetCropEditing(true)) },
                            enabled = !state.isBusy,
                        ) {
                            Icon(Icons.Default.Crop, stringResource(R.string.import_review_crop))
                        }
                    }
                }
            }
            if (state.isBusy) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.import_review_preparing))
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomablePreview(bitmap: ImageBitmap, modifier: Modifier) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .transformGestures(
                currentScale = { scale },
                onGesture = { zoomChange, panChange ->
                    scale = (scale * zoomChange).coerceIn(1f, 6f)
                    offset = if (scale > 1f) offset + panChange else Offset.Zero
                },
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

@Composable
private fun TitleField(state: ImportReviewUiState, onAction: (ImportReviewAction) -> Unit) {
    OutlinedTextField(
        value = state.title,
        onValueChange = { onAction(ImportReviewAction.SetTitle(it)) },
        label = { Text(stringResource(R.string.import_review_name)) },
        singleLine = true,
        enabled = !state.isBusy,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentColorRow(state: ImportReviewUiState, onAction: (ImportReviewAction) -> Unit) {
    val swatches = remember(state.suggestedAccentColor) {
        listOf(state.suggestedAccentColor) + AccentPalette.filter { it != state.suggestedAccentColor }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.import_review_color), style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            swatches.forEach { color ->
                AccentSwatch(
                    color = color,
                    selected = color == state.accentColor,
                    onClick = { onAction(ImportReviewAction.SetAccentColor(color)) },
                )
            }
        }
    }
}

@Composable
private fun AccentSwatch(color: Int, selected: Boolean, onClick: () -> Unit) {
    val swatchColor = Color(color)
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(swatchColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = if (swatchColor.luminance() > 0.5f) Color.Black else Color.White,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodeSection(state: ImportReviewUiState, onAction: (ImportReviewAction) -> Unit) {
    val selectedCode = state.selectedCodeIndices.minOrNull()?.let(state.detectedCodes::getOrNull)
    val title = if (selectedCode != null) {
        stringResource(R.string.import_review_code_detected, selectedCode.format.codeTypeLabel())
    } else {
        stringResource(R.string.import_review_code)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        if (state.detectedCodes.isEmpty()) {
            Text(
                text = stringResource(R.string.import_review_code_not_detected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.detectedCodes.forEachIndexed { index, code ->
                    val selected = index in state.selectedCodeIndices
                    FilterChip(
                        selected = selected,
                        onClick = { onAction(ImportReviewAction.SelectCode(index)) },
                        label = { Text(truncateCodeMessage(code.message)) },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                FilterChip(
                    selected = state.selectedCodeIndices.isEmpty(),
                    onClick = { onAction(ImportReviewAction.SelectCode(null)) },
                    label = { Text(stringResource(R.string.import_review_code_none)) },
                )
            }
        }
    }
}

private fun PassBarCodeFormat.codeTypeLabel(): String = when (this) {
    PassBarCodeFormat.QR_CODE -> "QR code"
    PassBarCodeFormat.AZTEC -> "Aztec"
    PassBarCodeFormat.CODABAR -> "Codabar"
    PassBarCodeFormat.CODE_39 -> "Code 39"
    PassBarCodeFormat.CODE_93 -> "Code 93"
    PassBarCodeFormat.CODE_128 -> "Code 128"
    PassBarCodeFormat.DATA_MATRIX -> "Data Matrix"
    PassBarCodeFormat.EAN_8 -> "EAN-8"
    PassBarCodeFormat.EAN_13 -> "EAN-13"
    PassBarCodeFormat.ITF -> "ITF"
    PassBarCodeFormat.PDF_417 -> "PDF417"
    PassBarCodeFormat.UPC_A -> "UPC-A"
    PassBarCodeFormat.UPC_E -> "UPC-E"
}

private fun truncateCodeMessage(message: String): String =
    if (message.length > CodeTagMaxChars) message.take(CodeTagMaxChars) + "…" else message

@Composable
private fun DiscardConfirmationDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_review_discard_title)) },
        text = { Text(stringResource(R.string.import_review_discard_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.import_review_discard))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.import_review_keep_editing))
            }
        },
    )
}
