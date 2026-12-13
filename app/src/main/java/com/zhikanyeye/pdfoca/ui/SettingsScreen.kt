@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onAiSettings: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("app-settings", 0) }
    val scope = rememberCoroutineScope()
    var projectLinkError by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    if (showModels) com.zhikanyeye.pdfoca.ocr.OcrModelsDialog { showModels = false }
    var checking by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }
    update?.let { UpdateDialog(it) { update = null } }
    updateMessage?.let { message -> AlertDialog(onDismissRequest = { updateMessage = null }, title = { Text("检查更新") },
        text = { Text(message) }, confirmButton = { TextButton(onClick = { updateMessage = null }) { Text("知道了") } }) }
    var detailed by remember { mutableStateOf(preferences.getBoolean("detailed-ocr", true)) }
    BackHandler(onBack = onBack)
    Scaffold(containerColor = Paper, topBar = { TopAppBar(title = { Text("设置") }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "返回") }
    }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Text("识别偏好", style = MaterialTheme.typography.titleLarge)
            Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(8.dp)) {
                    ListItem(headlineContent = { Text("默认精细识别") }, supportingContent = { Text("使用更高清的页面输入，适合小字与复杂排版") },
                        trailingContent = { Switch(detailed, { detailed = it; preferences.edit().putBoolean("detailed-ocr", it).apply() }) })
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    TextButton(onClick = { showModels = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Memory, null)
                        Text("管理 Tiny / Small / Medium 模型", Modifier.padding(start = 8.dp))
                    }
                }
            }
            Text("文档与隐私", style = MaterialTheme.typography.titleLarge)
            Surface(shape = MaterialTheme.shapes.large) {
                ListItem(headlineContent = { Text("文档在设备上处理") }, supportingContent = { Text("阅读、OCR 与页面整理无需上传文件。AI 功能仅在主动发送时连接配置的服务。") },
                    leadingContent = { Icon(Icons.Outlined.PrivacyTip, null, tint = Sage) })
            }
            OutlinedButton(onClick = onAiSettings, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null); Text("AI 助手与服务配置", Modifier.padding(start = 10.dp))
            }
            OutlinedButton(enabled = !checking, onClick = {
                scope.launch {
                    checking = true
                    try {
                        update = latestAppUpdate()
                        if (update == null) updateMessage = "当前已是最新版本"
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) { updateMessage = e.message ?: "检查更新失败，请稍后重试"
                    } finally { checking = false }
                }
            }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Icon(Icons.Outlined.SystemUpdate, null)
                Text(if (checking) "正在检查更新" else "检查更新", Modifier.padding(start = 10.dp))
            }
            Text("关于 PDF-OCA", style = MaterialTheme.typography.titleLarge)
            Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val projectUrl = "https://github.com/zhikanyeye/PDF-OCA"
                    Text("PDF-OCA ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Text("作者：zhikanyeye", style = MaterialTheme.typography.bodyMedium)
                    Text(projectUrl, color = MutedInk, style = MaterialTheme.typography.bodySmall)
                    Text("如果 PDF-OCA 对你有帮助，欢迎给项目点个 Star。", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(projectUrl))) }
                        catch (_: ActivityNotFoundException) { projectLinkError = true }
                    }) {
                        Icon(Icons.Outlined.StarOutline, null)
                        Text("去 GitHub 点 Star", Modifier.padding(start = 8.dp))
                    }
                    if (projectLinkError) Text("无法打开链接，可在浏览器中访问上方地址。",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Text("AGPL-3.0-only · 第三方组件保留原始许可", color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
