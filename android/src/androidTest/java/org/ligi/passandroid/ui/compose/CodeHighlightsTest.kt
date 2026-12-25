package org.ligi.passandroid.ui.compose

import androidx.compose.ui.unit.dp
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.onNodeWithTag
import org.ligi.passandroid.repository.PassArtworkKind
import org.ligi.passandroid.repository.PassUpdate
import org.ligi.passandroid.ui.state.ImportReviewAction
import org.ligi.passandroid.ui.state.PassArtworkUiModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.map
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.data.Offset.offset
import org.junit.Rule
import org.junit.Test
import org.ligi.passandroid.TestApp
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.imports.LocatedCode
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.injections.FixedPassListPassStore
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.model.pass.PassImpl
import org.ligi.passandroid.model.pass.PassType
import org.ligi.passandroid.repository.FilePassRepository
import org.ligi.passandroid.repository.ThemeMode
import org.ligi.passandroid.ui.state.ImportReviewUiState
import org.ligi.passandroid.ui.state.PassBarcodeUiModel
import org.ligi.passandroid.ui.state.PassDetailAction
import org.ligi.passandroid.ui.state.PassUiModel
import org.ligi.passandroid.ui.theme.PassTheme
import java.io.File

/** Locates codes in real documents and drives the highlights of the pass screen with them. */
class CodeHighlightsTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private class Drawn(
        val message: String,
        val format: BarcodeFormat,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val turn: Float = 0f,
    ) {
        private val matrix = MultiFormatWriter()
            .encode(message, format, width, height, mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))

        /** The area of the bars or modules on a page. The writer can leave a margin inside the requested size. */
        val bounds: NormalizedRect
            get() {
                val (left, top, w, h) = matrix.enclosingRectangle.toList()
                // A quarter turn maps the matrix point (u, v) to (height - v, u).
                val (dx, dy, dw, dh) = if (turn == 90f) listOf(height - top - h, left, h, w) else listOf(left, top, w, h)
                return NormalizedRect(
                    (x + dx).toFloat() / PAGE_WIDTH,
                    (y + dy).toFloat() / PAGE_HEIGHT,
                    (x + dx + dw).toFloat() / PAGE_WIDTH,
                    (y + dy + dh).toFloat() / PAGE_HEIGHT,
                )
            }

        fun draw(canvas: Canvas) {
            val pixels = IntArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
            }
            val bitmap = Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
            canvas.save()
            canvas.translate(x.toFloat(), y.toFloat())
            if (turn != 0f) {
                canvas.translate(height.toFloat(), 0f)
                canvas.rotate(turn)
            }
            canvas.drawBitmap(bitmap, null, android.graphics.Rect(0, 0, width, height), null)
            canvas.restore()
        }
    }

    private fun qr(message: String, x: Int = 180, y: Int = 300, size: Int = 240) =
        Drawn(message, BarcodeFormat.QR_CODE, x, y, size, size)

    private class Stored(val repository: FilePassRepository, val store: FixedPassListPassStore, val directory: File, val id: String)

    private fun stored(name: String): Stored {
        val directory = File(context.cacheDir, name).apply {
            deleteRecursively()
            mkdirs()
        }
        File(context.cacheDir, "code-locations/$name.json").delete()
        val store = FixedPassListPassStore(listOf(PassImpl(name))).apply { pathForId = directory }
        return Stored(FilePassRepository(context, store, TestApp.tracker), store, directory, name)
    }

    private fun writePdf(target: File, pages: List<List<Drawn>>) {
        val document = PdfDocument()
        pages.forEachIndexed { index, codes ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create())
            codes.forEach { it.draw(page.canvas) }
            document.finishPage(page)
        }
        target.outputStream().use(document::writeTo)
        document.close()
    }

    private fun locate(stored: Stored): List<LocatedCode> =
        runBlocking { stored.repository.locateCodes(stored.id).getOrThrow().codes }

    private fun assertPlace(code: LocatedCode, drawn: Drawn) {
        val expected = drawn.bounds
        assertThat(code.bounds.left).describedAs("left of %s", drawn.message).isCloseTo(expected.left, offset(TOLERANCE))
        assertThat(code.bounds.top).describedAs("top of %s", drawn.message).isCloseTo(expected.top, offset(TOLERANCE))
        assertThat(code.bounds.right).describedAs("right of %s", drawn.message).isCloseTo(expected.right, offset(TOLERANCE))
        assertThat(code.bounds.bottom).describedAs("bottom of %s", drawn.message).isCloseTo(expected.bottom, offset(TOLERANCE))
    }

    @Test
    fun everyCodeOfEveryPageIsLocated() {
        val stored = stored("highlights-pages")
        val first = qr("ticket-one", x = 60, y = 80, size = 160)
        val second = qr("ticket-two", x = 360, y = 560, size = 160)
        val again = qr("ticket-one")
        writePdf(File(stored.directory, "source.pdf"), listOf(listOf(first, second), emptyList(), listOf(again)))

        val codes = locate(stored)

        assertThat(codes.map { it.message to it.pageIndex })
            .containsExactlyInAnyOrder("ticket-one" to 0, "ticket-two" to 0, "ticket-one" to 2)
        assertPlace(codes.single { it.message == "ticket-two" }, second)
        assertPlace(codes.single { it.pageIndex == 2 }, again)
    }

    @Test
    fun turnedAndOneDimensionalCodesInAPhotoAreLocated() {
        val stored = stored("highlights-photo")
        val flat = Drawn("FLAT-128", BarcodeFormat.CODE_128, 100, 80, 400, 110)
        val turned = Drawn("TURNED-128", BarcodeFormat.CODE_128, 80, 320, 400, 110, turn = 90f)
        val upsideDown = Drawn("UPSIDE-QR", BarcodeFormat.QR_CODE, 300, 500, 200, 200)
        val photo = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        photo.eraseColor(Color.WHITE)
        val canvas = Canvas(photo)
        listOf(flat, turned, upsideDown).forEach { it.draw(canvas) }
        File(stored.directory, "strip.jpg").outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val codes = locate(stored)

        assertThat(codes.map { it.message }).containsExactlyInAnyOrder("FLAT-128", "TURNED-128", "UPSIDE-QR")
        listOf(flat, turned, upsideDown).forEach { drawn -> assertPlace(codes.single { it.message == drawn.message }, drawn) }
    }

    @Test
    fun theCacheFollowsTheSourceFileAndGoesWithThePass() {
        val stored = stored("highlights-cache")
        val pdf = File(stored.directory, "source.pdf")
        val cache = File(context.cacheDir, "code-locations/highlights-cache.json")
        writePdf(pdf, listOf(listOf(qr("before"))))
        assertThat(locate(stored).map { it.message }).containsExactly("before")
        assertThat(cache).exists()
        assertThat(stored.directory.list()).containsExactly("source.pdf")

        writePdf(pdf, listOf(listOf(qr("after")), listOf(qr("more"))))
        assertThat(locate(stored).map { it.message }).containsExactly("after", "more")

        cache.writeText("{")
        assertThat(locate(stored).map { it.message }).containsExactly("after", "more")

        val deleting = object : org.ligi.passandroid.model.PassStore by stored.store {
            override fun deletePassWithId(id: String) = true
        }
        runBlocking { FilePassRepository(context, deleting, TestApp.tracker).delete(stored.id) }
        assertThat(cache).doesNotExist()
    }

    private val tickets = listOf("seat-one", "seat-two", "seat-three")
    private var showHighlights by mutableStateOf(true)
    private val actions = mutableListOf<PassDetailAction>()

    private fun showPass(pages: Int, heldCodes: Int = pages, blankPages: Int = 0) {
        val stored = stored("highlights-screen-$pages")
        writePdf(File(stored.directory, "source.pdf"), List(blankPages) { emptyList<Drawn>() } + tickets.take(pages).map { listOf(qr(it)) })
        val pass = PassUiModel(
            id = stored.id,
            description = "Concert",
            creator = "Hall",
            type = PassType.EVENT,
            accentColor = 0xFF2859C5.toInt(),
            barcodeFormat = PassBarCodeFormat.QR_CODE,
            barcodeMessage = tickets.first(),
            barcodeAlternativeText = "Seat 1",
            fields = emptyList(),
            locations = emptyList(),
            calendarEvent = null,
            hasDocument = true,
            documentPageCount = blankPages + pages,
            barcodes = tickets.take(heldCodes).mapIndexed { index, message ->
                PassBarcodeUiModel(PassBarCodeFormat.QR_CODE, message, "Seat ${index + 1}")
            },
        )
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) {
                PassDetailScreen(
                    pass = pass,
                    documentPages = { id, page, width -> stored.repository.renderDocumentPage(id, page, width).getOrNull() },
                    codeLocations = { id -> stored.repository.codeScans(id).map { it.codes } },
                    showCodeHighlights = showHighlights,
                    onAction = { action ->
                        actions += action
                        if (action is PassDetailAction.SetShowCodeHighlights) showHighlights = action.value
                    },
                )
            }
        }
        waitForDescription("Code 1 on the document")
    }

    private fun waitForDescription(description: String) {
        composeRule.waitUntil(90_000) {
            composeRule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun assertExpanded(seat: String) {
        composeRule.onNode(hasContentDescription("Expanded pass code") and hasAnyAncestor(isDialog())).assertExists()
        composeRule.onNode(hasText(seat) and hasAnyAncestor(isDialog())).assertExists()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("Expanded pass code").fetchSemanticsNodes().isEmpty()
        }
    }

    // The pager can keep the page that it left.
    private fun document(): SemanticsNodeInteraction {
        val pages = composeRule.onAllNodesWithContentDescription("Pass document")
        return pages[(0 until pages.fetchSemanticsNodes().size).first { pages[it].isDisplayed() }]
    }

    private fun highlight(number: Int) = composeRule.onNodeWithContentDescription("Code $number on the document")

    @Test
    fun aHighlightEnlargesItsCodeAlsoAfterAPageSwipeAndAZoom() {
        showPass(pages = 3)
        capture("t1-highlight-page-1")

        highlight(1).performClick()
        assertExpanded("Seat 1")

        document().performTouchInput { swipeLeft() }
        waitForDescription("Code 2 on the document")
        composeRule.onNodeWithText("Page 2 of 3").assertExists()
        highlight(2).performClick()
        assertExpanded("Seat 2")

        // The outline has a fixed space on each side of the code.
        val gap = with(composeRule.density) { 16.dp.toPx() }
        val small = highlight(2).fetchSemanticsNode().size.width - gap
        document().performTouchInput { doubleClick(percentOffset(0.1f, 0.3f)) }
        composeRule.waitForIdle()
        val zoomed = highlight(2).fetchSemanticsNode().size.width - gap
        assertThat(zoomed / small).isCloseTo(2.5f, offset(0.1f))
        capture("t1-highlight-zoomed")
        // A finger moves a little during a tap. The zoomed page must not take this as a pan.
        highlight(2).performTouchInput {
            down(center)
            moveBy(Offset(2f, 2f))
            up()
        }
        assertExpanded("Seat 2")

        val before = highlight(2).fetchSemanticsNode().positionInRoot
        document().performTouchInput {
            down(percentOffset(0.2f, 0.5f))
            moveTo(percentOffset(0.35f, 0.5f))
            up()
        }
        composeRule.waitForIdle()
        assertThat(highlight(2).fetchSemanticsNode().positionInRoot.x).isGreaterThan(before.x)
        composeRule.onNodeWithText("Page 2 of 3").assertExists()
    }

    @Test
    fun aPinchZoomsTheDocumentAndASwipeTurnsTheCodePager() {
        showPass(pages = 3)
        val small = highlight(1).fetchSemanticsNode().size.width

        document().performTouchInput {
            pinch(
                percentOffset(0.4f, 0.3f),
                percentOffset(0.2f, 0.3f),
                percentOffset(0.6f, 0.3f),
                percentOffset(0.8f, 0.3f),
            )
        }
        composeRule.waitForIdle()
        assertThat(highlight(1).fetchSemanticsNode().size.width).isGreaterThan(small * 3 / 2)

        // The label is outside the code pager, so this scrolls the screen and not the pager.
        composeRule.onNodeWithText("Code 1 of 3").performScrollTo()
        composeRule.onNodeWithContentDescription("Pass code. Hold or tap to enlarge").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Code 2 of 3").assertExists()
    }

    @Test
    fun oneFingerStillMovesTheZoomedImportPreview() {
        val image = Bitmap.createBitmap(PAGE_WIDTH, PAGE_WIDTH, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        qr("import-preview", x = 200, y = 200, size = 200).draw(Canvas(image))
        val png = java.io.ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) {
                ImportReviewScreen(
                    reviewState(png.toByteArray()),
                    onAction = {},
                )
            }
        }
        composeRule.waitForIdle()
        val root = composeRule.onNode(isRoot())
        root.performTouchInput { doubleClick(percentOffset(0.5f, 0.3f)) }
        composeRule.waitForIdle()
        val zoomed = root.captureToImage().asAndroidBitmap()
        root.performTouchInput { swipe(percentOffset(0.7f, 0.3f), percentOffset(0.3f, 0.3f), 400) }
        composeRule.waitForIdle()

        assertThat(root.captureToImage().asAndroidBitmap().sameAs(zoomed)).isFalse()
    }

    private fun bounds(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot

    private fun assertInDocument(node: SemanticsNodeInteraction) {
        val page = bounds(document())
        val control = bounds(node)
        assertThat(control.top).isGreaterThanOrEqualTo(page.top)
        assertThat(control.bottom).isLessThanOrEqualTo(page.bottom)
        assertThat(control.right).isLessThanOrEqualTo(page.right)
    }

    @Test
    fun theJumpAndTheToggleAreInTheViewerAndTheJumpHidesOnThePageOfTheCode() {
        showPass(pages = 3)
        // The first code is on the first page, so no jump is necessary.
        composeRule.onNodeWithText("Go to code").assertDoesNotExist()
        repeat(2) {
            composeRule.onNodeWithContentDescription("Next code").performScrollTo().performClick()
            composeRule.waitForIdle()
        }
        // The dialog shows the code on screen, not the first code.
        composeRule.onNodeWithContentDescription("Pass code. Hold or tap to enlarge").performClick()
        assertExpanded("Seat 3")

        // The element of a page comes when that page is scanned.
        composeRule.waitUntil(90_000) { composeRule.onAllNodesWithText("Go to code").fetchSemanticsNodes().isNotEmpty() }
        val jump = composeRule.onNodeWithText("Go to code")
        val toggle = composeRule.onNodeWithContentDescription("Code highlights")
        toggle.performScrollTo()
        assertInDocument(jump)
        assertInDocument(toggle)
        assertThat(bounds(toggle).left).isGreaterThanOrEqualTo(bounds(jump).right)
        assertThat(jump.fetchSemanticsNode().touchBoundsInRoot.height)
            .isGreaterThanOrEqualTo(with(composeRule.density) { 48.dp.toPx() } - 1)
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Go to code", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertThat(layouts.single().isLineEllipsized(0)).isFalse()
        capture("t5-jump-button")

        val codeLabel = composeRule.onNodeWithText("Code 3 of 3")
        val before = bounds(codeLabel).top - bounds(document()).top
        jump.performClick()
        waitForDescription("Code 3 on the document")
        composeRule.onNodeWithText("Page 3 of 3").assertExists()
        jump.assertDoesNotExist()
        assertThat(bounds(codeLabel).top - bounds(document()).top).isCloseTo(before, offset(1f))
        capture("t5-after-jump")

        toggle.performClick()
        composeRule.waitForIdle()
        highlight(3).assertDoesNotExist()
        assertThat(actions).contains(PassDetailAction.SetShowCodeHighlights(false))
        capture("t5-highlights-off")
    }

    @Test
    fun aPassWithOneCodeShowsTheJumpOnlyOnAnotherPage() {
        showPass(pages = 3, heldCodes = 1)
        composeRule.onNodeWithText("Go to code").assertDoesNotExist()

        document().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Go to code").assertExists()
        composeRule.onNodeWithText("Code 1 of 1").assertDoesNotExist()
    }

    @Test
    fun theDocumentOpensAtTheFirstPageWithACodeOneTime() {
        showPass(pages = 2, blankPages = 1)
        composeRule.onNodeWithText("Page 2 of 3").assertExists()

        document().performTouchInput { swipeRight() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Page 1 of 3").assertExists()
    }

    @Test
    fun theCodeIsOneTapAwayWhileItsCardIsOutOfView() {
        showPass(pages = 3)
        val window = composeRule.activity.window.decorView.height
        assertThat(document().fetchSemanticsNode().size.height).isLessThanOrEqualTo((window * 0.6f).toInt() + 1)
        capture("show-code-button")

        composeRule.onNodeWithContentDescription("Show code").performClick()
        assertExpanded("Seat 1")

        composeRule.onNodeWithContentDescription("Share code 1").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Show code").assertDoesNotExist()
    }

    @Test
    fun aOnePageDocumentHasNoJumpButton() {
        showPass(pages = 1)

        assertThat(composeRule.onAllNodesWithText("Go to code").fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun aCropOfThePhotoNeedsANewScanAndOtherChangesDoNot() {
        val stored = stored("highlights-crop")
        val photo = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        photo.eraseColor(Color.WHITE)
        qr("cropped-ticket", x = 200, y = 200, size = 200).draw(Canvas(photo))
        val strip = File(stored.directory, "strip.jpg")
        strip.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        fun photoPass(notes: String) = PassUiModel(
            id = stored.id,
            description = "Photo",
            creator = null,
            type = PassType.EVENT,
            accentColor = 0xFF2859C5.toInt(),
            barcodeFormat = PassBarCodeFormat.QR_CODE,
            barcodeMessage = "cropped-ticket",
            barcodeAlternativeText = null,
            fields = emptyList(),
            locations = emptyList(),
            calendarEvent = null,
            notes = notes,
            importSource = ImportSource.IMAGE,
            artwork = listOf(PassArtworkUiModel(PassArtworkKind.STRIP, bestArtworkBytes(stored.directory))),
        )
        var pass by mutableStateOf(photoPass(""))
        var scans = 0
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) {
                PassDetailScreen(
                    pass = pass,
                    codeLocations = { id ->
                        scans++
                        stored.repository.codeScans(id).map { it.codes }
                    },
                    onAction = {},
                )
            }
        }
        waitForDescription("Code 1 on the document")
        val before = locate(stored).single()
        val cache = File(context.cacheDir, "code-locations/highlights-crop.json")
        cache.setLastModified(1_000)

        runBlocking {
            stored.repository.setNotes(stored.id, "Gate 4")
            stored.repository.recordUse(stored.id)
        }
        pass = photoPass("Gate 4")
        composeRule.waitForIdle()
        locate(stored)

        assertThat(scans).isEqualTo(1)
        assertThat(cache.lastModified()).isEqualTo(1_000)

        val crop = NormalizedRect(0.25f, 0.2f, 0.75f, 0.6f)
        runBlocking {
            stored.repository.update(
                stored.id,
                PassUpdate(
                    description = "Photo",
                    creator = "",
                    type = PassType.EVENT,
                    accentColor = 0,
                    fields = emptyList(),
                    artworkCrops = mapOf(PassArtworkKind.STRIP to crop),
                ),
            )
        }
        pass = photoPass("Gate 4")
        composeRule.waitUntil(90_000) { scans == 2 }
        composeRule.waitForIdle()

        val after = locate(stored).single()
        assertThat(after.bounds.width).isCloseTo(before.bounds.width / crop.width, offset(TOLERANCE))
        assertThat(after.bounds.left).isCloseTo((before.bounds.left - crop.left) / crop.width, offset(TOLERANCE))
        assertThat(after.bounds.top).isCloseTo((before.bounds.top - crop.top) / crop.height, offset(TOLERANCE))
        waitForDescription("Code 1 on the document")
        capture("t1-highlight-after-crop")
    }

    private fun bestArtworkBytes(directory: File): ByteArray =
        checkNotNull(directory.listFiles { file -> file.name.startsWith("strip") }).single().readBytes()

    @Test
    fun aPinchAndACornerDragStillCropInTheImportReview() {
        val image = Bitmap.createBitmap(PAGE_WIDTH, PAGE_WIDTH, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.MAGENTA)
        val png = java.io.ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val crops = mutableListOf<NormalizedRect>()
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) {
                ImportReviewScreen(
                    reviewState(png.toByteArray()).copy(cropEditing = true),
                    onAction = { if (it is ImportReviewAction.SetCrop) crops += it.crop },
                )
            }
        }
        composeRule.onNode(isRoot()).performTouchInput { pinchOut(0.3f) }
        composeRule.waitForIdle()
        assertThat(crops.last().width).isLessThan(0.9f)

        val pinched = crops.size
        // The buttons of the preview cover the top left handle after the zoom.
        composeRule.onNodeWithTag("crop_corner_BottomRight").performTouchInput { swipe(center, center - Offset(100f, 80f)) }
        composeRule.waitForIdle()
        assertThat(crops.size).isGreaterThan(pinched)
        assertThat(crops.last().right).isLessThan(crops[pinched - 1].right)
    }

    @Test
    fun aPinchAndACornerDragStillCropInTheEditor() {
        val image = Bitmap.createBitmap(PAGE_WIDTH, PAGE_WIDTH, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.MAGENTA)
        var done: NormalizedRect? = null
        composeRule.setContent {
            PassTheme(ThemeMode.LIGHT) { CropDialog(image, NormalizedRect.Full, onDone = { done = it }, onCancel = {}) }
        }
        composeRule.onNode(isRoot() and hasAnyDescendant(hasText("Done"))).performTouchInput { pinchOut(0.5f) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crop_corner_TopLeft").performTouchInput { swipe(center, center + Offset(100f, 80f)) }
        composeRule.onNodeWithText("Done").performClick()

        val crop = checkNotNull(done)
        assertThat(crop.right).isLessThan(0.95f)
        assertThat(crop.left).isGreaterThan(1f - crop.right)
    }

    private fun TouchInjectionScope.pinchOut(y: Float) = pinch(
        percentOffset(0.4f, y),
        percentOffset(0.2f, y),
        percentOffset(0.6f, y),
        percentOffset(0.8f, y),
    )

    private fun reviewState(png: ByteArray) = ImportReviewUiState(
        draftId = "draft",
        source = ImportSource.IMAGE,
        title = "Ticket",
        accentColor = Color.BLUE,
        suggestedAccentColor = Color.BLUE,
        pageCount = 1,
        previewPng = png,
        detectedCodes = emptyList(),
        selectedCodeIndices = emptySet(),
    )

    @Test
    fun theScanTimeOfAPdfPageWithTextAndCodes() {
        val stored = stored("highlights-time")
        val document = PdfDocument()
        val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val paint = android.graphics.Paint().apply { textSize = 14f }
        repeat(30) { page.canvas.drawText("Row $it: conditions of the ticket and the name of the event", 40f, 40f + it * 26, paint) }
        qr("timed-ticket").draw(page.canvas)
        document.finishPage(page)
        File(stored.directory, "source.pdf").outputStream().use(document::writeTo)
        document.close()

        val start = System.currentTimeMillis()
        val codes = locate(stored)

        android.util.Log.i("CodeHighlightsTest", "scan time of one page: ${System.currentTimeMillis() - start} ms")
        assertThat(codes.map { it.message }).contains("timed-ticket")
    }

    private fun capture(name: String) {
        composeRule.waitForIdle()
        val bitmap = composeRule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap()
        val directory = File(context.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val PAGE_WIDTH = 600
        const val PAGE_HEIGHT = 850
        const val TOLERANCE = 0.025f
    }
}
