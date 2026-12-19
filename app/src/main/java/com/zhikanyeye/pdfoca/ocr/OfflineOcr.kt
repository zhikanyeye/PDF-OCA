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
                    // Detection allocates several RGB float planes. Keep high resolution for recognition crops.
                    val maxSide = when (Runtime.getRuntime().maxMemory() shr 20) {
                        in 0L..24L -> 416
                        in 25L..48L -> 672
                        in 49L..96L -> 1024
                        else -> 1536
                    }
                    val config = PaddleOCRConfig(detLimitType = "max", detLimitSideLen = minOf(maxSide, if (detailed) 1536 else 960),
                        detMaxSideLimit = 2400, recScoreThresh = .15f)
                    val id = OcrModels.selected(context)
                    check(OcrModels.installed(context, id)) { "所选模型不可用，请在模型管理中重新下载或切换到 Tiny" }
                    val directory = OcrModels.directory(context, id)
                    val engine = if (id == "tiny") PaddleOCR.create(context.applicationContext, config, EngineConfig(numThreads = 2))
                    else PaddleOCR.create(context.applicationContext, config, EngineConfig(numThreads = 2),
                        java.io.File(directory, "det.onnx").absolutePath, java.io.File(directory, "rec.onnx").absolutePath,
                        java.io.File(directory, "rec.yml").absolutePath)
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
