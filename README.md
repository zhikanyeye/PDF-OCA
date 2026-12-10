<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_launcher_art.png" width="112" alt="PDF-OCA 应用图标" />

# PDF-OCA

**把阅读、识别和页面整理放进一个轻巧的 Android 工具。**

[![Android Build](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/android.yml/badge.svg)](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/android.yml)
[![Android Release](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/release.yml/badge.svg)](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/release.yml)

[下载版本](https://github.com/zhikanyeye/PDF-OCA/releases) · [构建记录](https://github.com/zhikanyeye/PDF-OCA/actions) · [反馈问题](https://github.com/zhikanyeye/PDF-OCA/issues)

</div>

## 日常文档，一处处理

| 功能 | 使用方式 |
| --- | --- |
| 阅读 | 连续滚动、双指缩放、恢复缩放、跳页和清晰度调整 |
| OCR 识别与编辑 | 识别当前页或全文的中英文文字，校对、复制、导出 UTF-8 TXT，中断时保留已完成页结果 |
| 固定分割 | 设置 1–8 行、1–8 列，预览等分结果 |
| 比例分割 | 左右或上下分割，支持 1∶2、1∶1、2∶1 和自定义比例 |
| 自由画线 | 任意角度连续画直线，拖动端点、撤销、重做，最多 12 条线和 64 个区域 |
| 裁剪 | 在页面拖出保留区域，重新拖动即可调整 |
| 页面范围 | 独立勾选分割页，支持全选、全不选和反选 |
| 合并 | 多选 PDF，调整文件顺序、移除文件并另存 |
| 页面管理 | 删除、复制、旋转、排序及当前页提取 |
| 内容叠加 | 添加中文、多行文字、图片及水印，调整后保存 |

## 从选页到导出

1. 在首页打开“裁剪与拆分”，选择 PDF。
2. 打开“选择页面”，勾选需要处理的页面。默认只选当前页，可手动全选。
3. 选择固定等分、比例、自由画线或裁剪。切换预览页会保留已勾选范围。
4. 检查每页区域数、总输出页数，点击“应用 N 页”。
5. 返回阅读器点击“工具 → 保存”，另存新 PDF，打开结果检查。

自由画线会延伸至页面边界，支持斜线和交叉线。各区域按预览顺序生成 PDF 页面，未处理页面保留在文档顺序中。斜线采用多边形裁切保留原始 PDF 内容，输出页面保持矩形边界。

## 安装与构建

最低支持 **Android 8.0**。日常测试包在 [Android Build](https://github.com/zhikanyeye/PDF-OCA/actions/workflows/android.yml) 的 `pdf-oca-optimized-apks` 产物中。

| 安装包架构 | 适用设备 |
| --- | --- |
| `arm64-v8a` | 大多数现代 Android 手机和平板 |
| `armeabi-v7a` | 32 位 ARM 设备 |
| `x86_64` / `x86` | 对应架构的设备或模拟器 |

测试包使用测试签名。正式发布包是否完成签名，以该版本的 `INSTALL.md` 为准。标有 `unsigned` 的 APK 需签名后安装。

本地构建需要 JDK 17、Android SDK 35 和 Gradle 8.11.1。

```bash
gradle wrapper --gradle-version 8.11.1
./gradlew testDebugUnitTest assemblePreview
```

## 大版本自动发布

重大功能更新完成后，更新 `app/build.gradle.kts` 的 `versionName` 与递增的 `versionCode`，合并经过测试的代码，再推送同名版本标签。

```bash
git tag v0.9.0
git push origin v0.9.0
```

`Android Release` 工作流会自动执行版本校验、分割几何回归测试和压缩构建，然后创建 GitHub Release，上传各架构 APK、AAB、图标资源、安装说明及 SHA-256 校验文件。含 `-` 的版本标签标为预发布。重复运行会更新对应版本的附件。

正式签名可在仓库 Actions secrets 配置以下四项。工作流仅在临时目录解码密钥并在结束后清理。

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 发布 keystore 文件的 Base64 内容 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | 发布密钥别名 |
| `ANDROID_KEY_PASSWORD` | 发布密钥密码 |

四项齐备时生成签名包。未配置时生成未签名构建产物，并在 Release 安装说明中明确标注。后续版本应沿用相同发布密钥，以支持覆盖升级。

## 轻量实现

阅读使用 Android 系统 PDF 渲染器，减少随包携带的原生库。位图采用有上限的缓存，勾选分割页面不会触发重复渲染。界面切换与工具面板使用短过渡动画，安装包启用代码和资源压缩，并按架构拆分。

OCR 保留内置中文模型，可离线识别，这部分仍占用安装包体积。图标包含多密度、自适应和 Android 13 单色资源。设计采用深蓝背景、白色折角文档、蓝色分割层和珊瑚色扫描框，通过内置图片生成工具生成后压缩接入。

## 当前边界

- OCR 支持文字校对及 TXT 导出。扫描文字原位替换、可搜索 PDF 和版式重建尚未实现。
- 新增文字通过透明图像叠加保存，无法作为 PDF 文本搜索或选择。阅读器显示来源 PDF，叠加内容需保存后打开结果查看。
- 复制页共享来源页的内容编辑，每个编辑页面的分割方案独立。
- 编辑会话保存在内存中。退出或切换文档时会检查未保存修改，导出后可直接打开结果。进程终止前仍需保存。
- PDF 加密密码输入、格式转换及 AI 文档总结问答尚未接入主界面。
- 当前面向 Android。迁移至 iOS 需要替换平台界面、PDF 与 OCR 组件，并配置 Apple 构建及签名。

自动构建覆盖编译和分割几何测试，阅读手势、不同文件提供程序及 OCR 准确度仍需真机验证。
