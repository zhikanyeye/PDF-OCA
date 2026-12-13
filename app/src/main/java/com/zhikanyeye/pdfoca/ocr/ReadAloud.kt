package com.zhikanyeye.pdfoca.ocr

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun ReadAloud(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var ready by remember { mutableStateOf<Boolean?>(null) }
    var speaking by remember { mutableStateOf(false) }
    var rate by remember { mutableFloatStateOf(1f) }
    var message by remember { mutableStateOf<String?>(null) }
    var chinese by remember { mutableStateOf(text.any { it in '\u3400'..'\u9fff' }) }
    val jobId = remember { java.util.UUID.randomUUID().toString() }
    DisposableEffect(context) {
        var disposed = false
        val speech = TextToSpeech(context.applicationContext) { status ->
            scope.launch { if (!disposed) ready = status == TextToSpeech.SUCCESS }
        }
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) {
                if (utteranceId == jobId) scope.launch { speaking = false }
            }
            @Deprecated("Required for legacy Android speech engines")
            override fun onError(utteranceId: String) {
                scope.launch { speaking = false; message = "朗读失败，检查系统语音设置" }
            }
        })
        engine = speech
        onDispose { disposed = true; speech.stop(); speech.shutdown() }
    }

    fun start() {
        val speech = engine ?: return
        val locale = if (chinese) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH
        val voice = speech.voices.orEmpty().firstOrNull { it.locale.language == locale.language && !it.isNetworkConnectionRequired }
        if (voice == null) {
            message = "没有该语言的离线语音。请在 Android 系统设置中下载语音数据。"
            return
        }
        speech.stop()
        if (speech.setVoice(voice) == TextToSpeech.ERROR || speech.setSpeechRate(rate) == TextToSpeech.ERROR) {
            message = "无法设置系统语音"
            return
        }
        val limit = minOf(TextToSpeech.getMaxSpeechInputLength(), 1800)
        val chunks = buildList {
            var start = 0
            while (start < text.length) {
                var end = minOf(start + limit, text.length)
                if (end < text.length) {
                    val boundary = text.lastIndexOfAny(charArrayOf('\n', '。', '.', ' '), end - 1)
                    if (boundary >= start + limit / 2) end = boundary + 1
                    else if (Character.isHighSurrogate(text[end - 1])) end--
                }
                add(text.substring(start, end))
                start = end
            }
        }
        message = null
        speaking = true
        for ((index, chunk) in chunks.withIndex()) {
            val id = if (index == chunks.lastIndex) jobId else "$jobId-$index"
            if (speech.speak(chunk, TextToSpeech.QUEUE_ADD, null, id) == TextToSpeech.ERROR) {
                speech.stop(); speaking = false; message = "系统语音未能启动"; return
            }
        }
    }

    AlertDialog(onDismissRequest = onDismiss, title = { Text("朗读文字") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(chinese, { chinese = true }, label = { Text("中文") }, enabled = !speaking)
                FilterChip(!chinese, { chinese = false }, label = { Text("English") }, enabled = !speaking)
            }
            Text("语速 ${"%.1f".format(rate)} 倍")
            Slider(rate, { rate = it }, enabled = !speaking, valueRange = .5f..2f, steps = 14)
            if (ready == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (ready == false) Text("无法初始化 Android 系统语音")
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(enabled = ready == true, onClick = {
            if (speaking) { engine?.stop(); speaking = false } else start()
        }) { Text(if (speaking) "停止" else "播放") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
