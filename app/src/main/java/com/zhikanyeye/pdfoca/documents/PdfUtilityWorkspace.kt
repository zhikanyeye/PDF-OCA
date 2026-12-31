@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.documents

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.*

@Composable
fun PdfUtilityWorkspace(kind: String, initialUri: Uri? = null, initialName: String? = null,
    onOpenPdf: ((Uri) -> Unit)? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val longImage = kind == "long-image"
    val compress = kind == "compress"
    val resize = kind == "paper"
    val remove = kind == "unlock"
    val title = when (kind) { "long-image" -> "PDF 转长图"; "compress" -> "压缩 PDF"; "unlock" -> "解除 PDF 保护"; "paper" -> "纸张尺寸与裁白边"; else -> "设置 PDF 密码" }
    var source by remember(initialUri) { mutableStateOf(initialUri) }
    var name by remember { mutableStateOf(initialName ?: "选择 PDF 文件") }
    var result by remember { mutableStateOf<Uri?>(null) }
    var range by remember { mutableStateOf("") }
    var width by remember { mutableIntStateOf(1080) }
    var level by remember { mutableIntStateOf(1) }
    var paper by remember { mutableStateOf<PaperSize?>(PaperSize.A4) }
    var trim by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var ownerPassword by remember { mutableStateOf("") }
    var permissions by remember { mutableStateOf(PdfPermissions()) }
    val canSetPassword = password == confirmation && (ownerPassword.isNotBlank() || password.isNotBlank()) &&
        (!permissions.isRestricted || ownerPassword.isNotBlank() && ownerPassword != password)
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var protection by remember(source) { mutableStateOf<PdfUnlockStatus?>(null) }
    LaunchedEffect(source, remove) {
        val input = source ?: return@LaunchedEffect
        if (!remove) return@LaunchedEffect
        password = ""
        try {
            protection = withContext(Dispatchers.IO) { inspectPdfProtection(context, input) }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { message = e.message ?: "无法检查 PDF 保护状态" }
    }
    val canUnlock = protection == PdfUnlockStatus.OPENS_WITHOUT_PASSWORD ||
        protection == PdfUnlockStatus.PASSWORD_REQUIRED && password.isNotEmpty()
    BackHandler { if (!busy) onBack() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri; message = null; result = null
            scope.launch { name = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else "PDF 文件" } }.getOrNull() ?: "PDF 文件"
            } }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(if (longImage) "image/png" else "application/pdf")) { output ->
        val input = source
        if (output != null && input != null) scope.launch {
            busy = true; message = null; result = null
            try {
                message = writeDocumentCopy(context, listOf(input), output) { staging ->
                    val detail = when {
                        longImage -> "已合成长图，共 ${exportLongImage(context, input, range, width, staging)} 页"
                        resize -> {
                            val changed = exportPaperSize(context, input, staging, range, paper, trim)
                            "已处理 $changed 页"
                        }
                        compress -> {
                            compressPdf(context, input, staging, listOf(2400, 1600, 1024)[level], listOf(.9f, .75f, .55f)[level])
                            val oldSize = context.contentResolver.openAssetFileDescriptor(input, "r")?.use { it.length } ?: -1
                            if (oldSize > 0 && staging.length() >= oldSize) {
                                context.contentResolver.openInputStream(input).use { src -> requireNotNull(src).use { stream -> staging.outputStream().use { stream.copyTo(it) } } }
                                "原文件已较小，保留原文件内容"
                            } else "压缩完成，文字和矢量内容保留"
                        }
                        else -> {
                            protectPdf(context, input, staging, password, remove, ownerPassword.ifBlank { password }, permissions)
                            if (remove) "密码保护已移除" else "文档保护已设置，请妥善保管所有者密码"
                        }
                    }
                    "$detail · 已保存 ${"%.2f".format(staging.length() / 1048576.0)} MB"
                }
                if (compress || resize || remove) result = output
            } catch (e: CancellationException) { throw e
            } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { message = "密码不正确，或文档需要先解密"
            } catch (e: Exception) { message = e.message ?: "处理失败，请重试"
            } finally { busy = false }
        }
    }
    Scaffold(containerColor = Paper, topBar = { TopAppBar(title = { Text(title) }, navigationIcon = {
        IconButton(enabled = !busy, onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "返回") }
    }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)) }, bottomBar = {
        Surface(color = androidx.compose.ui.graphics.Color.White) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp)) {
                if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在处理，请稍候…") }
                val saved = result
                if (saved != null && onOpenPdf != null) {
                    OutlinedButton(enabled = !busy, onClick = { onOpenPdf(saved) },
                        modifier = Modifier.fillMaxWidth()) { Text("打开结果") }
                }
                Button(enabled = !busy && (source == null || longImage || compress || (resize && (paper != null || trim)) || !resize && (if (remove) canUnlock else canSetPassword)), modifier = Modifier.fillMaxWidth(), onClick = {
                    if (source == null) picker.launch(arrayOf("application/pdf"))
                    else save.launch(name.substringBeforeLast('.') + when { longImage -> "-long.png"; compress -> "-compressed.pdf"; resize -> "-paper.pdf"; remove -> "-unlocked.pdf"; else -> "-protected.pdf" })
                }, contentPadding = PaddingValues(16.dp)) { Text(if (source == null) "选择文件" else if (remove) "另存无保护副本" else "处理并保存") }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(when { longImage -> "把多页文档连成一张图"; compress -> "为传输和分享减轻体积"; resize -> "统一页面尺寸"; remove -> "导出无保护副本"; else -> "让文档凭密码打开" }, style = MaterialTheme.typography.headlineMedium)
            OutlinedCard(onClick = { if (!busy) picker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                ListItem(headlineContent = { Text(name) }, supportingContent = { Text("点击选择或更换 PDF") }, leadingContent = { Icon(Icons.Outlined.PictureAsPdf, null, tint = Coral) })
            }
            when {
                longImage -> {
                    OutlinedTextField(range, { range = it }, enabled = !busy, label = { Text("页码范围") }, supportingText = { Text("留空为全部，例如 1-3,5。超长文档请分段导出。") }, modifier = Modifier.fillMaxWidth())
                    Text("长图宽度")
                    Row { listOf(720, 1080, 1440).forEach { pixels -> TextButton(enabled = !busy, onClick = { width = pixels }) { Text(if (width == pixels) "✓ $pixels" else "$pixels") } } }
                }
                resize -> {
                    OutlinedTextField(range, { range = it }, enabled = !busy, label = { Text("作用页码") },
                        supportingText = { Text("留空为全部，例如 1-3,5") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (listOf(null) + PaperSize.entries).forEach { size ->
                            FilterChip(paper == size, { paper = size }, label = { Text(size?.label ?: "原尺寸") }, enabled = !busy)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("自动裁白边", Modifier.weight(1f))
                        Switch(trim, { trim = it }, enabled = !busy)
                    }
                    Text("保留页面方向，等比适配纸张。含标注或表单的页面跳过裁白边。", color = MutedInk)
                }
                compress -> {
                    Text("压缩档位")
                    listOf("轻度 · 尽量保留图片细节", "均衡 · 适合分享与存档", "强力 · 图片清晰度降低较多").forEachIndexed { index, label ->
                        Row { RadioButton(level == index, { level = index }, enabled = !busy); Text(label, Modifier.padding(top = 12.dp)) }
                    }
                    Text("优化嵌入图片，保留原文字和矢量内容。以图片为主的文档通常更适合压缩。", color = MutedInk)
                }
                else -> {
                    if (remove) {
                        when (protection) {
                            PdfUnlockStatus.OPENS_WITHOUT_PASSWORD -> Text("此 PDF 可直接打开。可以另存一份无打印、复制或编辑限制的副本。")
                            PdfUnlockStatus.UNENCRYPTED -> Text("此 PDF 未加密，无需解除保护。")
                            PdfUnlockStatus.PASSWORD_REQUIRED -> {
                                Text("此 PDF 打开时需要密码。请输入所有者密码后另存副本。")
                                OutlinedTextField(password, { password = it }, enabled = !busy,
                                    label = { Text("所有者密码") }, visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                            }
                            null -> if (source != null && message == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    } else {
                        OutlinedTextField(password, { password = it }, enabled = !busy, label = { Text("打开密码（可留空）") },
                            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(confirmation, { confirmation = it }, enabled = !busy, label = { Text("再次输入密码") },
                            visualTransformation = PasswordVisualTransformation(), isError = confirmation.isNotEmpty() && confirmation != password,
                            modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(ownerPassword, { ownerPassword = it }, enabled = !busy,
                            label = { Text("所有者密码") }, supportingText = { Text("限制权限时须设置，且必须与打开密码不同。") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                        listOf("允许打印" to permissions.print, "允许复制" to permissions.copy, "允许编辑" to permissions.edit)
                            .forEachIndexed { index, (label, value) ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(label, Modifier.weight(1f))
                                    Switch(value, { checked -> permissions = when (index) {
                                        0 -> permissions.copy(print = checked)
                                        1 -> permissions.copy(copy = checked)
                                        else -> permissions.copy(edit = checked)
                                    } }, enabled = !busy)
                                }
                            }
                        Text("使用 AES-256。打开密码留空时可直接阅读，限制由阅读器执行。", color = MutedInk)
                    }
                }
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
