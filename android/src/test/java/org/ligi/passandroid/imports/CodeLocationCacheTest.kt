package org.ligi.passandroid.imports

import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.ligi.passandroid.model.pass.PassBarCodeFormat
import java.io.File

/** Failures covered: lost data, stale source, damaged file, unknown format, missing file and directory. */
class CodeLocationCacheTest {

    @get:Rule val folder = TemporaryFolder()

    private val codes = listOf(
        LocatedCode(PassBarCodeFormat.QR_CODE, "one \"quoted\"", 2, NormalizedRect(0.1f, 0.2f, 0.3f, 0.4f)),
    )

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
