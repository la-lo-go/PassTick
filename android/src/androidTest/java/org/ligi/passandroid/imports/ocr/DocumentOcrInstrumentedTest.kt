package org.ligi.passandroid.imports.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.ligi.passandroid.imports.readDocumentDetails
import org.ligi.passandroid.model.pass.PassType
import org.threeten.bp.LocalDate
import org.threeten.bp.LocalTime

@RunWith(AndroidJUnit4::class)
class DocumentOcrInstrumentedTest {

    @Test
    fun readsTheDataOfATicketImage() {
        val bitmap = ticket("CARMEN" to 90f, "Teatro Real" to 48f, "15/01/2027 19:30 h" to 48f, "Butaca 12" to 32f)

        val page = DocumentOcr.read(InstrumentationRegistry.getInstrumentation().targetContext, bitmap)
        val details = readDocumentDetails(emptyList(), text = "", today = LocalDate.of(2026, 12, 27), page = page)

        assertThat(details.title).isEqualTo("CARMEN")
        assertThat(details.type).isEqualTo(PassType.EVENT)
        assertThat(details.date).isEqualTo(LocalDate.of(2027, 1, 15))
        assertThat(details.time).isEqualTo(LocalTime.of(19, 30))
        assertThat(details.place).isEqualTo("Teatro Real")
    }

    private fun ticket(vararg lines: Pair<String, Float>): Bitmap {
        val bitmap = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        lines.forEachIndexed { index, (text, size) ->
            paint.textSize = size
            canvas.drawText(text, 60f, 140f + index * 120f, paint)
        }
        return bitmap
    }
}
