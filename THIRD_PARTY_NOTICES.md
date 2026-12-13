# 第三方组件与许可

PDF-OCA 原创源码采用 GNU AGPL 第 3 版。第三方组件及模型保留各自的许可和权利声明。

| 主要组件 | 许可证 |
| --- | --- |
| Kotlin、Kotlin Coroutines | Apache License 2.0 |
| AndroidX、Jetpack Compose | Apache License 2.0 |
| OkHttp | Apache License 2.0 |
| PDFBox-Android | Apache License 2.0 |
| PaddleOCR Android SDK、PP-OCRv6 Tiny 模型 | Apache License 2.0 |
| ONNX Runtime | MIT License |
| OpenCV | Apache License 2.0 |

PaddleOCR SDK 来源于官方仓库提交 `5cf92330404ea5860077b488557bdce2268e980e`，源码保留原作者声明。模型下载地址、文件大小和 SHA-256 记录在 [模型清单](ocr-engine/MODELS.json)。[PaddleOCR Apache 2.0 许可全文](LICENSES/PaddleOCR-Apache-2.0.txt)。

仓库保留 [ML Kit 有限链接例外](LICENSES/ML-Kit-exception.txt)，供包含该组件的历史版本使用。具体版本以 Gradle 依赖声明及构建解析结果为准。分发时应保留组件的版权、许可与 NOTICE 声明。

- [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR)
- [PP-OCRv6 Tiny 检测模型](https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_det_onnx)
- [PP-OCRv6 Tiny 识别模型](https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_rec_onnx)
- [ONNX Runtime 许可](https://github.com/microsoft/onnxruntime/blob/main/LICENSE)
- [OpenCV 许可](https://github.com/opencv/opencv/blob/4.x/LICENSE)

### Droid Sans Fallback

Editable text reconstructed from scans uses Droid Sans Fallback, digitized data
copyright Google Corporation © 2006, under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
The [AOSP distribution](https://github.com/aosp-mirror/platform_frameworks_base/tree/android-4.4_r1/data/fonts)
is verified against a pinned SHA-256 checksum at build time.
