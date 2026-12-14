package com.zhikanyeye.pdfoca

import android.animation.ObjectAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.zhikanyeye.pdfoca.home.PdfOcaHome
import com.zhikanyeye.pdfoca.pdf.*
import com.zhikanyeye.pdfoca.ocr.OcrWorkspace
import com.zhikanyeye.pdfoca.documents.*
import com.zhikanyeye.pdfoca.ui.*
import com.zhikanyeye.pdfoca.ai.AiWorkspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var renderer: PdfRendererService

    override fun onCreate(state: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(state)
        splash.setOnExitAnimationListener { provider ->
            ObjectAnimator.ofFloat(provider.view, View.ALPHA, 1f, 0f).apply {
                duration = 180
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) { provider.remove() }
                })
                start()
            }
        }
        renderer = PdfRendererService(this)
        val engine = PdfPageEngine(this)
        val recents = RecentDocumentStore(applicationContext)
        setContent {
            DocumentTheme {
                val scope = rememberCoroutineScope()
                val stateHolder = rememberSaveableStateHolder()
                var update by remember { mutableStateOf<AppUpdate?>(null) }
                LaunchedEffect(Unit) { update = runCatching { latestAppUpdate() }.getOrNull() }
                update?.let { UpdateDialog(it) { update = null } }
                var aiReturnRoute by rememberSaveable { mutableStateOf("home") }
                var route by rememberSaveable { mutableStateOf("home") }
                var uriString by rememberSaveable { mutableStateOf<String?>(null) }
                var editorTool by rememberSaveable { mutableStateOf("read") }
                var readerStartPage by rememberSaveable { mutableIntStateOf(0) }
                fun openPdf(uri: android.net.Uri, tool: String, page: Int = 0) {
                    readerStartPage = page
                    uriString = uri.toString()
                    editorTool = tool
                    route = "reader"
                    scope.launch { withContext(Dispatchers.IO) { recents.remember(uri) } }
                }
                BackHandler(enabled = route != "home" && route != "reader") { route = "home" }
                Surface(Modifier.fillMaxSize()) {
                    Crossfade(route, animationSpec = tween(180), label = "document-navigation") { page ->
                        when (page) {
                            "reader" -> PdfEditorScreen(renderer, engine, uriString?.let(android.net.Uri::parse), editorTool, onBack = { route = "home" }, initialPage = readerStartPage)
                            "ocr", "image-ocr", "extract-text" -> OcrWorkspace(renderer, imageMode = page == "image-ocr", extractOnly = page == "extract-text", onOpenPdf = { openPdf(it, "read") }, onBack = { route = "home" })
                            "merge", "images-to-pdf", "pdf-to-images", "extract-pages" -> DocumentTaskWorkspace(page, engine, renderer,
                                onBack = { route = "home" }, onOpenPdf = { openPdf(it, "read") })
                            "long-image", "compress", "lock", "unlock", "paper" -> PdfUtilityWorkspace(page, onBack = { route = "home" })
                            "batch" -> PdfBatchWorkspace(engine) { route = "home" }
                            "compare" -> PdfCompareWorkspace { route = "home" }
                            "form" -> PdfFormWorkspace({ route = "home" }, { openPdf(it, "read") })
                            "bookmarks" -> PdfBookmarkWorkspace({ route = "home" }, { uri, index -> openPdf(uri, "read", index) })
                            "settings" -> SettingsScreen(onBack = { route = "home" }, onAiSettings = { aiReturnRoute = "settings"; route = "ai" })
                            "ai" -> AiWorkspace(onBack = { route = aiReturnRoute })
                            else -> stateHolder.SaveableStateProvider("home") {
                                PdfOcaHome(onOpenPdf = { uri, tool -> openPdf(uri, tool) }, onOpenModule = { aiReturnRoute = "home"; route = it }, onSettings = { route = "settings" })
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        renderer.close()
        super.onDestroy()
    }
}
