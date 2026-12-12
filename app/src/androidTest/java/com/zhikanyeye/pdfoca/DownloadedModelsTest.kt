package com.zhikanyeye.pdfoca

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zhikanyeye.pdfoca.ocr.OcrModels
import com.zhikanyeye.pdfoca.ocr.OfflineOcr
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DownloadedModelsTest {
    @Test fun threeTiersRecognizeChineseAndNumbers() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val output = context.getExternalFilesDir("ui-review")!!.apply { mkdirs() }
        val sample = Bitmap.createBitmap(1000, 600, Bitmap.Config.ARGB_8888)
        Canvas(sample).apply {
            drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 70f }
            drawText("文档识别测试", 60f, 160f, paint)
            drawText("PDF OCA 2026", 60f, 300f, paint)
        }
        try {
            for (id in OcrModels.ids) {
                if (id != "tiny") OcrModels.install(context, id, false) { _, _ -> }
                OcrModels.select(context, id)
                val engine = OfflineOcr.create(context, true)
                try {
                    val result = engine.recognize(sample)
                    val text = result.results.joinToString("\n") { it.text }
                    File(output, "ocr-$id.txt").writeText(text + "\n${result.totalTimeMs} ms")
                    assertTrue("$id Chinese: $text", text.contains("文档"))
                    assertTrue("$id numbers: $text", text.contains("2026"))
                } finally { engine.close() }
            }
        } finally { sample.recycle(); OcrModels.select(context, "tiny") }
    }
}
