package org.ligi.passandroid.imports

import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.io.File

/**
 * Failures covered: lost data, stale source, damaged file, unknown format, missing file and directory, a failed
 * page that looks empty or stays in the cache, pages above the limit, an entry for a deleted pass.
 */
class CodeLocationCacheTest {

    @get:Rule val folder = TemporaryFolder()

    private val code = LocatedCode(PassBarCodeFormat.QR_CODE, "one \"quoted\"", 2, NormalizedRect(0.1f, 0.2f, 0.3f, 0.4f))
    private val codes = CodeScan(listOf(code), setOf(0, 2))

    private fun load(file: File, pageCount: Int, exists: Boolean = true, scanPage: (Int) -> List<LocatedCode>?) =
        runBlocking { CodeLocationCache.load(file, "key", pageCount, { exists }) { scanPage(it) } }

    @Test
    fun aFailedPageIsNotScannedAndTheScanIsNotStored() {
        val file = File(folder.root, "entry.json")

        val scan = load(file, 3) { page -> if (page == 1) null else listOf(code.copy(pageIndex = page)) }

        assertThat(scan.scannedPages).containsExactly(0, 2)
        assertThat(scan.codes.map { it.pageIndex }).containsExactly(0, 2)
        assertThat(file).doesNotExist()
    }

    @Test
    fun aPageWithoutMemoryIsNotScannedAndTheScanIsNotStored() {
        val file = File(folder.root, "entry.json")

        val scan = load(file, 2) { page -> if (page == 0) throw OutOfMemoryError() else listOf(code.copy(pageIndex = page)) }

        assertThat(scan.scannedPages).containsExactly(1)
        assertThat(scan.codes.map { it.pageIndex }).containsExactly(1)
        assertThat(file).doesNotExist()
    }

    @Test
    fun aScanUpToThePageLimitIsStored() {
        val file = File(folder.root, "entry.json")

        val scan = load(file, DocumentImportProcessor.MAX_DETECTION_PAGES + 2) { emptyList() }

        assertThat(scan.scannedPages).hasSize(DocumentImportProcessor.MAX_DETECTION_PAGES)
        assertThat(load(file, 1) { error("must use the stored scan") }).isEqualTo(scan)
    }

    @Test
    fun aDeletedPassGetsNoEntry() {
        val file = File(folder.root, "entry.json")

        load(file, 1, exists = false) { emptyList() }

        assertThat(file).doesNotExist()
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
