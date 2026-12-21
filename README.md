<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_launcher_art.png" width="112" alt="PDF-OCA 图标" />

# PDF-OCA · Android PDF 阅读与编辑

阅读、识别、裁剪、分割、合并，让日常文档处理更顺手。

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-315C9B?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white)
[![License](https://img.shields.io/badge/License-AGPL--3.0_only_%2B_OCR_exception-315C9B)](#开源许可)
[![Build](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/android.yml/badge.svg)](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/android.yml)

[下载应用](https://github.com/zhikanyeye/PDF-OCA/releases) · [反馈问题](https://github.com/zhikanyeye/PDF-OCA/issues) · [查看源码](https://github.com/zhikanyeye/PDF-OCA)

</div>

## 常用功能

| 功能 | 支持内容 |
| --- | --- |
| PDF 阅读 | 保留原版布局，可切换舒适阅读：文字随屏幕重排、可调字号行距和页边距、羊皮纸及夜间配色。扫描页可按页离线识别。两种阅读模式均支持离线全文查找，显示匹配页和上下文，点选结果即可跳页。 |
| OCR 文字识别 | 内置 PP-OCRv6 Tiny，可按需下载 Small / Medium 模型，支持图片、当前页或全文，可校对、导出 TXT，或将图片和 PDF 导出为带可搜索文字层的 PDF |
| 固定与比例分割 | 行列等分、上下或左右分割、自定义比例 |
| 自由画线分割 | 任意角度多直线、端点调整、撤销与重做 |
| 自定义裁剪 | 拖出保留区域，预览裁剪结果 |
| 选择处理页面 | 单页、多页、全选与反选，仅处理选中页面 |
| PDF 合并 | 多文件选择、顺序调整、合并另存 |
| 文档转换 | 图片转 PDF、PDF 逐页导出 PNG / JPG、提取 PDF 原有文字 |
| 文件管理 | 最近文件显示阅读进度，重新打开自动续读。可一键收藏，在文件菜单中分享原件或直接进入标注、签名、原文编辑、识别、整理和分割 |
| 快速跳页 | 点按阅读器标题栏，输入页码、拖动滑块或选择首页和末页，再点“跳转” |
| 手写签名 | 手写笔画、撤销与清空，支持调整大小、位置和不透明度；不含证书数字签名 |
| 长图导出 | 指定页码合成纵向 PNG 长图，可选择宽度 |
| 文档压缩 | 三档优化嵌入图片，保留原文字和矢量内容 |
| 密码保护 | AES-256 打开密码、所有者密码、打印/复制/编辑限制，可直接打开的受限 PDF 可另存无保护副本，打开需要密码时可凭所有者密码解密 |
| 编辑扫描页 | OCR 定位行，修改或批量重建为可选中的 PDF 文字；框选扫描页内的图片区域可换图 |
| 拖动对象 | 新增文字、图片和签名可在页内手动拖动位置 |
| 点选原文编辑 | 直接点击页面文字框增删文字，尽量保留原字体，缺字时自动换用替代字体，支持撤销 |
| 删除已有水印 | 检查原 PDF 的独立文字、图片、图形及水印批注，点选对象、预览前后并按页码查找同类水印 |
| 实时预览 | 新增内容、文字样式、裁剪分割在保存前显示效果 |
| 版本更新 | 自动检查或在设置中手动检查，匹配设备 APK，提供备用更新清单 |
| AI 助手 | 配置 OpenAI 兼容服务，发送文字提问 |
| 页面整理 | 删除、复制、旋转、排序和当前页提取 |
| 添加内容 | 中文及多行文字、图片，文字或图片水印 |
| 页面标注 | 高亮、下划线、删除线和方框，保存为标准 PDF 注释 |
| 替换图片 | 点选原有图片沿用位置与大小，仅替换该处绘制 |
| 表单与书签 | 填写常见交互表单，查看目录、跳页、增删书签或从编号标题生成大纲 |
| 批量处理 | 同批压缩或加水印，处理结果分别保存到 ZIP |
| 文档比较与朗读 | 按页对比文字增删，使用已安装的系统离线语音朗读 |
| 纸张尺寸 | 选页适配 A4、A5 或 Letter，自动裁白边 |

## 安装

在 [Releases](https://github.com/zhikanyeye/PDF-OCA/releases) 下载适合设备的 APK。大多数现代手机和平板选择 **arm64-v8a**，32 位 ARM 设备选择 **armeabi-v7a**。

## 怎样分割 PDF

1. 打开“裁剪与拆分”，选择 PDF 文件。
2. 在“选择页面”中勾选处理范围，也可以全选。
3. 设置等分、比例、画线或裁剪方案，核对区域编号及输出页数。
4. 点击“应用 N 页”，返回阅读器后保存为新 PDF。
5. 导出完成后点击“打开结果”，查看处理后的文档。

自由画线按直线延伸至页边，支持斜线和交叉线，最多设置 12 条线、生成 64 个区域。切换预览页会保留已选范围。未选中的页面保持原有顺序。

## 使用说明

OCR 将识别结果按页面位置写入隐藏文字层，同页已有的匹配文字无需再次写入。扫描编辑适用于原本为图片的页面，重建已编辑区域，字体与底色近似。复杂图文、段落重排和表格结构还原暂未提供。已有水印删除适用于独立对象，候选检测结合对象位置、透明度、倾斜和背景标记，需要核对预览。嵌进扫描图片的水印暂不能无损去除。支持替换和删除可解析的页面原文字段。嵌套图形内的文字暂不支持。新增文字采用图像叠加，可设置字号、字体、颜色、对齐等样式；新增内容与裁剪分割会实时预览，无需先保存。

Word / Excel 排版转换、动态 XFA 和证书数字签名暂未提供。比较以页码对齐可提取的文字。设备需安装对应语言的离线语音才能朗读。

退出或切换文档时会提示未保存的编辑。应用进程结束前仍需保存文件。OCR 在设备上处理图像。AI 助手会将你主动发送的文字传给所配置的服务。

## 开源许可

PDF-OCA 原创源码采用 **GNU AGPL-3.0-only**。修改、分发及通过网络提供修改版服务时，应履行许可证规定的源码提供、同许可和声明保留等义务。完整条款以 [LICENSE](LICENSE) 为准。

OCR 采用 PaddleOCR PP-OCRv6 Tiny、ONNX Runtime 和 OpenCV。组件及模型遵循各自许可，详见 [第三方组件说明](THIRD_PARTY_NOTICES.md)。仓库保留适用于历史版本的 [ML Kit 有限链接例外](LICENSES/ML-Kit-exception.txt)。

## 作者与项目

PDF-OCA 由 [zhikanyeye](https://github.com/zhikanyeye) 创建。项目地址和 Star 入口也可以在 App 的「设置 → 关于 PDF-OCA」找到。

## 问题反馈

请在 [Issues](https://github.com/zhikanyeye/PDF-OCA/issues) 提供设备型号、Android 版本、操作步骤及问题现象。涉及文档问题时，可提供脱敏后的示例文件。
