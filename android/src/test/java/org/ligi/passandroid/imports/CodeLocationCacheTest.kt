package org.ligi.passandroid.imports

import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.io.File

/**
 * Failures covered: lost data, stale source, damaged file, unknown format, missing file and directory, a failed
 * page that looks empty or counts as scanned, pages above the limit, an entry for a deleted pass, pages that
 * arrive only at the end, finished pages that are lost when the scan stops, a result for an old source, a temporary
 * file that stays after a failed write.
 */
class CodeLocationCacheTest {

    @get:Rule val folder = TemporaryFolder()

    private val code = LocatedCode(PassBarCodeFormat.QR_CODE, "one \"quoted\"", 2, NormalizedRect(0.1f, 0.2f, 0.3f, 0.4f))
    private val codes = CodeScan(listOf(code), setOf(0, 2))

    private fun load(
        file: File,
        pageCount: Int,
        current: () -> Boolean = { true },
        onPage: (CodeScan) -> Unit = {},
        scanPage: (Int) -> List<LocatedCode>?,
    ) = runBlocking { CodeLocationCache.load(file, "key", pageCount, current, { onPage(it) }) { scanPage(it) } }

    private fun page(index: Int) = listOf(code.copy(pageIndex = index))

    @Test
    fun eachScannedPageArrivesAtOnce() {
        val seen = mutableListOf<Set<Int>>()

        load(File(folder.root, "entry.json"), 3, onPage = { seen += it.scannedPages }) { page(it) }

        assertThat(seen).containsExactly(emptySet(), setOf(0), setOf(0, 1), setOf(0, 1, 2))
    }

    @Test
    fun aStoppedScanContinuesWithThePagesThatAreLeft() {
        val file = File(folder.root, "entry.json")
        runCatching { load(file, 3) { if (it == 2) throw CancellationException() else page(it) } }
        val scanned = mutableListOf<Int>()

        val scan = load(file, 3) { scanned += it; page(it) }

        assertThat(scanned).containsExactly(2)
        assertThat(scan.scannedPages).containsExactly(0, 1, 2)
        assertThat(scan.codes.map { it.pageIndex }).containsExactly(0, 1, 2)
    }

    @Test
    fun aFailedPageIsNotStoredAsScannedAndIsScannedAgain() {
        listOf<() -> List<LocatedCode>?>({ null }, { throw OutOfMemoryError() }).forEachIndexed { index, failure ->
            val file = File(folder.root, "entry$index.json")

            val scan = load(file, 3) { if (it == 1) failure() else page(it) }
            val scanned = mutableListOf<Int>()
            load(file, 3) { scanned += it; page(it) }

            assertThat(scan.scannedPages).containsExactly(0, 2)
            assertThat(scan.codes.map { it.pageIndex }).containsExactly(0, 2)
            assertThat(scanned).containsExactly(1)
        }
    }

    @Test
    fun aScanUpToThePageLimitIsStored() {
        val file = File(folder.root, "entry.json")

        val scan = load(file, DocumentImportProcessor.MAX_DETECTION_PAGES + 2) { emptyList() }

        assertThat(scan.scannedPages).hasSize(DocumentImportProcessor.MAX_DETECTION_PAGES)
        assertThat(load(file, 1) { error("must use the stored scan") }).isEqualTo(scan)
    }

    @Test
    fun aChangedSourceFailsTheScan() {
        listOf<(Int) -> List<LocatedCode>?>({ page(it) }, { null }).forEachIndexed { index, lastPage ->
            val file = File(folder.root, "entry$index.json")
            var current = true
            val scanned = mutableListOf<Int>()

            val scan = runCatching {
                load(file, 3, current = { current }) {
                    scanned += it
                    current = it == 0
                    if (it == 0) page(it) else lastPage(it)
                }
            }

            assertThat(scan.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
            assertThat(scanned).containsExactly(0, 1)
            assertThat(CodeLocationCache.read(file, "key")?.scannedPages).containsExactly(0)
        }
    }

    @Test
    fun aDeletedPassGetsNoEntry() {
        val file = File(folder.root, "entry.json")

        val scan = runCatching { load(file, 1, current = { false }) { emptyList() } }

        assertThat(scan.isFailure).isTrue()
        assertThat(file).doesNotExist()
    }

    @Test
    fun aFailedWriteLeavesNoTemporaryFile() {
        val file = folder.newFolder("entry.json")
        File(file, "blocks the move").createNewFile()

        CodeLocationCache.write(file, "key", codes)

        assertThat(folder.root.list()).containsExactly("entry.json")
    }

    @Test
    fun storedCodesComeBackForTheSameSource() {
        val file = File(folder.root, "new/entry.json")

        CodeLocationCache.write(file, "key", codes)

        assertThat(CodeLocationCache.read(file, "key")).isEqualTo(codes)
    }

    @Test
    fun aChangedSourceOrAMissingFileNeedsANewScan() {
        val file = folder.newFile()
        CodeLocationCache.write(file, "key", codes)

        assertThat(CodeLocationCache.read(file, "other")).isNull()
        assertThat(CodeLocationCache.read(File(folder.root, "absent"), "key")).isNull()
    }

    @Test
    fun aDamagedFileNeedsANewScan() {
        val file = folder.newFile()
        CodeLocationCache.write(file, "key", codes)
        file.writeText(file.readText().dropLast(10))
        assertThat(CodeLocationCache.read(file, "key")).isNull()

        file.writeText("""{"key":"key","codes":[{"format":"NOPE"}]}""")
        assertThat(CodeLocationCache.read(file, "key")).isNull()
    }
}
