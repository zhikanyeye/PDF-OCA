@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.zhikanyeye.pdfoca.documents

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun PdfFormWorkspace(onBack: () -> Unit, onOpenPdf: (Uri) -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Uri?>(null) }
    var fields by remember { mutableStateOf<List<FormInput>>(emptyList()) }
    var values by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Uri?>(null) }

    BackHandler { if (!busy) onBack() }
    fun load(uri: Uri) {
        scope.launch {
            busy = true
            message = null
            saved = null
            source = null
            fields = emptyList()
            values = emptyMap()
            try {
                val found = withContext(Dispatchers.IO) { readPdfForm(context, uri) }
                require(found.isNotEmpty()) { "没有支持的可写表单字段" }
                source = uri
                fields = found
                values = found.associate { it.id to it.value }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { message = e.message ?: "无法读取表单" }
            finally { busy = false }
        }
    }
    LaunchedEffect(initialUri) { initialUri?.let(::load) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::load) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val original = source
        if (uri != null && original != null) scope.launch {
            busy = true; message = null
            try {
                require(uri != original) { "请另存为新文件" }
                val changes = fields.filter { values[it.id] != it.value }.associate { it.id to values[it.id].orEmpty() }
                withContext(Dispatchers.IO) {
                    val staging = File.createTempFile("pdf-form-", ".pdf", context.cacheDir)
                    try {
                        fillPdfForm(context, original, changes, staging)
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                            staging.inputStream().use { it.copyTo(out) }
                        }
                    } finally { staging.delete() }
                }
                saved = uri
                message = "已保存，表单字段仍可编辑"
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { message = e.message ?: "表单保存失败" }
            finally { busy = false }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("填写 PDF 表单") }, navigationIcon = {
            IconButton(onBack, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        }, actions = {
            TextButton(enabled = !busy, onClick = { open.launch(arrayOf("application/pdf")) }) { Text("打开 PDF") }
        })
    }, bottomBar = {
        if (source != null) Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            saved?.let { uri -> OutlinedButton(onClick = { onOpenPdf(uri) }, enabled = !busy) { Text("打开结果") } }
            Button(enabled = !busy && fields.any { values[it.id] != it.value }, modifier = Modifier.weight(1f),
                onClick = { save.launch("PDF-OCA-form.pdf") }) { Text("另存表单") }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            message?.let { text -> item { Text(text, color = MaterialTheme.colorScheme.primary) } }
            if (fields.isEmpty() && !busy) item {
                Text("打开含交互表单的 PDF，可填写文本框、复选框和选项。", style = MaterialTheme.typography.bodyMedium)
            }
            items(fields, key = { it.id }) { field ->
                val value = values[field.id].orEmpty()
                val label = field.label + if (field.required) "（必填）" else ""
                fun update(text: String) { values = values + (field.id to text); saved = null }
                when (field.kind) {
                    FormKind.TEXT -> OutlinedTextField(value, ::update, Modifier.fillMaxWidth(), enabled = !busy, label = { Text(label) }, maxLines = 4)
                    FormKind.CHECK -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(value == "true", { update(it.toString()) }, enabled = !busy); Text(label)
                    }
                    FormKind.CHOICE -> {
                        var expanded by remember { mutableStateOf(false) }
                        Column {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            OutlinedButton(enabled = !busy && field.options.isNotEmpty(), onClick = { expanded = true }) {
                                Text(field.options.firstOrNull { it.value == value }?.label ?: value.ifBlank { "选择选项" })
                            }
                            DropdownMenu(expanded, { expanded = false }) {
                                field.options.forEach { option ->
                                    DropdownMenuItem(text = { Text(option.label) }, onClick = { update(option.value); expanded = false })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
