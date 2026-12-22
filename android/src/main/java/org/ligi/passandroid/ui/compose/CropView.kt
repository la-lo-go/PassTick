package org.ligi.passandroid.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.ligi.passandroid.imports.NormalizedRect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private const val MinCropSize = 0.1f
private const val CropZoomDelayMillis = 2_000L
private const val CropZoomAnimationMillis = 250
private const val CropZoomFill = 0.92f
private const val CropZoomMax = 3.5f
private const val CropZoomEpsilon = 0.001f

@Composable
internal fun CropPreview(
    bitmap: ImageBitmap,
    crop: NormalizedRect,
    onCropChange: (NormalizedRect) -> Unit,
    modifier: Modifier,
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var draggedCrop by remember { mutableStateOf(crop) }
    var interactionKey by remember { mutableIntStateOf(0) }
    val zoomAnimation = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    LaunchedEffect(crop) { draggedCrop = crop }
    val imageRect = remember(boxSize, bitmap) {
        displayedImageRect(boxSize, bitmap.width, bitmap.height)
    }
    val cropRect = draggedCrop.toRect(imageRect)
    val targetScale = targetScaleFor(cropRect, boxSize)
    LaunchedEffect(interactionKey, boxSize, targetScale) {
        if (boxSize == IntSize.Zero) return@LaunchedEffect
        delay(CropZoomDelayMillis)
        zoomAnimation.animateTo(targetScale, tween(CropZoomAnimationMillis))
    }
    val zoom = zoomAnimation.value
    val translation = cropZoomTranslation(boxSize, cropRect, zoom, targetScale)
    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            .transformGestures(
                currentScale = { 1f },
                onGesture = { zoomChange, _ ->
                    if (abs(zoomChange - 1f) > CropZoomEpsilon) {
                        draggedCrop = draggedCrop.scaledAroundCenter(1f / zoomChange)
                        val scaledCropRect = draggedCrop.toRect(imageRect)
                        val scale = targetScaleFor(scaledCropRect, boxSize)
                        coroutineScope.launch { zoomAnimation.snapTo(scale) }
                    }
                },
                onGestureEnd = {
                    onCropChange(draggedCrop)
                    interactionKey++
                },
            ),
    ) {
        // The clip holds the zoomed image. The corner handles can still draw outside it.
        Box(Modifier.fillMaxSize().clipToBounds()) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = translation.x
                        translationY = translation.y
                    },
            )
        }
        CropOverlay(
            cropRect = cropRect.map(translation, zoom, boxSize),
            boxSize = boxSize,
            onCropDragStart = { coroutineScope.launch { zoomAnimation.snapTo(1f) } },
            onCropDrag = { corner, delta ->
                val localDelta = if (zoom > CropZoomEpsilon) delta / zoom else delta
                draggedCrop = draggedCrop.draggedBy(corner, localDelta, imageRect)
            },
            onCropDragEnd = {
                onCropChange(draggedCrop)
                interactionKey++
            },
        )
    }
}

private fun targetScaleFor(cropRect: Rect, boxSize: IntSize): Float {
    val cropHasArea = cropRect.width > 1f && cropRect.height > 1f
    val boxHasArea = boxSize.width > 0 && boxSize.height > 0
    if (!cropHasArea || !boxHasArea) return 1f
    return (min(boxSize.width / cropRect.width, boxSize.height / cropRect.height) * CropZoomFill)
        .coerceIn(1f, CropZoomMax)
}

/** Matches the graphics layer: scale around the layer center plus the translation that centers the crop. */
private fun cropZoomTranslation(
    boxSize: IntSize,
    cropRect: Rect,
    zoom: Float,
    targetScale: Float,
): Offset {
    if (boxSize.width <= 0 || boxSize.height <= 0) return Offset.Zero
    if (targetScale <= 1f + CropZoomEpsilon || zoom <= 1f + CropZoomEpsilon) return Offset.Zero
    val centerX = boxSize.width / 2f
    val centerY = boxSize.height / 2f
    val progress = ((zoom - 1f) / (targetScale - 1f)).coerceIn(0f, 1f)
    val pivotEndX = (centerX - cropRect.center.x * targetScale) / (1f - targetScale)
    val pivotEndY = (centerY - cropRect.center.y * targetScale) / (1f - targetScale)
    val pivotX = cropRect.center.x + (pivotEndX - cropRect.center.x) * progress
    val pivotY = cropRect.center.y + (pivotEndY - cropRect.center.y) * progress
    return Offset((pivotX - centerX) * (1f - zoom), (pivotY - centerY) * (1f - zoom))
}

private fun Rect.map(translation: Offset, zoom: Float, boxSize: IntSize): Rect {
    val centerX = boxSize.width / 2f
    val centerY = boxSize.height / 2f
    fun transformX(x: Float) = centerX + (x - centerX) * zoom + translation.x
    fun transformY(y: Float) = centerY + (y - centerY) * zoom + translation.y
    return Rect(transformX(left), transformY(top), transformX(right), transformY(bottom))
}

@Composable
private fun CropOverlay(
    cropRect: Rect,
    boxSize: IntSize,
    onCropDragStart: () -> Unit,
    onCropDrag: (CropCorner, Offset) -> Unit,
    onCropDragEnd: () -> Unit,
) {
    val dragStart = rememberUpdatedState(onCropDragStart)
    val drag = rememberUpdatedState(onCropDrag)
    val dragEnd = rememberUpdatedState(onCropDragEnd)
    Canvas(Modifier.fillMaxSize()) {
        val dim = Color.Black.copy(alpha = 0.55f)
        drawDimRect(dim, left = 0f, top = 0f, right = size.width, bottom = cropRect.top)
        drawDimRect(dim, left = 0f, top = cropRect.bottom, right = size.width, bottom = size.height)
        drawDimRect(dim, left = 0f, top = cropRect.top, right = cropRect.left, bottom = cropRect.bottom)
        drawDimRect(dim, left = cropRect.right, top = cropRect.top, right = size.width, bottom = cropRect.bottom)
        drawRect(
            color = Color.White,
            topLeft = cropRect.topLeft,
            size = cropRect.size,
            style = Stroke(width = 2.dp.toPx()),
        )
        CropCorner.entries.forEach { corner ->
            val center = cropRect.corner(corner)
            drawCircle(Color.White, radius = 9.dp.toPx(), center = center)
            drawCircle(
                color = Color.Black.copy(alpha = 0.35f),
                radius = 9.dp.toPx(),
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
    CropCorner.entries.forEach { corner ->
        Box(
            modifier = Modifier
                .offset {
                    val radius = 22.dp.toPx()
                    val x = cropRect.corner(corner).x.coerceIn(radius, (boxSize.width - radius).coerceAtLeast(radius))
                    val y = cropRect.corner(corner).y.coerceIn(radius, (boxSize.height - radius).coerceAtLeast(radius))
                    IntOffset((x - radius).roundToInt(), (y - radius).roundToInt())
                }
                .size(44.dp)
                .testTag("crop_corner_${corner.name}")
                .pointerInput(corner) {
                    detectDragGestures(
                        onDragStart = { dragStart.value() },
                        onDragEnd = { dragEnd.value() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            drag.value(corner, dragAmount)
                        },
                    )
                },
        )
    }
}

/** Draws one dim rect with all edges clipped to the canvas so it never has a negative size. */
private fun DrawScope.drawDimRect(color: Color, left: Float, top: Float, right: Float, bottom: Float) {
    val clampedLeft = left.coerceIn(0f, size.width)
    val clampedTop = top.coerceIn(0f, size.height)
    val clampedRight = right.coerceIn(0f, size.width)
    val clampedBottom = bottom.coerceIn(0f, size.height)
    drawRect(
        color = color,
        topLeft = Offset(clampedLeft, clampedTop),
        size = Size(
            width = (clampedRight - clampedLeft).coerceAtLeast(0f),
            height = (clampedBottom - clampedTop).coerceAtLeast(0f),
        ),
    )
}

/** Maps the fitted image into the preview box exactly as [ContentScale.Fit] centers it. */
private fun displayedImageRect(boxSize: IntSize, imageWidth: Int, imageHeight: Int): Rect {
    if (boxSize.width <= 0 || boxSize.height <= 0) return Rect.Zero
    if (imageWidth <= 0 || imageHeight <= 0) return Rect.Zero
    val scale = min(boxSize.width.toFloat() / imageWidth, boxSize.height.toFloat() / imageHeight)
    val width = imageWidth * scale
    val height = imageHeight * scale
    val left = (boxSize.width - width) / 2f
    val top = (boxSize.height - height) / 2f
    return Rect(left, top, left + width, top + height)
}

private fun NormalizedRect.toRect(image: Rect): Rect = Rect(
    left = image.left + this.left * image.width,
    top = image.top + this.top * image.height,
    right = image.left + this.right * image.width,
    bottom = image.top + this.bottom * image.height,
)

private fun NormalizedRect.scaledAroundCenter(factor: Float): NormalizedRect {
    val centerX = (left + right) / 2f
    val centerY = (top + bottom) / 2f
    val newWidth = (width * factor).coerceIn(MinCropSize, 1f)
    val newHeight = (height * factor).coerceIn(MinCropSize, 1f)
    val newLeft = (centerX - newWidth / 2f).coerceIn(0f, 1f - newWidth)
    val newTop = (centerY - newHeight / 2f).coerceIn(0f, 1f - newHeight)
    return NormalizedRect(newLeft, newTop, newLeft + newWidth, newTop + newHeight)
}

private fun NormalizedRect.draggedBy(corner: CropCorner, delta: Offset, image: Rect): NormalizedRect {
    if (image.width <= 0f || image.height <= 0f) return this
    val dx = delta.x / image.width
    val dy = delta.y / image.height
    return when (corner) {
        CropCorner.TopLeft -> copy(
            left = (left + dx).coerceIn(0f, right - MinCropSize),
            top = (top + dy).coerceIn(0f, bottom - MinCropSize),
        )
        CropCorner.TopRight -> copy(
            right = (right + dx).coerceIn(left + MinCropSize, 1f),
            top = (top + dy).coerceIn(0f, bottom - MinCropSize),
        )
        CropCorner.BottomLeft -> copy(
            left = (left + dx).coerceIn(0f, right - MinCropSize),
            bottom = (bottom + dy).coerceIn(top + MinCropSize, 1f),
        )
        CropCorner.BottomRight -> copy(
            right = (right + dx).coerceIn(left + MinCropSize, 1f),
            bottom = (bottom + dy).coerceIn(top + MinCropSize, 1f),
        )
    }
}

private fun Rect.corner(corner: CropCorner): Offset = when (corner) {
    CropCorner.TopLeft -> Offset(left, top)
    CropCorner.TopRight -> Offset(right, top)
    CropCorner.BottomLeft -> Offset(left, bottom)
    CropCorner.BottomRight -> Offset(right, bottom)
}

private enum class CropCorner { TopLeft, TopRight, BottomLeft, BottomRight }
