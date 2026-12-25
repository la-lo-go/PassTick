package org.ligi.passandroid.ui.compose

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.max
import org.ligi.passandroid.imports.CodeGeometry
import org.ligi.passandroid.imports.LocatedCode
import org.ligi.passandroid.imports.PixelRect
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ligi.passandroid.R
import org.ligi.passandroid.repository.PassArtworkKind
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.state.displayArtwork

/** Public because the public [PassDetailScreen] exposes it as a parameter. */
fun interface PassDocumentPages {
    suspend fun page(passId: String, pageIndex: Int, targetWidthPx: Int): ByteArray?
}

/** Public because the public [PassDetailScreen] exposes it as a parameter. */
fun interface PassCodeLocations {
    /** The codes found until now, again after each scanned page. */
    fun locate(passId: String): Flow<List<LocatedCode>>
}

/** A code of the pass on the document. [number] is the position of the code in the pass, from 1. */
internal data class DocumentHighlight(
    val location: LocatedCode,
    val number: Int,
    val onOpen: () -> Unit,
)

private val MinTouchTarget = 48.dp
// A scanner needs a clear area around the code. With 4 dp some readers do not find the code.
private val HighlightGap = 8.dp
private val HighlightShape = RoundedCornerShape(12.dp)

// The page is white in each theme, and a dark pass color looks gray on it. So the color does not follow the theme.
private val HighlightColor = Color(0xFFE65100)

private val DocumentMinHeight = 200.dp
private val DocumentMaxHeight = 560.dp
private const val DocumentWindowFraction = 0.6f
private const val PdfPageAspect = 0.7071f

@Composable
internal fun DocumentViewer(
    pass: PassUiModel,
    documentPages: PassDocumentPages?,
    highlights: List<DocumentHighlight>,
    /** The number of the code that the pass shows below the document. */
    shownCode: Int?,
    showHighlights: Boolean,
    onShowHighlightsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val artwork = remember(pass.id, pass.artwork) { pass.displayArtwork(listOf(PassArtworkKind.STRIP)) }
    val shown = if (showHighlights) highlights else emptyList()
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    // The user must also see what is below the document.
    val maxHeight = (windowHeight * DocumentWindowFraction).coerceIn(DocumentMinHeight, DocumentMaxHeight)
    val toggle: @Composable () -> Unit = {
        if (highlights.isNotEmpty()) HighlightToggle(showHighlights, onShowHighlightsChange)
    }
    BoxWithConstraints(modifier) {
        when {
            pass.hasDocument && pass.documentPageCount > 0 -> {
                val pagerState = key(pass.id) { rememberPagerState(pageCount = { pass.documentPageCount }) }
                OpenAtFirstCode(pass.id, pagerState, highlights)
                val height = (maxWidth / PdfPageAspect).coerceIn(DocumentMinHeight, maxHeight)
                DocumentFrame(Modifier.fillMaxWidth().height(height)) {
                    PagedDocument(pass, documentPages, pagerState, shown, Modifier.fillMaxSize())
                    DocumentControls(toggle, Modifier.align(Alignment.BottomCenter)) {
                        if (pass.documentPageCount > 1) PageControls(pagerState, highlights, shownCode)
                    }
                }
            }
            pass.isDocumentPass && artwork != null -> {
                val aspect = remember(artwork.bytes) { imageAspect(artwork.bytes) }
                val height = (maxWidth / aspect).coerceIn(DocumentMinHeight, maxHeight)
                DocumentFrame(Modifier.fillMaxWidth().height(height)) {
                    ArtworkDocument(pass.id, artwork.bytes, shown, Modifier.fillMaxSize())
                    DocumentControls(toggle, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }
}

/** Shows the first page with a code one time. The scan goes page by page, so its first result has that page. */
@Composable
private fun OpenAtFirstCode(passId: String, pagerState: PagerState, highlights: List<DocumentHighlight>) {
    var done by rememberSaveable(passId) { mutableStateOf(false) }
    val firstPage = highlights.minOfOrNull { it.location.pageIndex }
    LaunchedEffect(passId, firstPage) {
        if (done || firstPage == null) return@LaunchedEffect
        done = true
        // A user who already turned the page keeps that page.
        if (pagerState.currentPage == 0 && !pagerState.isScrollInProgress) pagerState.scrollToPage(firstPage)
    }
}

/** The controls are on the document, so they do not change the height of the screen content. */
@Composable
private fun DocumentControls(
    toggle: @Composable () -> Unit,
    modifier: Modifier,
    pageControls: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 8.dp).heightIn(min = MinTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = pageControls,
        )
        toggle()
    }
}

@Composable
private fun RowScope.PageControls(pagerState: PagerState, highlights: List<DocumentHighlight>, shownCode: Int?) {
    val scope = rememberCoroutineScope()
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 2.dp) {
        Text(
            text = stringResource(R.string.pass_detail_document_page, pagerState.currentPage + 1, pagerState.pageCount),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
    // One code can be on more than one page.
    val codePages = highlights.filter { it.number == shownCode }.map { it.location.pageIndex }
    if (codePages.isNotEmpty() && pagerState.currentPage !in codePages) {
        Surface(
            onClick = { scope.launch { pagerState.animateScrollToPage(codePages.first()) } },
            modifier = Modifier.weight(1f, fill = false),
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primary,
        ) {
            Text(
                text = stringResource(R.string.pass_detail_go_to_code),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun HighlightToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    FilledIconToggleButton(checked = checked, onCheckedChange = onCheckedChange) {
        Icon(Icons.Default.QrCodeScanner, stringResource(R.string.pass_detail_code_highlights))
    }
}

/** Reads only the header, so a landscape photo does not reserve portrait space. */
private fun imageAspect(bytes: ByteArray): Float {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    return if (options.outWidth > 0 && options.outHeight > 0) {
        options.outWidth.toFloat() / options.outHeight
    } else {
        1f
    }
}

@Composable
private fun DocumentFrame(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Box(content = content)
    }
}

@Composable
private fun PagedDocument(
    pass: PassUiModel,
    documentPages: PassDocumentPages?,
    pagerState: PagerState,
    highlights: List<DocumentHighlight>,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val targetWidthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { pageIndex ->
            PdfPage(
                passId = pass.id,
                pageIndex = pageIndex,
                documentPages = documentPages,
                targetWidthPx = targetWidthPx,
                highlights = highlights.filter { it.location.pageIndex == pageIndex },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun PdfPage(
    passId: String,
    pageIndex: Int,
    documentPages: PassDocumentPages?,
    targetWidthPx: Int,
    highlights: List<DocumentHighlight>,
    modifier: Modifier = Modifier,
) {
    var image by remember(passId, pageIndex) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(passId, pageIndex, targetWidthPx) {
        val bytes = documentPages?.page(passId, pageIndex, targetWidthPx) ?: return@LaunchedEffect
        image = decodeDocument(bytes)
    }
    PageContent(image, highlights, modifier)
}

@Composable
private fun ArtworkDocument(passId: String, bytes: ByteArray, highlights: List<DocumentHighlight>, modifier: Modifier) {
    var image by remember(passId) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(passId, bytes) {
        image = decodeDocument(bytes)
    }
    PageContent(image, highlights, modifier)
}

@Composable
private fun PageContent(image: ImageBitmap?, highlights: List<DocumentHighlight>, modifier: Modifier) {
    if (image == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        ZoomableImage(image, highlights, modifier)
    }
}

@Composable
private fun ZoomableImage(bitmap: ImageBitmap, highlights: List<DocumentHighlight>, modifier: Modifier = Modifier) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var container by remember { mutableStateOf(IntSize.Zero) }
    val description = stringResource(R.string.pass_detail_document_description)
    val zoomLabel = stringResource(R.string.pass_detail_document_zoom)
    val toggleZoom = {
        if (scale > 1f) {
            scale = 1f
            offset = Offset.Zero
        } else {
            scale = 2.5f
        }
    }
    Box(
        modifier
            .pointerInput(bitmap) {
                detectTapGestures(onDoubleTap = { toggleZoom() })
            }
            .onSizeChanged { container = it }
            .transformGestures(
                currentScale = { scale },
                onGesture = { zoomChange, panChange ->
                    scale = (scale * zoomChange).coerceIn(1f, 6f)
                    offset = if (scale > 1f) clampPan(offset + panChange, bitmap, container, scale) else Offset.Zero
                },
            ),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = description,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .semantics { onClick(label = zoomLabel) { toggleZoom(); true } }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        if (container != IntSize.Zero) {
            highlights.forEach { highlight ->
                val rect = CodeGeometry.placeOnView(
                    bounds = highlight.location.bounds,
                    image = bitmap.width to bitmap.height,
                    view = container.width to container.height,
                    scale = scale,
                    pan = offset.x to offset.y,
                )
                CodeHighlight(highlight, rect)
            }
        }
    }
}

/** The colored area is a small space larger than the code. The touch target has at least the minimum size. */
@Composable
private fun CodeHighlight(highlight: DocumentHighlight, rect: PixelRect) {
    val description = stringResource(R.string.pass_detail_highlighted_code, highlight.number)
    val enlargeLabel = stringResource(R.string.pass_detail_enlarge_code)
    val (codeWidth, codeHeight) = with(LocalDensity.current) {
        (rect.right - rect.left).toDp() to (rect.bottom - rect.top).toDp()
    }
    val outlineWidth = codeWidth + HighlightGap * 2
    val outlineHeight = codeHeight + HighlightGap * 2
    val width = max(outlineWidth, MinTouchTarget)
    val height = max(outlineHeight, MinTouchTarget)
    Box(
        Modifier
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .offset {
                IntOffset(
                    ((rect.left + rect.right - width.toPx()) / 2).roundToInt(),
                    ((rect.top + rect.bottom - height.toPx()) / 2).roundToInt(),
                )
            }
            .size(width, height)
            .clip(HighlightShape)
            .clickable(onClickLabel = enlargeLabel, role = Role.Button, onClick = highlight.onOpen)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(outlineWidth, outlineHeight)
                .background(HighlightColor.copy(alpha = 0.3f), HighlightShape)
                .border(3.dp, HighlightColor, HighlightShape),
        )
    }
}

/** Keeps the zoomed page edge from leaving the viewport, so panning stops at the page borders. */
private fun clampPan(offset: Offset, bitmap: ImageBitmap, container: IntSize, scale: Float): Offset {
    if (container.width == 0 || container.height == 0) return offset
    val fit = minOf(container.width.toFloat() / bitmap.width, container.height.toFloat() / bitmap.height)
    val maxX = ((bitmap.width * fit * scale - container.width) / 2f).coerceAtLeast(0f)
    val maxY = ((bitmap.height * fit * scale - container.height) / 2f).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

private suspend fun decodeDocument(bytes: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}
