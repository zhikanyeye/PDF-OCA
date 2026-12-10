# 第三方组件与许可

PDF-OCA 原创源码采用 GNU AGPL 第 3 版，附带针对 ML Kit OCR 组件的有限链接例外。第三方组件及其模型保留各自的许可和权利声明。

| 主要组件 | 许可或适用条款 |
| --- | --- |
| Kotlin、Kotlin Coroutines | Apache License 2.0 |
| AndroidX、Jetpack Compose | Apache License 2.0 |
| OkHttp | Apache License 2.0 |
| PDFBox-Android | Apache License 2.0 |
| Google ML Kit OCR SDK、识别模型及其所需 Google 运行时 | Google ML Kit 条款及其引用条款 |

具体版本以 Gradle 依赖声明及构建解析结果为准。分发时应保留所使用组件附带的版权、许可与 NOTICE 声明。

## OCR 组件

项目对 ML Kit 的组合分发授权范围见 [有限链接例外](LICENSES/ML-Kit-exception.txt)。该例外不改变 PDF-OCA 原创源码的 AGPL 义务，也不向 Google 组件授予额外权利。

OCR 图像处理在设备上执行。SDK 可能连接 Google 获取更新，并发送性能和使用指标。使用者可查看 Google 的适用条款及隐私说明。

- [Google ML Kit 条款与隐私](https://developers.google.com/ml-kit/terms)
- [Google APIs 服务条款](https://developers.google.com/terms)
- [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)
