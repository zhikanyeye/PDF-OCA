package com.zhikanyeye.pdfoca.pdf

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhikanyeye.pdfoca.ocr.OcrWorkspace

@Composable
fun OcrEditorDialog(uri: Uri, pages: List<PageEdit>, renderer: PdfRendererService, onOpenPdf: (Uri) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false)) {
        OcrWorkspace(renderer, initialUri = uri, initialPages = pages, onOpenPdf = onOpenPdf, onBack = onDismiss)
    }
}
