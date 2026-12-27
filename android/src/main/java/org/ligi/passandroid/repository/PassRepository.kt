package org.ligi.passandroid.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.ligi.passandroid.R
import org.ligi.passandroid.Tracker
import org.ligi.passandroid.export.PassPart
import org.ligi.passandroid.export.planPart
import org.ligi.passandroid.imports.CodeLocationCache
import org.ligi.passandroid.functions.fromURI
import org.ligi.passandroid.functions.resultOf
import org.ligi.passandroid.functions.APP
import org.ligi.passandroid.imports.BoardingPassCode
import org.ligi.passandroid.imports.DocumentImportProcessor
import org.ligi.passandroid.imports.ImportDraft
import org.ligi.passandroid.imports.ImportEdits
import org.ligi.passandroid.imports.ImportSource
import org.ligi.passandroid.imports.CodeScan
import org.ligi.passandroid.imports.LocatedCode
import org.ligi.passandroid.imports.NormalizedRect
import org.ligi.passandroid.imports.expires
import org.ligi.passandroid.imports.firstBoardingPass
import org.ligi.passandroid.imports.ocr.DocumentOcr
import org.ligi.passandroid.imports.readDocumentDetails
import org.ligi.passandroid.model.PassStore
import org.ligi.passandroid.model.PassBitmapDefinitions
import org.ligi.passandroid.model.pass.BarCode
import org.ligi.passandroid.model.pass.Pass
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import org.ligi.passandroid.model.pass.PassField
import org.ligi.passandroid.model.pass.PassImpl
import org.ligi.passandroid.model.pass.PassLocation
import org.ligi.passandroid.model.pass.PassType
import org.ligi.passandroid.repository.io.PassExporter
import org.ligi.passandroid.repository.io.UnzipPassController
import java.io.File
import java.util.UUID
import org.json.JSONObject
import org.threeten.bp.Duration
import org.threeten.bp.Instant
import org.threeten.bp.LocalDate
import org.threeten.bp.ZonedDateTime

const val DEFAULT_PASS_CATEGORY_ID = "new"

/** Trash expiry is enforced lazily at the next app open, which fits the offline-first app. */
val TRASH_RETENTION: Duration = Duration.ofDays(7)

internal const val DOCUMENT_FILE_NAME = "source.pdf"

/** The retained original import; prepareShare returns it when the import task wrote it. */
internal const val ORIGINAL_SOURCE_FILE_NAME = "source.pkpass"
private const val MAIN_JSON_FILE_NAME = "main.json"
private const val METADATA_FILE_NAME = "pass-metadata.json"
private const val PINNED_FILE_NAME = "pass-pinned.json"
private const val PROTECTION_FILE_NAME = "pass-protection.json"
private const val CLASSIFIER_STATE_FILE_NAME = "state/classifier_state.json"
private const val CLASSIFIER_STATE_ARCHIVE_NAME = "classifier_state.json"
private const val IMPORT_CACHE_DIR = "import"
private const val ARCHIVE_RESTORE_CACHE_DIR = "restore"
private const val PAGE_ZERO_FILE_NAME = "page0.png"
private const val CODE_LOCATION_CACHE_DIR = "code-locations"
private const val PART_CACHE_DIR = "parts"
private const val SECONDARY_FIELDS_HINT = "secondaryFields"
internal const val THUMBNAIL_MAX_DIMENSION = 384
private val STRIP_ARTWORK_FILE_NAMES = listOf(
    PassBitmapDefinitions.BITMAP_STRIP + org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES,
    PassBitmapDefinitions.BITMAP_STRIP + org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES_JPEG,
)
private val ARTWORK_EXTENSIONS = listOf(
    org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES,
    org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES_JPEG,
)

data class PassFieldSnapshot(
    val key: String?,
    val label: String,
    val value: String,
    val hidden: Boolean,
    val hint: String?,
)
data class PassLocationSnapshot(val name: String?, val latitude: Double, val longitude: Double)
data class PassTimeSpanSnapshot(val from: ZonedDateTime?, val to: ZonedDateTime?)
enum class PassArtworkKind(val fileName: String) {
    ICON(PassBitmapDefinitions.BITMAP_ICON),
    LOGO(PassBitmapDefinitions.BITMAP_LOGO),
    STRIP(PassBitmapDefinitions.BITMAP_STRIP),
    THUMBNAIL(PassBitmapDefinitions.BITMAP_THUMBNAIL),
    FOOTER(PassBitmapDefinitions.BITMAP_FOOTER),
}
data class PassArtworkSnapshot(val kind: PassArtworkKind, val bytes: ByteArray)
data class PassArtworkUpdate(val kind: PassArtworkKind, val uri: Uri)
data class PassBarcodeSnapshot(
    val format: PassBarCodeFormat?,
    val message: String?,
    val alternativeText: String?,
)

data class PassSnapshot(
    val id: String,
    val description: String,
    val creator: String?,
    val type: PassType,
    val accentColor: Int,
    val barcodeFormat: PassBarCodeFormat?,
    val barcodeMessage: String?,
    val barcodeAlternativeText: String?,
    val fields: List<PassFieldSnapshot>,
    val locations: List<PassLocationSnapshot>,
    val calendarTimeSpan: PassTimeSpanSnapshot?,
    /** Validity end of the pass itself. The calendar span keeps its own fallback behaviour. */
    val expiresAt: ZonedDateTime? = null,
    val categoryId: String = DEFAULT_PASS_CATEGORY_ID,
    val artwork: List<PassArtworkSnapshot> = emptyList(),
    val isProtected: Boolean = false,
    val isFavorite: Boolean = false,
    /** User labels. categoryId remains for compatibility with old classifier data. */
    val tagIds: Set<String> = emptySet(),
    val isArchived: Boolean = false,
    val preferredArtworkKind: PassArtworkKind? = null,
    val trashedAtEpochMillis: Long? = null,
    val notes: String = "",
    val useCount: Int = 0,
    val importSource: ImportSource? = null,
    val hasDocument: Boolean = false,
    val documentPageCount: Int = 0,
    val barcodes: List<PassBarcodeSnapshot> = emptyList(),
    /** False for a pass of an issuer. */
    val isAppMade: Boolean = false,
) {
    val isPinned: Boolean get() = isFavorite
    val isTrashed: Boolean get() = trashedAtEpochMillis != null
}

data class PassUpdate(
    val description: String,
    val creator: String,
    val type: PassType,
    val accentColor: Int,
    val fields: List<PassFieldSnapshot>,
    /** Every code of the pass, in display order. */
    val codes: List<PassBarcodeSnapshot> = emptyList(),
    val artworkUpdates: List<PassArtworkUpdate> = emptyList(),
    /** Image kinds to delete. A replacement of the same kind wins over its removal. */
    val artworkRemovals: Set<PassArtworkKind> = emptySet(),
    /** Crop per image. It applies to the replacement of that kind, or else to the stored image. */
    val artworkCrops: Map<PassArtworkKind, NormalizedRect> = emptyMap(),
    val calendarTimeSpan: PassTimeSpanSnapshot? = null,
    val locations: List<PassLocationSnapshot> = emptyList(),
)

data class ArchiveRestoreSummary(val restored: Int, val skipped: Int, val failed: Int)

interface PassRepository {
    fun observePasses(): Flow<List<PassSnapshot>>

    suspend fun import(uri: Uri): Result<PassSnapshot>

    suspend fun prepareDocumentImport(uri: Uri, source: ImportSource): Result<ImportDraft>

    suspend fun commitDocumentImport(draft: ImportDraft, edits: ImportEdits): Result<PassSnapshot>

    suspend fun discardDocumentImport(draftId: String)

    suspend fun renderDocumentPage(id: String, pageIndex: Int, targetWidthPx: Int): Result<ByteArray>

    /**
     * Every code in the document of the pass, also codes that the pass does not hold, once for each place that
     * shows it. A pass without a document gives the codes of its strip image, as page 0. A scan cannot prove
     * that a page has no other code, see [CodeScan].
     */
    suspend fun locateCodes(id: String): Result<CodeScan>

    /**
     * The scan of [locateCodes] while it grows: first the stored pages, then once after each new page. The scan
     * stops with its collector, and the next one continues with the pages that are left. The flow fails if the
     * source of the pass changes during the scan.
     */
    fun codeScans(id: String): Flow<CodeScan>

    /**
     * The content of [part] of the pass. A part other than the whole pass has a new id and holds no other ticket.
     */
    suspend fun passPart(id: String, part: PassPart): Result<PassSnapshot>

    suspend fun create(update: PassUpdate): PassSnapshot

    suspend fun update(id: String, update: PassUpdate)

    suspend fun duplicate(id: String): PassSnapshot

    suspend fun moveToCategory(id: String, categoryId: String)

    suspend fun setProtected(id: String, isProtected: Boolean)

    suspend fun setFavorite(id: String, isFavorite: Boolean)

    suspend fun setPinned(id: String, isPinned: Boolean) = setFavorite(id, isPinned)

    suspend fun setTags(id: String, tagIds: Set<String>)

    suspend fun setNotes(id: String, notes: String)

    suspend fun recordUse(id: String)

    suspend fun setArchived(id: String, isArchived: Boolean)

    suspend fun setPreferredArtwork(id: String, kind: PassArtworkKind?)

    suspend fun delete(id: String): Boolean

    suspend fun trashPass(id: String)

    suspend fun restoreFromTrash(id: String)

    fun observeTrashedPasses(): Flow<List<PassSnapshot>>

    suspend fun purgeExpiredTrash(retention: Duration)

    suspend fun emptyTrash()

    /** Writes [part] of the pass as a pass file to [destination]. */
    suspend fun export(id: String, destination: Uri, part: PassPart = PassPart.Whole): Result<Unit>

    /** Writes every pass and the metadata files to [destination] and returns the pass count. */
    suspend fun exportArchive(destination: Uri): Result<Int>

    /** Merges the archive into the store. An existing pass id is skipped and counted. */
    suspend fun importArchive(source: Uri): Result<ArchiveRestoreSummary>

    suspend fun prepareShare(id: String, part: PassPart = PassPart.Whole): Result<Uri>
}

class FilePassRepository(
    private val context: Context,
    private val passStore: PassStore,
    private val tracker: Tracker,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val protectionStore: FilePassProtectionStore = FilePassProtectionStore(
        File(context.filesDir, PROTECTION_FILE_NAME),
    ),
    private val favoriteStore: FileFavoriteStore = FilePinnedStore(
        File(context.filesDir, PINNED_FILE_NAME),
        File(context.filesDir, "pass-favorites.json"),
    ),
    private val metadataStore: FilePassMetadataStore = FilePassMetadataStore(
        File(context.filesDir, METADATA_FILE_NAME),
    ),
) : PassRepository {
    private val migratedLegacyPassIds = mutableSetOf<String>()
    override fun observePasses(): Flow<List<PassSnapshot>> = flow {
        passStore.syncPassStoreWithClassifier(context.getString(R.string.topic_new))
        emit(visibleSnapshots())
        emitAll(passStore.updates.map { visibleSnapshots() })
    }

    override suspend fun import(uri: Uri): Result<PassSnapshot> = withContext(ioDispatcher) {
        runCatching {
            val source = requireNotNull(fromURI(context, uri, tracker)) { "Cannot open the selected file" }
            var importedId: String? = null
            var failure: String? = null
            val spec = UnzipPassController.InputStreamUnzipControllerSpec(
                source,
                context,
                passStore,
                object : UnzipPassController.SuccessCallback {
                    override fun call(uuid: String) {
                        importedId = uuid
                    }
                },
                object : UnzipPassController.FailCallback {
                    override fun fail(reason: String) {
                        failure = reason
                    }
                },
            )
            UnzipPassController.processInputStream(spec)
            failure?.let { error(it) }
            val pass = requireNotNull(importedId?.let(passStore::getPassbookForId)) { "Imported pass is unreadable" }
            passStore.classifier.moveToTopic(pass, context.getString(R.string.topic_new))
            pass.toSnapshot(passStore.getPathForID(pass.id), context.getString(R.string.topic_new))
        }
    }

    override suspend fun prepareDocumentImport(uri: Uri, source: ImportSource): Result<ImportDraft> =
        withContext(ioDispatcher) {
            runCatching {
                val id = UUID.randomUUID().toString()
                val staging = stagingDirectory(id).apply { mkdirs() }
                try {
                    when (source) {
                        ImportSource.IMAGE, ImportSource.CAMERA ->
                            prepareImageDraft(id, staging, uri, source)
                        ImportSource.PDF -> preparePdfDraft(id, staging, uri)
                    }
                } catch (error: Throwable) {
                    staging.deleteRecursively()
                    throw error
                }
            }
        }

    private fun prepareImageDraft(id: String, staging: File, uri: Uri, source: ImportSource): ImportDraft {
        val bitmap = DocumentImportProcessor.decodeNormalizedBitmap(context, uri)
            ?: error(context.getString(R.string.import_review_unreadable))
        val previewPng = DocumentImportProcessor.encodePng(bitmap)
        File(staging, PAGE_ZERO_FILE_NAME).writeBytes(previewPng)
        val detectedCodes = DocumentImportProcessor.detectCodes(bitmap)
        val details = readDocumentDetails(
            codes = detectedCodes,
            text = "",
            today = LocalDate.now(),
            page = DocumentOcr.read(context, bitmap),
        )
        val displayName = DocumentImportProcessor.displayName(context, uri)
            .takeUnless { source == ImportSource.CAMERA }
        return ImportDraft(
            id = id,
            source = source,
            suggestedTitle = details.title ?: DocumentImportProcessor.suggestTitle(
                displayName = displayName,
                fallbackLabel = context.getString(R.string.import_title_photo),
                now = ZonedDateTime.now(),
            ),
            suggestedAccentColor = DocumentImportProcessor.suggestAccentColor(bitmap),
            pageCount = 1,
            previewPng = previewPng,
            detectedCodes = detectedCodes,
            details = details,
        )
    }

    private fun preparePdfDraft(id: String, staging: File, uri: Uri): ImportDraft {
        val pdf = File(staging, DOCUMENT_FILE_NAME)
        DocumentImportProcessor.copyToFile(context, uri, pdf)
        val pageCount = DocumentImportProcessor.pdfPageCount(pdf)
        require(pageCount > 0) { context.getString(R.string.import_review_unreadable) }
        val pageZero = DocumentImportProcessor.renderPdfPage(pdf, 0, DocumentImportProcessor.MAX_DIMENSION)
            ?: error(context.getString(R.string.import_review_unreadable))
        val previewPng = DocumentImportProcessor.encodePng(pageZero)
        File(staging, PAGE_ZERO_FILE_NAME).writeBytes(previewPng)
        val detectedCodes = LinkedHashMap<Pair<PassBarCodeFormat, String>, org.ligi.passandroid.imports.DetectedCode>()
        DocumentImportProcessor.detectCodes(pageZero).forEach { code ->
            detectedCodes.putIfAbsent(code.format to code.message, code)
        }
        for (index in 1 until minOf(pageCount, DocumentImportProcessor.MAX_DETECTION_PAGES)) {
            val page = DocumentImportProcessor.renderPdfPage(
                pdf,
                index,
                DocumentImportProcessor.DETECTION_WIDTH_PX,
            ) ?: continue
            DocumentImportProcessor.detectCodes(page).forEach { code ->
                detectedCodes.putIfAbsent(code.format to code.message, code)
            }
        }
        val details = readDocumentDetails(
            codes = detectedCodes.values.toList(),
            text = DocumentImportProcessor.readPdfText(pdf),
            today = LocalDate.now(),
            page = DocumentOcr.read(context, pageZero),
        )
        return ImportDraft(
            id = id,
            source = ImportSource.PDF,
            suggestedTitle = details.title ?: DocumentImportProcessor.suggestTitle(
                displayName = DocumentImportProcessor.displayName(context, uri),
                fallbackLabel = context.getString(R.string.import_title_pdf),
                now = ZonedDateTime.now(),
            ),
            suggestedAccentColor = DocumentImportProcessor.suggestAccentColor(pageZero),
            pageCount = pageCount,
            previewPng = previewPng,
            detectedCodes = detectedCodes.values.toList(),
            details = details,
        )
    }

    override suspend fun commitDocumentImport(draft: ImportDraft, edits: ImportEdits): Result<PassSnapshot> =
        withContext(ioDispatcher) {
            runCatching {
                val staging = stagingDirectory(draft.id)
                val pageZero = File(staging, PAGE_ZERO_FILE_NAME)
                    .takeIf(File::isFile)
                    ?.readBytes()
                    ?.let(DocumentImportProcessor::decodePng)
                    ?: error(context.getString(R.string.import_review_unreadable))
                val rotation = ((edits.rotationDegrees % 360) + 360) % 360
                val artwork = DocumentImportProcessor.crop(
                    DocumentImportProcessor.rotate(pageZero, rotation),
                    edits.crop,
                )
                val pass = org.ligi.passandroid.model.pass.PassImpl(UUID.randomUUID().toString()).apply {
                    description = edits.title.trim().ifBlank { draft.suggestedTitle }
                    accentColor = edits.accentColor
                    app = APP
                    importSource = draft.source
                    documentPageCount = draft.pageCount
                    val selectedCodes = edits.selectedCodeIndices.sorted()
                        .mapNotNull(draft.detectedCodes::getOrNull)
                    applyDetails(selectedCodes.firstBoardingPass(), edits)
                    barCode = selectedCodes.firstOrNull()
                        ?.let { org.ligi.passandroid.model.pass.BarCode(it.format, it.message) }
                    barCodes = selectedCodes.drop(1).mapTo(mutableListOf()) {
                        org.ligi.passandroid.model.pass.BarCode(it.format, it.message)
                    }
                }
                val path = passStore.getPathForID(pass.id).apply { mkdirs() }
                val artworkExtension = if (draft.source == ImportSource.PDF) {
                    org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES
                } else {
                    org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES_JPEG
                }
                val artworkBytes = if (draft.source == ImportSource.PDF) {
                    DocumentImportProcessor.encodePng(artwork)
                } else {
                    DocumentImportProcessor.encodeJpeg(artwork)
                }
                File(path, PassBitmapDefinitions.BITMAP_STRIP + artworkExtension).writeBytes(artworkBytes)
                val thumbnail = DocumentImportProcessor.scaleToMaxDimension(artwork, THUMBNAIL_MAX_DIMENSION)
                File(
                    path,
                    PassBitmapDefinitions.BITMAP_THUMBNAIL + org.ligi.passandroid.model.pass.PassImpl.FILETYPE_IMAGES,
                ).writeBytes(DocumentImportProcessor.encodePng(thumbnail))
                if (draft.source == ImportSource.PDF) {
                    File(staging, DOCUMENT_FILE_NAME).copyTo(File(path, DOCUMENT_FILE_NAME), overwrite = true)
                }
                passStore.save(pass)
                passStore.classifier.moveToTopic(pass, context.getString(R.string.topic_new))
                staging.deleteRecursively()
                pass.toSnapshot(path, context.getString(R.string.topic_new))
            }
        }

    private fun PassImpl.applyDetails(boardingPass: BoardingPassCode?, edits: ImportEdits) {
        type = edits.type
        if (edits.type.expires) {
            validTimespans = listOfNotNull(edits.date?.let { PassImpl.TimeSpan(to = it) })
        } else {
            calendarTimespan = edits.date?.let { PassImpl.TimeSpan(from = it) }
        }
        locations = listOfNotNull(edits.place.trim().ifBlank { null }?.let { place -> PassLocation().apply { name = place } })
        fields = boardingPass?.let(::boardingPassFields).orEmpty().toMutableList()
    }

    private fun boardingPassFields(boardingPass: BoardingPassCode): List<PassField> = listOfNotNull(
        R.string.import_field_flight to boardingPass.flight,
        boardingPass.seat?.let { R.string.import_field_seat to it },
        R.string.import_field_passenger to boardingPass.passenger,
        R.string.import_field_booking to boardingPass.bookingReference,
    ).filter { (_, value) -> value.isNotBlank() }
        .map { (label, value) -> PassField(null, context.getString(label), value, false, SECONDARY_FIELDS_HINT) }

    override suspend fun discardDocumentImport(draftId: String) = withContext(ioDispatcher) {
        stagingDirectory(draftId).deleteRecursively()
        Unit
    }

    override suspend fun renderDocumentPage(id: String, pageIndex: Int, targetWidthPx: Int): Result<ByteArray> =
        withContext(ioDispatcher) {
            runCatching {
                val file = File(passStore.getPathForID(id), DOCUMENT_FILE_NAME)
                require(file.isFile) { "Pass has no document" }
                val bitmap = DocumentImportProcessor.renderPdfPage(file, pageIndex, targetWidthPx)
                    ?: error("Cannot render the document page")
                DocumentImportProcessor.encodePng(bitmap)
            }
        }

    override suspend fun locateCodes(id: String): Result<CodeScan> =
        try {
            Result.success(codeScans(id).last())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }

    override fun codeScans(id: String): Flow<CodeScan> = flow { scanCodes(id) { emit(it) } }.flowOn(ioDispatcher)

    // The page sizes and the page limit match the import, so the scan finds the codes of the pass again.
    private suspend fun scanCodes(id: String, onPage: suspend (CodeScan) -> Unit) {
        val directory = passStore.getPathForID(id)
        val pdf = File(directory, DOCUMENT_FILE_NAME).takeIf(File::isFile)
        val source = pdf ?: bestArtworkFile(directory, PassArtworkKind.STRIP) ?: return onPage(CodeScan(emptyList(), emptySet()))
        val pageCount = if (pdf != null) DocumentImportProcessor.pdfPageCount(pdf) else 1
        require(pageCount > 0) { "Cannot read the pass document" }
        fun key() = "${source.name}:${source.length()}:${source.lastModified()}"
        val sourceKey = key()
        val isCurrent = { directory.isDirectory && key() == sourceKey }
        CodeLocationCache.load(codeLocationCacheFile(id), sourceKey, pageCount, isCurrent, onPage) { index ->
            scanPage(index) {
                if (pdf == null) return@scanPage DocumentImportProcessor.decodeNormalizedBitmap(source)
                val width = if (index == 0) DocumentImportProcessor.MAX_DIMENSION else DocumentImportProcessor.DETECTION_WIDTH_PX
                DocumentImportProcessor.renderPdfPage(pdf, index, width)
            }
        }
    }

    /** The codes of the page that [open] gives, or null if the page does not open. */
    private suspend fun scanPage(index: Int, open: () -> Bitmap?): List<LocatedCode>? {
        val job = currentCoroutineContext()
        job.ensureActive()
        val page = open() ?: return null
        return try {
            DocumentImportProcessor.locateCodes(page, index) { job.ensureActive() }
        } finally {
            page.recycle()
        }
    }

    private fun codeLocationCacheFile(id: String) = File(File(context.cacheDir, CODE_LOCATION_CACHE_DIR), "$id.json")

    private fun stagingDirectory(draftId: String) = File(File(context.cacheDir, IMPORT_CACHE_DIR), draftId)

    override suspend fun passPart(id: String, part: PassPart): Result<PassSnapshot> = withContext(ioDispatcher) {
        resultOf { if (part == PassPart.Whole) storedSnapshot(id) else buildPart(id, part).pass }
    }

    private fun storedSnapshot(id: String): PassSnapshot {
        val pass = checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        return pass.toSnapshot(
            passStore.getPathForID(id),
            DEFAULT_PASS_CATEGORY_ID,
            preferredArtworkKind = metadataStore.preferredArtwork(id),
            notes = metadataStore.notes(id),
        )
    }

    private suspend fun buildPart(id: String, part: PassPart): PartContent {
        val source = storedSnapshot(id)
        // A failed scan leaves the document out of a code part.
        val scan = if (source.followsPhotoRule) locateCodes(id).getOrNull() else null
        val codes = source.barcodes.filter { it.format != null && !it.message.isNullOrBlank() }
        val plan = planPart(part, codes, source.followsPhotoRule, scan)
        val page = plan.page?.let { loadPartPage(passStore.getPathForID(id), it) }
        return partContent(source, plan, page, issuerImages(passStore.getPathForID(id)))
    }

    /** Zips [part] of the pass into [target]. The whole pass is the pass directory; a part is built from new files. */
    private suspend fun writePassFile(id: String, part: PassPart, target: File) {
        if (part == PassPart.Whole) zip(passStore.getPathForID(id), target) else writePartFile(id, buildPart(id, part), target)
    }

    private fun writePartFile(id: String, content: PartContent, target: File) {
        val source = passStore.getPassbookForId(id) as? PassImpl ?: error("Pass not found")
        val staging = File(context.cacheDir, "$PART_CACHE_DIR/${content.pass.id}").apply { mkdirs() }
        try {
            writePartDirectory(staging, copyOf(source, content.pass.id), content)
            zip(staging, target)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun zip(directory: File, target: File) {
        val exporter = PassExporter(directory, target)
        exporter.export()
        exporter.exception?.let { throw it }
    }

    override suspend fun create(update: PassUpdate): PassSnapshot = withContext(ioDispatcher) {
        val pass = org.ligi.passandroid.model.pass.PassImpl(UUID.randomUUID().toString()).apply { app = APP }
        applyUpdate(pass, update)
        passStore.save(pass)
        writeArtwork(pass.id, update.artworkUpdates, update.artworkCrops)
        passStore.classifier.moveToTopic(pass, context.getString(R.string.topic_new))
        pass.toSnapshot(passStore.getPathForID(pass.id), context.getString(R.string.topic_new))
    }

    override suspend fun update(id: String, update: PassUpdate) = withContext(ioDispatcher) {
        val pass = passStore.getPassbookForId(id) as? org.ligi.passandroid.model.pass.PassImpl
            ?: error("Pass not found")
        applyUpdate(pass, update)
        passStore.save(pass)
        val replaced = update.artworkUpdates.map(PassArtworkUpdate::kind).toSet()
        val crops = update.artworkCrops.filterValues { !it.isFullFrame() }
        removeArtwork(id, update.artworkRemovals - replaced)
        writeArtwork(id, update.artworkUpdates, crops)
        cropStoredArtwork(id, crops - replaced - update.artworkRemovals)
        if (isStaleThumbnail(pass.importSource, update, crops.keys)) renewThumbnail(id)
        passStore.notifyChange()
    }

    override suspend fun duplicate(id: String): PassSnapshot = withContext(ioDispatcher) {
        val source = passStore.getPassbookForId(id) as? PassImpl ?: error("Pass not found")
        val copy = copyOf(source, UUID.randomUUID().toString())
        val sourceDirectory = passStore.getPathForID(source.id)
        val targetDirectory = passStore.getPathForID(copy.id).apply { mkdirs() }
        sourceDirectory.listFiles().orEmpty()
            .filter { it.isFile && it.name != MAIN_JSON_FILE_NAME }
            .forEach { it.copyTo(File(targetDirectory, it.name), overwrite = true) }
        passStore.save(copy)
        favoriteStore.setFavorite(copy.id, favoriteStore.isFavorite(source.id))
        protectionStore.setProtected(copy.id, protectionStore.isProtected(source.id))
        metadataStore.setTags(copy.id, metadataStore.tags(source.id))
        metadataStore.setNotes(copy.id, metadataStore.notes(source.id))
        metadataStore.setArchived(copy.id, metadataStore.isArchived(source.id))
        metadataStore.setPreferredArtwork(copy.id, metadataStore.preferredArtwork(source.id))
        metadataStore.setUseCount(copy.id, metadataStore.useCount(source.id))
        // moveToTopic notifies observers, so the copy appears without an extra notifyChange.
        passStore.classifier.moveToTopic(copy, context.getString(R.string.topic_new))
        copy.toSnapshot(
            passStore.getPathForID(copy.id),
            context.getString(R.string.topic_new),
            protectionStore.isProtected(copy.id),
            favoriteStore.isFavorite(copy.id),
            metadataStore.tags(copy.id),
            metadataStore.isArchived(copy.id),
            metadataStore.preferredArtwork(copy.id),
            null,
            metadataStore.notes(copy.id),
            metadataStore.useCount(copy.id),
        )
    }

    private fun copyOf(source: PassImpl, newId: String): PassImpl = PassImpl(newId).apply {
        accentColor = source.accentColor
        creator = source.creator
        type = source.type
        description = source.description
        app = source.app
        importSource = source.importSource
        documentPageCount = source.documentPageCount
        serial = source.serial
        passIdent = source.passIdent
        authToken = source.authToken
        webServiceURL = source.webServiceURL
        barCode = source.barCode?.let { code ->
            BarCode(code.format, code.message).apply { alternativeText = code.alternativeText }
        }
        barCodes = source.barCodes.mapTo(mutableListOf()) { code ->
            BarCode(code.format, code.message).apply { alternativeText = code.alternativeText }
        }
        fields = source.fields.mapTo(mutableListOf()) { field ->
            PassField(field.key, field.label, field.value, field.hide, field.hint)
        }
        locations = source.locations.map { location ->
            PassLocation().apply {
                name = location.name
                lat = location.lat
                lon = location.lon
            }
        }
        calendarTimespan = source.calendarTimespan?.let { PassImpl.TimeSpan(it.from, it.to, it.repeat) }
        validTimespans = source.validTimespans.map { PassImpl.TimeSpan(it.from, it.to, it.repeat) }
    }

    override suspend fun moveToCategory(id: String, categoryId: String) = withContext(ioDispatcher) {
        val targetCategoryId = categoryId.trim()
        require(targetCategoryId.isNotEmpty()) { "Category cannot be empty" }
        val pass = passStore.getPassbookForId(id) ?: error("Pass not found")
        passStore.classifier.moveToTopic(pass, targetCategoryId)
    }

    override suspend fun setProtected(id: String, isProtected: Boolean) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        protectionStore.setProtected(id, isProtected)
        passStore.notifyChange()
    }

    override suspend fun setFavorite(id: String, isFavorite: Boolean) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        favoriteStore.setFavorite(id, isFavorite)
        passStore.notifyChange()
    }

    override suspend fun setTags(id: String, tagIds: Set<String>) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.setTags(id, tagIds)
        passStore.notifyChange()
    }

    override suspend fun setNotes(id: String, notes: String) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.setNotes(id, notes)
        passStore.notifyChange()
    }

    override suspend fun recordUse(id: String) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.incrementUseCount(id)
        passStore.notifyChange()
    }

    override suspend fun setArchived(id: String, isArchived: Boolean) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.setArchived(id, isArchived)
        passStore.notifyChange()
    }

    override suspend fun setPreferredArtwork(id: String, kind: PassArtworkKind?) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.setPreferredArtwork(id, kind)
        passStore.notifyChange()
    }

    private fun applyUpdate(pass: org.ligi.passandroid.model.pass.PassImpl, update: PassUpdate) {
        pass.description = update.description
        pass.creator = update.creator
        pass.type = update.type
        pass.accentColor = update.accentColor
        pass.fields = update.fields.mapTo(mutableListOf()) {
            org.ligi.passandroid.model.pass.PassField(it.key, it.label, it.value, it.hidden, it.hint)
        }
        applyTimeSpan(pass, update.calendarTimeSpan)
        pass.locations = update.locations.map { location ->
            org.ligi.passandroid.model.pass.PassLocation().apply {
                name = location.name
                lat = location.latitude
                lon = location.longitude
            }
        }
        // The first code is the legacy single code; the others follow it, like an imported pass stores them.
        val codes = update.codes.mapNotNull { code ->
            val format = code.format ?: return@mapNotNull null
            org.ligi.passandroid.model.pass.BarCode(format, code.message.orEmpty()).apply {
                alternativeText = code.alternativeText?.ifBlank { null }
            }
        }
        pass.barCode = codes.firstOrNull()
        pass.barCodes = codes.drop(1).toMutableList()
    }

    /** A pass without an event time shows its validity in the editor, so the edit goes back to the validity. */
    private fun applyTimeSpan(pass: PassImpl, edited: PassTimeSpanSnapshot?) {
        val timeSpan = edited?.let { PassImpl.TimeSpan(from = it.from, to = it.to) }
        val validity = pass.validTimespans.orEmpty().firstOrNull()
        when {
            pass.calendarTimespan != null || validity == null -> pass.calendarTimespan = timeSpan
            timeSpan?.from != validity.from || timeSpan?.to != validity.to -> pass.validTimespans = listOfNotNull(timeSpan)
        }
    }

    private fun writeArtwork(
        id: String,
        updates: List<PassArtworkUpdate>,
        crops: Map<PassArtworkKind, NormalizedRect>,
    ) {
        updates.forEach { artwork ->
            val decoded = DocumentImportProcessor.decodeNormalizedBitmap(context, artwork.uri)
                ?: error("Cannot decode the selected image")
            val cropped = DocumentImportProcessor.crop(decoded, crops[artwork.kind] ?: NormalizedRect.Full)
            val bitmap = if (artwork.kind == PassArtworkKind.THUMBNAIL) {
                DocumentImportProcessor.scaleToMaxDimension(cropped, THUMBNAIL_MAX_DIMENSION)
            } else {
                cropped
            }
            replaceArtwork(passStore.getPathForID(id), artwork.kind, PassImpl.FILETYPE_IMAGES, bitmap)
        }
    }

    /** Crops the file that the user interface shows, and keeps its type. */
    private fun cropStoredArtwork(id: String, crops: Map<PassArtworkKind, NormalizedRect>) {
        val directory = passStore.getPathForID(id)
        crops.forEach { (kind, crop) ->
            val file = bestArtworkFile(directory, kind) ?: return@forEach
            val image = BitmapFactory.decodeFile(file.path) ?: error("Cannot decode the stored image")
            replaceArtwork(directory, kind, ".${file.extension}", DocumentImportProcessor.crop(image, crop))
        }
    }

    /** The thumbnail of a photo pass is a small copy of its strip, unless the user changes it. */
    private fun isStaleThumbnail(source: ImportSource?, update: PassUpdate, cropped: Set<PassArtworkKind>): Boolean {
        val changed = update.artworkUpdates.map(PassArtworkUpdate::kind) + update.artworkRemovals + cropped
        val isPhoto = source == ImportSource.IMAGE || source == ImportSource.CAMERA
        return isPhoto && PassArtworkKind.STRIP in cropped && PassArtworkKind.THUMBNAIL !in changed
    }

    private fun renewThumbnail(id: String) {
        val directory = passStore.getPathForID(id)
        if (bestArtworkFile(directory, PassArtworkKind.THUMBNAIL) == null) return
        val strip = bestArtworkFile(directory, PassArtworkKind.STRIP)
            ?.let { BitmapFactory.decodeFile(it.path) }
            ?: return
        val thumbnail = DocumentImportProcessor.scaleToMaxDimension(strip, THUMBNAIL_MAX_DIMENSION)
        replaceArtwork(directory, PassArtworkKind.THUMBNAIL, PassImpl.FILETYPE_IMAGES, thumbnail)
    }

    /** Writes a temporary file first, so a failure keeps the old image. */
    private fun replaceArtwork(directory: File, kind: PassArtworkKind, extension: String, bitmap: Bitmap) {
        val target = File(directory, kind.fileName + extension)
        val temporary = File(directory, target.name + ".tmp")
        try {
            temporary.writeBytes(
                if (extension == PassImpl.FILETYPE_IMAGES_JPEG) {
                    DocumentImportProcessor.encodeJpeg(bitmap)
                } else {
                    DocumentImportProcessor.encodePng(bitmap)
                },
            )
            check(temporary.renameTo(target)) { "Cannot replace the image" }
        } finally {
            temporary.delete()
        }
        // A stale density variant outranks the replacement in bestArtworkFile.
        staleArtworkFiles(directory, kind).filter { it != target }.forEach { it.delete() }
    }

    private fun removeArtwork(id: String, kinds: Set<PassArtworkKind>) {
        val directory = passStore.getPathForID(id)
        kinds.forEach { kind -> staleArtworkFiles(directory, kind).forEach(File::delete) }
    }

    private fun staleArtworkFiles(directory: File, kind: PassArtworkKind): List<File> =
        listOf("@3x", "@2x", "").flatMap { suffix ->
            ARTWORK_EXTENSIONS.map { extension -> File(directory, kind.fileName + suffix + extension) }
        }.filter { it.isFile }

    override suspend fun delete(id: String) = withContext(ioDispatcher) {
        passStore.deletePassWithId(id).also { deleted ->
            if (deleted) {
                protectionStore.remove(id)
                favoriteStore.remove(id)
                metadataStore.remove(id)
                codeLocationCacheFile(id).delete()
            }
        }
    }

    override suspend fun trashPass(id: String) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.setTrashedAt(id, Instant.now().toEpochMilli())
        passStore.notifyChange()
    }

    override suspend fun restoreFromTrash(id: String) = withContext(ioDispatcher) {
        checkNotNull(passStore.getPassbookForId(id)) { "Pass not found" }
        metadataStore.setTrashedAt(id, null)
        passStore.notifyChange()
    }

    override fun observeTrashedPasses(): Flow<List<PassSnapshot>> = flow {
        emit(trashedSnapshots())
        emitAll(passStore.updates.map { trashedSnapshots() })
    }

    override suspend fun purgeExpiredTrash(retention: Duration) = withContext(ioDispatcher) {
        val now = Instant.now().toEpochMilli()
        trashedSnapshots().filter { snapshot ->
            snapshot.trashedAtEpochMillis?.let { trashedAt -> now - trashedAt > retention.toMillis() } == true
        }.forEach { delete(it.id) }
    }

    override suspend fun emptyTrash() = withContext(ioDispatcher) {
        trashedSnapshots().forEach { delete(it.id) }
    }

    private fun trashedSnapshots() = snapshot().filter(PassSnapshot::isTrashed)

    override suspend fun export(id: String, destination: Uri, part: PassPart): Result<Unit> = withContext(ioDispatcher) {
        resultOf {
            val target = File.createTempFile("pass-export-", ".espass", context.cacheDir)
            try {
                writePassFile(id, part, target)
                context.contentResolver.openOutputStream(destination)?.use { output ->
                    target.inputStream().use { it.copyTo(output) }
                } ?: error("Cannot open the export destination")
                Unit
            } finally {
                target.delete()
            }
        }
    }

    override suspend fun exportArchive(destination: Uri): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            val passDirectories = passStore.getPassDirectories()
            context.contentResolver.openOutputStream(destination)?.use { output ->
                PassArchiveWriter(output).use { writer ->
                    writer.addIndex(passDirectories.size, Instant.now().toEpochMilli())
                    metadataFiles().filter { it.isFile }.forEach { file ->
                        writer.addFile(archiveMetadataEntryName(file.name), file)
                    }
                    passDirectories.forEach { directory ->
                        writer.addDirectory("$ARCHIVE_PASSES_DIRECTORY/${directory.name}", directory)
                    }
                }
            } ?: error("Cannot open the export destination")
            passDirectories.size
        }
    }

    override suspend fun importArchive(source: Uri): Result<ArchiveRestoreSummary> = withContext(ioDispatcher) {
        runCatching {
            val archive = File.createTempFile("passtick-backup-", ".zip", context.cacheDir)
            val stagingRoot = File(context.cacheDir, ARCHIVE_RESTORE_CACHE_DIR).apply {
                deleteRecursively()
                mkdirs()
            }
            try {
                context.contentResolver.openInputStream(source)?.use { input ->
                    archive.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Cannot open the backup archive")
                PassArchiveReader(archive).use { reader -> restoreArchive(reader, stagingRoot) }
            } finally {
                archive.delete()
                stagingRoot.deleteRecursively()
            }
        }
    }

    private fun restoreArchive(reader: PassArchiveReader, stagingRoot: File): ArchiveRestoreSummary {
        val ids = reader.passIds()
        val metadataDirectory = File(stagingRoot, ARCHIVE_METADATA_DIRECTORY)
        reader.extractMetadata(metadataDirectory)
        val passStagingRoot = File(stagingRoot, ARCHIVE_PASSES_DIRECTORY)
        val archivedMetadata = FilePassMetadataStore(File(metadataDirectory, METADATA_FILE_NAME))
        val archivedPinned = FileFavoriteStore(File(metadataDirectory, PINNED_FILE_NAME))
        val archivedProtection = FilePassProtectionStore(File(metadataDirectory, PROTECTION_FILE_NAME))
        val archivedTopics = readClassifierTopics(File(metadataDirectory, CLASSIFIER_STATE_ARCHIVE_NAME))
        val restored = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val failed = mutableListOf<String>()
        ids.forEach { id ->
            val target = passStore.getPathForID(id)
            when {
                target.exists() -> skipped += id
                !reader.hasPassFile(id) -> failed += id
                else -> {
                    val staging = File(passStagingRoot, id)
                    runCatching {
                        staging.deleteRecursively()
                        reader.extractPass(id, staging)
                        movePassIntoPlace(staging, target)
                        val pass = requireNotNull(passStore.getPassbookForId(id)) { "Restored pass is unreadable" }
                        metadataStore.setTags(id, archivedMetadata.tags(id))
                        metadataStore.setArchived(id, archivedMetadata.isArchived(id))
                        metadataStore.setPreferredArtwork(id, archivedMetadata.preferredArtwork(id))
                        metadataStore.setTrashedAt(id, archivedMetadata.trashedAt(id))
                        metadataStore.setNotes(id, archivedMetadata.notes(id))
                        metadataStore.setUseCount(id, archivedMetadata.useCount(id))
                        favoriteStore.setFavorite(id, archivedPinned.isFavorite(id))
                        protectionStore.setProtected(id, archivedProtection.isProtected(id))
                        archivedTopics[id]?.let { topic -> passStore.classifier.moveToTopic(pass, topic) }
                    }.onFailure {
                        staging.deleteRecursively()
                        passStore.deletePassWithId(id)
                        failed += id
                    }.onSuccess {
                        restored += id
                    }
                }
            }
        }
        passStore.notifyChange()
        return archiveRestoreSummary(restored, skipped, failed)
    }

    private fun metadataFiles(): List<File> = listOf(
        File(context.filesDir, METADATA_FILE_NAME),
        File(context.filesDir, PINNED_FILE_NAME),
        File(context.filesDir, PROTECTION_FILE_NAME),
        File(context.filesDir, CLASSIFIER_STATE_FILE_NAME),
    )

    private fun readClassifierTopics(file: File): Map<String, String> = runCatching {
        val json = JSONObject(file.readText())
        buildMap {
            json.keys().forEach { id -> json.optString(id).takeIf(String::isNotBlank)?.let { put(id, it) } }
        }
    }.getOrDefault(emptyMap())

    override suspend fun prepareShare(id: String, part: PassPart): Result<Uri> = withContext(ioDispatcher) {
        resultOf {
            val original = File(passStore.getPathForID(id), ORIGINAL_SOURCE_FILE_NAME)
            val target = when {
                part != PassPart.Whole -> {
                    // The new id gives each share its own folder, so a receiver keeps the file that it got.
                    val content = buildPart(id, part)
                    val name = context.partFileName(content.pass.description, part)
                    File(context.cacheDir, "share/${content.pass.id}/$name.espass").also { writePartFile(id, content, it) }
                }
                original.isFile -> original
                else -> File(context.cacheDir, "share/$id.espass").also { writePassFile(id, part, it) }
            }
            FileProvider.getUriForFile(context, context.getString(R.string.authority_fileprovider), target)
        }
    }

    private fun snapshot() = passStore.passMap.values.map { pass ->
        val topic = passStore.classifier.getTopic(pass.id, context.getString(R.string.topic_new))
        val legacyTag = topic.takeUnless { it in setOf("new", "trash", "archive", "favorites", "past") }
        val isLegacy = pass.id !in migratedLegacyPassIds &&
            (topic in setOf("archive", "favorites", "past") || legacyTag != null)
        if (isLegacy) {
            if (topic == "favorites") favoriteStore.setFavorite(pass.id, true)
            if (topic == "archive") metadataStore.setArchived(pass.id, true)
            legacyTag?.let { metadataStore.setTags(pass.id, metadataStore.tags(pass.id) + it) }
            passStore.classifier.moveToTopic(pass, context.getString(R.string.topic_new))
            migratedLegacyPassIds += pass.id
        }
        val currentTopic = passStore.classifier.getTopic(pass.id, context.getString(R.string.topic_new))
        // Legacy classifier data keeps "trash" as a topic; it moves into trashedAt metadata on first read.
        val trashedAt = metadataStore.trashedAt(pass.id) ?: if (currentTopic == "trash") {
            Instant.now().toEpochMilli().also { metadataStore.setTrashedAt(pass.id, it) }
        } else {
            null
        }
        pass.toSnapshot(
            passStore.getPathForID(pass.id),
            currentTopic,
            protectionStore.isProtected(pass.id),
            favoriteStore.isFavorite(pass.id),
            metadataStore.tags(pass.id),
            metadataStore.isArchived(pass.id),
            metadataStore.preferredArtwork(pass.id),
            trashedAt,
            metadataStore.notes(pass.id),
            metadataStore.useCount(pass.id),
        )
    }

    private fun visibleSnapshots() = snapshot().filterNot { it.isTrashed || it.categoryId == "trash" }
}

private fun Pass.toSnapshot(
    path: File,
    categoryId: String,
    isProtected: Boolean = false,
    isFavorite: Boolean = false,
    tagIds: Set<String> = emptySet(),
    isArchived: Boolean = false,
    preferredArtworkKind: PassArtworkKind? = null,
    trashedAtEpochMillis: Long? = null,
    notes: String = "",
    useCount: Int = 0,
) = PassSnapshot(
    id = id,
    description = description.orEmpty(),
    creator = creator,
    type = type,
    accentColor = accentColor,
    barcodeFormat = barCode?.format,
    barcodeMessage = barCode?.message,
    barcodeAlternativeText = barCode?.alternativeText,
    fields = fields.map { PassFieldSnapshot(it.key, it.label.orEmpty(), it.value.orEmpty(), it.hide, it.hint) },
    locations = locations.map { PassLocationSnapshot(it.name, it.lat, it.lon) },
    calendarTimeSpan = calendarTimespan?.let { PassTimeSpanSnapshot(it.from, it.to) }
        ?: validTimespans?.firstOrNull()?.let { PassTimeSpanSnapshot(it.from, it.to) },
    expiresAt = validTimespans?.firstOrNull()?.to,
    categoryId = categoryId,
    artwork = PassArtworkKind.entries.mapNotNull { kind ->
        bestArtworkFile(path, kind)
            ?.readBytes()
            ?.let { PassArtworkSnapshot(kind, it) }
    },
    isProtected = isProtected,
    isFavorite = isFavorite,
    tagIds = tagIds,
    isArchived = isArchived,
    preferredArtworkKind = preferredArtworkKind,
    trashedAtEpochMillis = trashedAtEpochMillis,
    notes = notes,
    useCount = useCount,
    importSource = importSource ?: inferredImportSource(path),
    hasDocument = File(path, DOCUMENT_FILE_NAME).isFile,
    documentPageCount = documentPageCount,
    barcodes = (listOfNotNull(barCode) + barCodes)
        .distinctBy { it.format to it.message }
        .map { PassBarcodeSnapshot(it.format, it.message, it.alternativeText) },
    isAppMade = app == APP,
)

/**
 * Passes imported as photo or PDF before document metadata existed carry only strip artwork
 * and no barcode. Treating them as document passes keeps them zoomable and visible on cards.
 */
private fun Pass.inferredImportSource(path: File): ImportSource? {
    val impl = this as? org.ligi.passandroid.model.pass.PassImpl ?: return null
    if (impl.app != APP || impl.barCode != null) return null
    if (File(path, DOCUMENT_FILE_NAME).isFile) return ImportSource.PDF
    if (STRIP_ARTWORK_FILE_NAMES.none { File(path, it).isFile }) return null
    val otherArtwork = PassArtworkKind.entries
        .filterNot { it == PassArtworkKind.STRIP }
        .any { bestArtworkFile(path, it) != null }
    return if (otherArtwork) null else ImportSource.IMAGE
}

internal fun bestArtworkFile(path: File, kind: PassArtworkKind): File? {
    val candidates = buildList {
        for (suffix in listOf("@3x", "@2x", "")) {
            for (extension in ARTWORK_EXTENSIONS) {
                add(File(path, kind.fileName + suffix + extension))
            }
        }
    }.filter { it.isFile && it.length() > 0L }
    return candidates.mapNotNull { file -> pngPixelArea(file)?.let { area -> file to area } }
        .maxByOrNull { it.second }
        ?.first
        ?: candidates.firstOrNull()
}

private fun pngPixelArea(file: File): Long? = runCatching {
    val header = ByteArray(24)
    file.inputStream().use { input ->
        var offset = 0
        while (offset < header.size) {
            val count = input.read(header, offset, header.size - offset)
            if (count < 0) return null
            offset += count
        }
    }
    if (!header.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE) ||
        !header.copyOfRange(12, 16).contentEquals(PNG_IHDR)
    ) return null
    val width = header.readPositiveInt(16) ?: return null
    val height = header.readPositiveInt(20) ?: return null
    width.toLong() * height
}.getOrNull()

private fun ByteArray.readPositiveInt(offset: Int): Int? {
    val value = (this[offset].toInt() and 0xFF shl 24) or
        (this[offset + 1].toInt() and 0xFF shl 16) or
        (this[offset + 2].toInt() and 0xFF shl 8) or
        (this[offset + 3].toInt() and 0xFF)
    return value.takeIf { it > 0 }
}

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

internal fun ByteArray.isPng(): Boolean = size > PNG_SIGNATURE.size && copyOf(PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)
private val PNG_IHDR = byteArrayOf(0x49, 0x48, 0x44, 0x52)
