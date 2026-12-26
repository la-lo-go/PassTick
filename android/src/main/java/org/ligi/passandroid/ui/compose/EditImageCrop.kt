package org.ligi.passandroid.ui.compose

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ligi.passandroid.R
import org.ligi.passandroid.imports.DocumentImportProcessor
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.repository.PassArtworkKind
import org.ligi.passandroid.ui.state.PassDraft
import org.ligi.passandroid.ui.state.PassUiModel

/** The uncropped image of a kind: the new selection, or else the stored image. Null while it loads. */
@Composable
internal fun rememberSourceImage(pass: PassUiModel?, draft: PassDraft, kind: PassArtworkKind): Bitmap? {
    val context = LocalContext.current
    val uri = draft.artworkUpdates.firstOrNull { it.kind == kind }?.uri
    val stored = pass?.artwork?.firstOrNull { it.kind == kind }?.takeIf { kind !in draft.artworkRemovals }?.bytes
    return produceState<Bitmap?>(null, uri, stored) {
        value = withContext(Dispatchers.Default) {
            // A selected photo can carry an EXIF rotation. The save applies the same rotation.
            if (uri != null) {
                DocumentImportProcessor.decodeNormalizedBitmap(context, uri)
            } else {
                stored?.let(DocumentImportProcessor::decodePng)
            }
        }
    }.value
}

/** The image as the save will write it. */
@Composable
internal fun rememberCroppedImage(pass: PassUiModel?, draft: PassDraft, kind: PassArtworkKind): Bitmap? {
    val source = rememberSourceImage(pass, draft, kind)
    val crop = draft.artworkCrops[kind] ?: NormalizedRect.Full
    return remember(source, crop) { source?.let { DocumentImportProcessor.crop(it, crop) } }
}

/** The photo of a photo pass, so that the user can frame it at once. */
@Composable
internal fun PhotoCard(pass: PassUiModel?, draft: PassDraft, onCrop: () -> Unit) {
    val image = rememberCroppedImage(pass, draft, PassArtworkKind.STRIP) ?: return
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp),
            )
            FilledTonalButton(onClick = onCrop) {
                Icon(Icons.Default.Crop, null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.edit_pass_crop_image))
            }
        }
    }
}

/** A full-screen crop of one image. Only "Done" reports the frame. */
@Composable
internal fun CropDialog(image: Bitmap?, crop: NormalizedRect, onDone: (NormalizedRect) -> Unit, onCancel: () -> Unit) {
    var working by remember { mutableStateOf(crop) }
    // A reset starts a new crop view, so it also drops the zoom.
    var resets by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column {
                Text(
                    stringResource(R.string.edit_pass_crop_image),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(24.dp),
                )
                // The padding gives the corner handles room at the image edges.
                val content = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
                if (image == null) {
                    Spacer(content)
                } else {
                    key(resets) { CropPreview(image.asImageBitmap(), working, { working = it }, content) }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.edit_pass_crop_cancel)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        working = NormalizedRect.Full
                        resets++
                    }) { Text(stringResource(R.string.edit_pass_crop_reset)) }
                    Button(onClick = { onDone(working) }) { Text(stringResource(R.string.edit_pass_crop_done)) }
                }
            }
        }
    }
}
