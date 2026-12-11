@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.ai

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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zhikanyeye.pdfoca.ui.*
import kotlinx.coroutines.*

@Composable
fun AiWorkspace(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var store by remember { mutableStateOf<AiSettingsStore?>(null) }
    var baseUrl by remember { mutableStateOf("https://api.openai.com/v1") }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("gpt-4.1-mini") }
    var text by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            val loadedStore = withContext(Dispatchers.IO) { AiSettingsStore(context) }
            store = loadedStore
            val loaded = withContext(Dispatchers.IO) { loadedStore.load() }
            if (loaded.apiKey.isNotBlank()) { baseUrl = loaded.baseUrl; key = loaded.apiKey; model = loaded.model; configured = true }
        } catch (e: Exception) { error = "服务设置读取失败：${e.message}" }
    }
    BackHandler(onBack = onBack)
    Scaffold(containerColor = Paper, topBar = { TopAppBar(title = { Text("AI 助手") }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "返回") }
    }, actions = { IconButton(onClick = { configured = !configured }) { Icon(Icons.Outlined.Settings, "服务配置") } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!configured) {
                Text("连接你的 AI 服务", style = MaterialTheme.typography.headlineMedium)
                Text("API 密钥加密保存在设备中", color = MutedInk)
                OutlinedTextField(baseUrl, { baseUrl = it }, modifier = Modifier.fillMaxWidth(), label = { Text("API 地址") }, singleLine = true)
                OutlinedTextField(key, { key = it }, modifier = Modifier.fillMaxWidth(), label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                OutlinedTextField(model, { model = it }, modifier = Modifier.fillMaxWidth(), label = { Text("模型名称") }, singleLine = true)
                Button(enabled = store != null && key.isNotBlank() && baseUrl.startsWith("https://") && model.isNotBlank(), onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { store?.save(AiSettingsStore.Settings(baseUrl.trim(), key.trim(), model.trim())) }
                        configured = true
                    }
                }) { Text("保存配置") }
            } else {
                Text("整理文档中的想法", style = MaterialTheme.typography.headlineMedium)
                Text("粘贴文字并提出问题。发送后，输入内容会传给你配置的 API 服务。", color = MutedInk)
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp), label = { Text("文字或问题") }, enabled = !busy)
                Button(enabled = !busy && text.isNotBlank(), onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        try {
                            val result = OpenAiCompatibleClient(baseUrl.trim(), key.trim()).chat(model.trim(), ChatRequest(listOf(AiMessage("user", text))))
                            if (result.isSuccess) answer = result.value!!.content else error = result.error
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { error = e.message
                        } finally { busy = false }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "正在处理" else "发送到 AI 服务") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (answer.isNotBlank()) Surface(shape = MaterialTheme.shapes.large) { Text(answer, Modifier.padding(20.dp)) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
