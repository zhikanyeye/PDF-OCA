package com.zhikanyeye.pdfoca.ocr

import android.content.Context
import android.graphics.Bitmap
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.model.OCRRunResult
import com.paddle.ocr.util.OpenCVUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class OfflineOcr private constructor(private val engine: PaddleOCR) {
    companion object {
        suspend fun create(context: Context, detailed: Boolean): OfflineOcr {
            var loaded: PaddleOCR? = null
            try {
                return withContext(Dispatchers.IO) {
                    check(OpenCVUtils.init(context)) { "识别引擎初始化失败，请重新打开应用" }
                    val config = PaddleOCRConfig(detLimitType = "max", detLimitSideLen = if (detailed) 1536 else 960,
                        detMaxSideLimit = 2400, recScoreThresh = .15f)
                    val engine = PaddleOCR.create(context.applicationContext, config, EngineConfig(numThreads = 2))
                    loaded = engine
                    OfflineOcr(engine)
                }
            } catch (error: Throwable) {
                withContext(NonCancellable) { loaded?.release() }
                throw error
            }
        }
    }
    suspend fun recognize(bitmap: Bitmap): OCRRunResult = engine.recognize(bitmap)
    suspend fun close() = withContext(NonCancellable) { engine.release() }
}
