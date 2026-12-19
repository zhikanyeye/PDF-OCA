package com.zhikanyeye.pdfoca.pdf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Start with the current text selected. A tap still places the caret for small corrections. */
@Composable
internal fun ReplacementPanel(original: String, current: String, onChange: (String) -> Unit,
    onCancel: () -> Unit, onCommit: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var field by remember { mutableStateOf(TextFieldValue(current, TextRange(0, current.length))) }
    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
    fun commit() {
        if (field.text.isBlank()) return
        keyboard?.hide()
        onCommit(field.text)
    }
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("原文　$original", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(field, { value ->
                field = value
                onChange(value.text)
            }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                label = { Text("替换为") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { keyboard?.hide(); onCancel() }) { Text("取消") }
                TextButton(onClick = { keyboard?.hide(); onCommit("") },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除文字") }
                Button(onClick = ::commit, enabled = field.text.isNotBlank()) { Text("替换文字") }
            }
        }
    }
}
