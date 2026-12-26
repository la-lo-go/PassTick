package org.ligi.passandroid.repository

import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlinx.coroutines.runBlocking
import net.lingala.zip4j.ZipFile
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import org.ligi.passandroid.R
import org.ligi.passandroid.TestApp
import org.ligi.passandroid.export.PassExportRequest
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.export.pageFor
import org.ligi.passandroid.functions.APP
import org.ligi.passandroid.imports.DocumentImportProcessor
import org.ligi.passandroid.imports.ImportEdits
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.injections.FixedPassListPassStore
import org.ligi.passandroid.model.AndroidFileSystemPassStore
import org.ligi.passandroid.model.createPassMoshi
import org.ligi.passandroid.model.pass.BarCode
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.model.pass.PassField
import org.ligi.passandroid.model.pass.PassImpl
import org.ligi.passandroid.model.pass.PassLocation
import org.ligi.passandroid.platform.AndroidPlatformActions
import org.ligi.passandroid.platform.PassImageExporter
import org.ligi.passandroid.platform.createDownload
import org.ligi.passandroid.platform.exportLabels
import org.ligi.passandroid.ui.state.PassUiModel
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A part of a pass goes to another person, so these tests read every file of the part. */
class PassPartExportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val moshi = createPassMoshi()

    private class Stored(val repository: FilePassRepository, val directory: File, val pass: PassImpl)

    private fun stored(
        name: String,
        messages: List<String>,
        source: ImportSource? = ImportSource.PDF,
        app: String? = null,
        description: String = "Concert",
        edit: PassImpl.() -> Unit = {},
    ): Stored {
        val directory = File(context.cacheDir, name).apply {
            deleteRecursively()
            mkdirs()
        }
        File(context.cacheDir, "code-locations/$name.json").delete()
        val pass = PassImpl(name).apply {
            this.description = description
            this.app = app
            importSource = source
            documentPageCount = if (source == null) 0 else messages.size
            serial = "serial-of-the-original"
            passIdent = "ident-of-the-original"
            authToken = "token-of-the-original"
            webServiceURL = "https://example.invalid/original"
            val codes = messages.map { BarCode(PassBarCodeFormat.QR_CODE, it) }
            barCode = codes.firstOrNull()
            barCodes = codes.drop(1).toMutableList()
            edit()
        }
        File(directory, "main.json").writeText(moshi.adapter(PassImpl::class.java).toJson(pass))
        val store = FixedPassListPassStore(listOf(pass)).apply { pathForId = directory }
        return Stored(FilePassRepository(context, store, TestApp.tracker), directory, pass)
    }

    private fun Stored.code(index: Int, includePage: Boolean = true): PassPart.Code {
        val code = (listOfNotNull(pass.barCode) + pass.barCodes)[index]
        val snapshot = PassBarcodeSnapshot(code.format, code.message, code.alternativeText)
        val page = runBlocking { repository.locateCodes(pass.id) }.getOrNull()?.pageFor(snapshot)
        return PassPart.Code(index, code.format!!, code.message.orEmpty(), page.takeIf { includePage })
    }

    private fun drawCodes(canvas: Canvas, messages: List<String>) = messages.forEachIndexed { index, message ->
        val matrix = MultiFormatWriter().encode(message, BarcodeFormat.QR_CODE, CODE_SIZE, CODE_SIZE)
        val pixels = IntArray(CODE_SIZE * CODE_SIZE) { if (matrix[it % CODE_SIZE, it / CODE_SIZE]) Color.BLACK else Color.WHITE }
        val bitmap = Bitmap.createBitmap(pixels, CODE_SIZE, CODE_SIZE, Bitmap.Config.ARGB_8888)
        val top = 80 + index * (CODE_SIZE + 80)
        canvas.drawBitmap(bitmap, null, Rect(180, top, 180 + CODE_SIZE, top + CODE_SIZE), null)
    }

    private fun Stored.writeImage(name: String, messages: List<String>): ByteArray {
        val image = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        drawCodes(Canvas(image), messages)
        return DocumentImportProcessor.encodePng(image).also { File(directory, name).writeBytes(it) }
    }

    /** A document and the images that the import makes of its first page. */
    private fun Stored.writeDocument(pages: List<List<String>>) {
        val document = PdfDocument()
        pages.forEachIndexed { index, messages ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1).create())
            drawCodes(page.canvas, messages)
            document.finishPage(page)
        }
        val pdf = File(directory, "source.pdf")
        pdf.outputStream().use(document::writeTo)
        document.close()
        val pageZero = DocumentImportProcessor.renderPdfPage(pdf, 0, PAGE_WIDTH)!!
        File(directory, "strip.png").writeBytes(DocumentImportProcessor.encodePng(pageZero))
        File(directory, "thumbnail.png").writeBytes(DocumentImportProcessor.encodePng(pageZero))
        File(directory, "source.pkpass").writeText("every ticket")
        File(directory, "notes.txt").writeText("not a pass file")
    }

    /** Writes a part as a pass file and returns its unpacked directory. */
    private fun Stored.export(part: PassPart): File {
        val archive = File(context.cacheDir, "part.espass").apply { delete() }
        runBlocking { repository.export(pass.id, Uri.fromFile(archive), part).getOrThrow() }
        return File(context.cacheDir, "part-unpacked-${pass.id}").apply {
            deleteRecursively()
            ZipFile(archive).extractAll(path)
        }
    }

    private fun File.fileNames() = list().orEmpty().toList()

    private fun File.readPass() = moshi.adapter(PassImpl::class.java).fromJson(File(this, "main.json").readText())!!

    private fun PassImpl.messages() = (listOfNotNull(barCode) + barCodes).map { it.message }

    private fun File.images(): List<Bitmap> = listFiles().orEmpty()
        .filter { it.extension == "png" || it.extension == "jpg" }
        .map { BitmapFactory.decodeFile(it.path) }

    private fun File.documentPages(): List<Bitmap> {
        val pdf = File(this, "source.pdf")
        if (!pdf.isFile) return emptyList()
        return List(DocumentImportProcessor.pdfPageCount(pdf)) { DocumentImportProcessor.renderPdfPage(pdf, it, 1600)!! }
    }

    /** Every code in every image and document page of a part. */
    private fun File.visibleCodes(): Set<String> = (images() + documentPages())
        .flatMap { DocumentImportProcessor.locateCodes(it, 0) {} }
        .map { it.message }
        .toSet()

    @Test
    fun aCodePartHoldsOnlyThePageOfThatCode() {
        val stored = stored("part-code", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))

        val part = stored.export(stored.code(1))

        assertThat(part.fileNames()).containsExactlyInAnyOrder("main.json", "source.pdf", "strip.png", "thumbnail.png")
        assertThat(part.documentPages()).hasSize(1)
        assertThat(part.visibleCodes()).containsExactly("ticket-two")
        val pass = part.readPass()
        assertThat(pass.messages()).containsExactly("ticket-two")
        assertThat(pass.documentPageCount).isEqualTo(1)
        assertThat(pass.id).isNotEqualTo(stored.pass.id)
        assertThat(listOf(pass.serial, pass.passIdent, pass.authToken, pass.webServiceURL)).containsOnlyNulls()
        assertThat(File(part, "main.json").readText()).doesNotContain("ticket-one", "ticket-three", "of-the-original")
    }

    @Test
    fun theFileOfACodePartOpensAsAPassWithOneCodeAndOnePage() {
        val stored = stored("part-open", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))
        // The import reads content URIs only.
        val archive = runBlocking { stored.repository.prepareShare(stored.pass.id, stored.code(1)).getOrThrow() }
        val store = AndroidFileSystemPassStore(context, moshi)
        val repository = FilePassRepository(context, store, TestApp.tracker)

        val opened = runBlocking { repository.import(archive).getOrThrow() }
        try {
            assertThat(opened.barcodes.map { it.message }).containsExactly("ticket-two")
            assertThat(opened.documentPageCount).isEqualTo(1)
            assertThat(opened.hasDocument).isTrue()
            val page = runBlocking { repository.renderDocumentPage(opened.id, 0, 1600).getOrThrow() }
            val codes = DocumentImportProcessor.locateCodes(BitmapFactory.decodeByteArray(page, 0, page.size), 0) {}
            assertThat(codes.map { it.message }).containsExactly("ticket-two")
        } finally {
            runBlocking { repository.delete(opened.id) }
        }
    }

    @Test
    fun aPageWithTwoCodesStaysOutOfACodePart() {
        val stored = stored("part-shared-page", listOf("ticket-one", "ticket-two"))
        stored.writeDocument(listOf(listOf("ticket-one", "ticket-two")))

        val part = stored.export(stored.code(0))

        assertThat(part.fileNames()).containsExactly("main.json")
        assertThat(part.readPass().messages()).containsExactly("ticket-one")
        assertThat(part.readPass().importSource).isNull()
    }

    @Test
    fun theUserCanLeaveThePageOutOfACodePart() {
        val stored = stored("part-switch-off", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))

        val part = stored.export(stored.code(1, includePage = false))

        assertThat(part.fileNames()).containsExactly("main.json")
        assertThat(part.readPass().messages()).containsExactly("ticket-two")
    }

    @Test
    fun aCodeWithoutAPageExportsWithoutTheDocument() {
        val stored = stored("part-no-page", listOf("ticket-one", "typed-by-hand"))
        stored.writeDocument(listOf(listOf("ticket-one")))

        val part = stored.export(stored.code(1))

        assertThat(part.fileNames()).containsExactly("main.json")
        assertThat(part.readPass().messages()).containsExactly("typed-by-hand")
    }

    @Test
    fun aPagePartHoldsThePageAndItsCodes() {
        val stored = stored("part-page", TICKETS)
        stored.writeDocument(listOf(listOf("ticket-one", "ticket-two"), emptyList(), listOf("ticket-three")))

        val first = stored.export(PassPart.Page(0))
        assertThat(first.readPass().messages()).containsExactly("ticket-one", "ticket-two")
        assertThat(first.visibleCodes()).containsExactlyInAnyOrder("ticket-one", "ticket-two")
        val empty = stored.export(PassPart.Page(1))
        assertThat(empty.readPass().messages()).isEmpty()
        assertThat(empty.documentPages()).hasSize(1)
        assertThat(empty.visibleCodes()).isEmpty()
    }

    @Test
    fun aPhotoWithTwoCodesStaysOutAndAPhotoWithOneCodeStays() {
        listOf(listOf("ticket-one", "ticket-two"), listOf("ticket-one")).forEach { onPhoto ->
            val stored = stored("part-photo-${onPhoto.size}", listOf("ticket-one", "ticket-two"), ImportSource.IMAGE)
            val photo = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
            photo.eraseColor(Color.WHITE)
            drawCodes(Canvas(photo), onPhoto)
            File(stored.directory, "strip.jpg").writeBytes(DocumentImportProcessor.encodeJpeg(photo))

            val part = stored.export(stored.code(0))

            if (onPhoto.size > 1) {
                assertThat(part.fileNames()).containsExactly("main.json")
            } else {
                assertThat(part.fileNames()).containsExactlyInAnyOrder("main.json", "strip.jpg", "thumbnail.png")
                assertThat(part.visibleCodes()).containsExactly("ticket-one")
            }
        }
    }

    private fun png(color: Int): ByteArray {
        val image = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        image.eraseColor(color)
        return DocumentImportProcessor.encodePng(image)
    }

    private fun writeArchive(name: String, entries: Map<String, ByteArray>): File {
        val file = File(context.cacheDir, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (entry, bytes) ->
                zip.putNextEntry(ZipEntry(entry))
                zip.write(bytes)
            }
        }
        return file
    }

    @Test
    fun aPassMadeInTheAppKeepsNoStoredImage() {
        val stored = stored("part-app-images", listOf("ticket-one", "ticket-two"), source = null, app = APP)
        val images = listOf("icon.png", "logo.png", "footer.png").associateWith { png(Color.RED) }
        images.forEach { (name, bytes) -> File(stored.directory, name).writeBytes(bytes) }
        writeArchive("app.zip", images).copyTo(File(stored.directory, "source.pkpass"), overwrite = true)

        assertThat(stored.export(stored.code(0)).fileNames()).containsExactly("main.json")
    }

    /** Imports a .pkpass with one code, the way the user does. */
    private fun importPkpass(repository: FilePassRepository, images: Map<String, ByteArray>): PassSnapshot {
        val passJson = """{"description": "Concert", "eventTicket": {},
            "barcode": {"format": "PKBarcodeFormatQR", "message": "ticket-one"}}"""
        val entries = images + mapOf(
            "pass.json" to passJson.toByteArray(),
            "manifest.json" to """{"pass.json": "part-issuer-${System.nanoTime()}"}""".toByteArray(),
        )
        val archive = writeArchive("share/issuer.pkpass".also { File(context.cacheDir, "share").mkdirs() }, entries)
        val uri = FileProvider.getUriForFile(context, context.getString(R.string.authority_fileprovider), archive)
        return runBlocking { repository.import(uri).getOrThrow() }
    }

    @Test
    fun anIssuerPassKeepsOnlyTheImagesThatTheIssuerMade() {
        val store = AndroidFileSystemPassStore(context, moshi)
        val repository = FilePassRepository(context, store, TestApp.tracker)
        val images = mapOf("icon@2x.png" to png(Color.RED), "logo.png" to png(Color.GREEN), "strip.png" to png(Color.BLUE))
        val opened = importPkpass(repository, images)
        fun exported(): List<String> {
            val archive = File(context.cacheDir, "part.espass").apply { delete() }
            val part = PassPart.Code(0, PassBarCodeFormat.QR_CODE, "ticket-one")
            runBlocking { repository.export(opened.id, Uri.fromFile(archive), part).getOrThrow() }
            return ZipFile(archive).fileHeaders.map { it.fileName }
        }
        try {
            assertThat(exported()).containsExactlyInAnyOrder("main.json", "icon.png", "logo.png", "strip.png")

            val directory = store.getPathForID(opened.id)
            File(directory, "strip.png").writeBytes(png(Color.BLACK))
            (store.getPassbookForId(opened.id) as PassImpl).apply {
                barCodes = mutableListOf(BarCode(PassBarCodeFormat.QR_CODE, "ticket-two"))
                store.save(this)
            }

            assertThat(exported()).containsExactlyInAnyOrder("main.json", "icon.png", "logo.png")
        } finally {
            runBlocking { repository.delete(opened.id) }
        }
    }

    @Test
    fun theStripOfAPassMadeInTheAppStaysOnlyWhenItShowsOnlyThatCode() {
        listOf(listOf("ticket-one", "ticket-two"), listOf("ticket-one")).forEach { onImage ->
            val stored = stored("part-app-${onImage.size}", listOf("ticket-one", "ticket-two"), source = null, app = APP)
            val image = stored.writeImage("strip.png", onImage)
            File(stored.directory, "thumbnail.png").writeBytes(image)

            val part = stored.export(stored.code(0))

            if (onImage.size > 1) {
                assertThat(part.fileNames()).containsExactly("main.json")
            } else {
                assertThat(part.fileNames()).containsExactlyInAnyOrder("main.json", "strip.png", "thumbnail.png")
                assertThat(part.visibleCodes()).containsExactly("ticket-one")
                assertThat(stored.export(stored.code(0, includePage = false)).fileNames()).containsExactly("main.json")
            }
        }
    }

    @Test
    fun aThumbnailWithoutAStripStaysOutOfAPart() {
        val stored = stored("part-thumbnail", listOf("ticket-one", "ticket-two"), source = null, app = APP)
        stored.writeImage("thumbnail.png", listOf("ticket-one", "ticket-two"))

        assertThat(stored.export(stored.code(0)).fileNames()).containsExactly("main.json")
    }

    @Test
    fun aPartFileHasNoTextOfAnotherTicket() {
        val stored = stored("part-text", TICKETS, description = "Concert ticket-three") {
            fields = mutableListOf(PassField(null, "Seat", "12", false), PassField(null, "Friend", "ticket-two", true))
            creator = "Seller ticket-two"
            locations = listOf(PassLocation().apply { name = "Door ticket-three" })
        }

        val json = File(stored.export(stored.code(0)), "main.json").readText()

        assertThat(json).contains("Seat").doesNotContain("ticket-two", "ticket-three", "Friend")
    }

    @Test
    fun aPartOfABoardingPassHasNoDataOfAnotherPassenger() {
        val stored = stored("part-boarding", BOARDING_PASSES, description = "MAD → LHR · IB3166") {
            fields = mutableListOf(
                PassField(null, "Flight", "IB3166", false),
                PassField(null, "Seat", "12A", false),
                PassField(null, "Passenger", "GARCIA LOPEZ/ANA", false),
                PassField(null, "Booking reference", "K7PQ2M", false),
            )
        }

        fun values(index: Int) = stored.export(stored.code(index)).readPass().fields.map { it.value }

        assertThat(values(0)).containsExactly("IB3166", "12A", "GARCIA LOPEZ/ANA", "K7PQ2M")
        assertThat(values(1)).containsExactly("IB3166")
    }

    @Test
    fun aPartOfABoardingPassHasNoTitlePlaceOrDateOfAnotherFlight() {
        val start = ZonedDateTime.of(2027, 3, 14, 8, 10, 0, 0, ZoneId.of("Europe/Madrid"))
        val stored = stored("part-flight", listOf(BOARDING_PASSES[0], OTHER_FLIGHT), description = "MAD → LHR · IB3166") {
            calendarTimespan = PassImpl.TimeSpan(from = start)
            locations = listOf(PassLocation().apply { name = "MAD" })
        }

        val own = stored.export(stored.code(0)).readPass()
        val other = stored.export(stored.code(1)).readPass()

        assertThat(own.description).isEqualTo("MAD → LHR · IB3166")
        assertThat(own.calendarTimespan?.from?.toInstant()).isEqualTo(start.toInstant())
        assertThat(other.description).isNullOrEmpty()
        assertThat(other.calendarTimespan).isNull()
        assertThat(other.locations.mapNotNull { it.name }).isEmpty()
    }

    @Test
    fun anImportStoresOnlyTheDataOfTheSelectedBoardingPass() {
        val source = stored("import-selected", BOARDING_PASSES).apply { writeDocument(BOARDING_PASSES.map(::listOf)) }

        val pass = runBlocking {
            val uri = Uri.fromFile(File(source.directory, "source.pdf"))
            val draft = source.repository.prepareDocumentImport(uri, ImportSource.PDF).getOrThrow()
            assertThat(draft.detectedCodes.map { it.message }).containsExactlyElementsOf(BOARDING_PASSES)
            val edits = ImportEdits(title = "Flight", accentColor = Color.BLUE, selectedCodeIndices = setOf(1))
            source.repository.commitDocumentImport(draft, edits).getOrThrow()
        }

        assertThat(pass.fields.map { it.value }).containsExactly("IB3166", "14C", "PEREZ RUIZ/LUIS", "X4TR9Z")
    }

    @Test
    fun theWholePassExportIsThePassDirectory() {
        val stored = stored("part-whole", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))

        val whole = stored.export(PassPart.Whole)

        assertThat(whole.fileNames()).containsExactlyInAnyOrderElementsOf(stored.directory.fileNames())
        stored.directory.fileNames().forEach {
            assertThat(File(whole, it).readBytes()).`as`(it).isEqualTo(File(stored.directory, it).readBytes())
        }
    }

    @Test
    fun separateFilesHaveDifferentNamesAndCodes() {
        val stored = stored("part-separate", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))

        val files = TICKETS.indices.map {
            val uri = runBlocking { stored.repository.prepareShare(stored.pass.id, stored.code(it)).getOrThrow() }
            val archive = File(context.cacheDir, uri.path!!.substringAfter("/"))
            val unpacked = File(context.cacheDir, "part-separate-$it").apply { deleteRecursively() }
            ZipFile(archive).extractAll(unpacked.path)
            uri.lastPathSegment to unpacked.readPass().messages()
        }

        assertThat(files.map { it.first }).containsExactly("Concert Code 1.espass", "Concert Code 2.espass", "Concert Code 3.espass")
        assertThat(files.map { it.second }).containsExactly(listOf("ticket-one"), listOf("ticket-two"), listOf("ticket-three"))
    }

    @Test
    fun aSecondShareDoesNotRewriteTheFirstFile() {
        val stored = stored("part-twice", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))
        fun share() = runBlocking { stored.repository.prepareShare(stored.pass.id, stored.code(0)).getOrThrow() }

        val first = share()
        val bytes = context.contentResolver.openInputStream(first)!!.use { it.readBytes() }
        val second = share()

        assertThat(second).isNotEqualTo(first)
        assertThat(context.contentResolver.openInputStream(first)!!.use { it.readBytes() }).isEqualTo(bytes)
    }

    @Test
    fun separateImagesAndPdfFilesHaveDifferentCodes() {
        val stored = stored("part-images", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))
        val passes = TICKETS.indices.map {
            PassUiModel.from(runBlocking { stored.repository.passPart(stored.pass.id, stored.code(it)).getOrThrow() })
        }
        val labels = exportLabels(context, passes.first())
        val request = PassExportRequest(PassExportTemplate.TICKET, PassExportTemplate.TICKET.defaultOptions.copy(opaqueBackground = true))

        passes.zip(TICKETS) { pass, ticket ->
            val png = PassImageExporter.renderBitmap(pass, request, labels)
            assertThat(DocumentImportProcessor.locateCodes(png, 0) {}.map { it.message }.distinct()).containsExactly(ticket)
        }
        val pdf = File(context.cacheDir, "parts.pdf")
        pdf.outputStream().use { PassImageExporter.writePdf(it, passes, request, labels) }
        val pages = List(DocumentImportProcessor.pdfPageCount(pdf)) { DocumentImportProcessor.renderPdfPage(pdf, it, 1600)!! }
        assertThat(pages.map { page -> DocumentImportProcessor.locateCodes(page, 0) {}.map { it.message }.distinct() })
            .containsExactlyElementsOf(TICKETS.map(::listOf))
    }

    @Test
    fun sharingSeparatePartsGivesOneFileForEachCode() {
        val stored = stored("part-shared-images", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))
        val parts: Map<PassPart, PassUiModel> = TICKETS.indices.associate {
            val part = stored.code(it)
            part to PassUiModel.from(runBlocking { stored.repository.passPart(stored.pass.id, part).getOrThrow() })
        }
        var chooser: Intent? = null
        val actions = AndroidPlatformActions(object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                chooser = intent
            }
        })

        listOf(PassExportFormat.PNG, PassExportFormat.PDF).forEach { format ->
            val options = PassExportTemplate.TICKET.defaultOptions.copy(opaqueBackground = true, format = format)
            actions.shareExport(parts, PassExportRequest(PassExportTemplate.TICKET, options))

            val send = chooser!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            val uris = send.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)!!
            assertThat(uris.map { it.lastPathSegment }.toSet()).hasSize(TICKETS.size)
            val codes = uris.map { uri ->
                val image = if (format == PassExportFormat.PNG) {
                    context.contentResolver.openInputStream(uri)!!.use(BitmapFactory::decodeStream)
                } else {
                    val pdf = File(context.cacheDir, "shared-part.pdf")
                    context.contentResolver.openInputStream(uri)!!.use { input -> pdf.outputStream().use(input::copyTo) }
                    DocumentImportProcessor.renderPdfPage(pdf, 0, 1600)!!
                }
                DocumentImportProcessor.locateCodes(image, 0) {}.map { it.message }.distinct()
            }
            assertThat(codes).containsExactlyElementsOf(TICKETS.map(::listOf))
        }
    }

    @Test
    fun aDownloadKeepsItsNameAndAFailureLeavesNoEntry() {
        val stored = stored("part-download", TICKETS)
        stored.writeDocument(TICKETS.map(::listOf))
        val resolver = context.contentResolver
        val name = "PassTick part test ${System.nanoTime()}.espass"
        fun names() = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)!!
            .use { cursor -> generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toList() }

        val uri = resolver.createDownload(name, "application/vnd.espass-espass+zip") {
            runBlocking { stored.repository.export(stored.pass.id, it, stored.code(0)).getOrThrow() }
        }
        try {
            assertThat(names()).contains(name)
            val failed = "PassTick failed test ${System.nanoTime()}.espass"
            assertThatThrownBy { resolver.createDownload(failed, "application/vnd.espass-espass+zip") { error("no space") } }
                .hasMessage("no space")
            assertThat(names()).doesNotContain(failed)
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private companion object {
        const val PAGE_WIDTH = 600
        const val PAGE_HEIGHT = 850
        const val CODE_SIZE = 240
        val TICKETS = listOf("ticket-one", "ticket-two", "ticket-three")
        const val OTHER_FLIGHT = "M1PEREZ RUIZ/LUIS     EX4TR9Z BCNCDGVY 8020 075Y014C0046 100"
        val BOARDING_PASSES = listOf(
            "M1GARCIA LOPEZ/ANA    EK7PQ2M MADLHRIB 3166 073Y012A0045 100",
            "M1PEREZ RUIZ/LUIS     EX4TR9Z MADLHRIB 3166 073Y014C0046 100",
        )
    }
}
