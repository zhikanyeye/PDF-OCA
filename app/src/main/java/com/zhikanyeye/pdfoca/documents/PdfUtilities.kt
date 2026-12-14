package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.zhikanyeye.pdfoca.pdf.PdfRendererService
import com.zhikanyeye.pdfoca.pdf.parsePageRanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID

suspend fun exportLongImage(context: Context, source: Uri, range: String, width: Int, output: File): Int = withContext(Dispatchers.IO) {
    val renderer = PdfRendererService(context)
    val staged = mutableListOf<File>()
    try {
        val pages = parsePageRanges(range, renderer.pageCount(source))
        val heights = mutableListOf<Int>()
        var totalHeight = 0L
        // Stage one page at a time; the renderer cache does not retain full-resolution pages.
        pages.forEach { page ->
            ensureActive()
            val bitmap = renderer.renderPage(source, page, width * 2)
            val height = (bitmap.height.toLong() * width / bitmap.width).toInt().coerceAtLeast(1)
            totalHeight += height
            require(totalHeight <= 30000 && totalHeight * width <= 16_000_000) { "长图过大，请减少页数或降低宽度（最多 1600 万像素）" }
            val file = File.createTempFile("long-page-", ".png", context.cacheDir)
            staged += file; heights += height
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        val long = Bitmap.createBitmap(width, totalHeight.toInt(), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(long); canvas.drawColor(Color.WHITE)
            var y = 0
            staged.forEachIndexed { index, file ->
                ensureActive()
                val bitmap = requireNotNull(android.graphics.BitmapFactory.decodeFile(file.absolutePath))
                try { canvas.drawBitmap(bitmap, null, android.graphics.Rect(0, y, width, y + heights[index]), null) } finally { bitmap.recycle() }
                y += heights[index]
            }
            output.outputStream().use { check(long.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { long.recycle() }
        pages.size
    } finally { renderer.close(); staged.forEach { it.delete() } }
}

fun compressPdf(context: Context, source: Uri, output: File, maxSide: Int, quality: Float) {
    context.contentResolver.openInputStream(source).use { input ->
        PDDocument.load(requireNotNull(input)).use { doc ->
            require(!doc.isEncrypted) { "请先用所有者密码解密 PDF" }
            val visited = Collections.newSetFromMap(IdentityHashMap<com.tom_roush.pdfbox.cos.COSStream, Boolean>())
            val seenImages = Collections.newSetFromMap(IdentityHashMap<com.tom_roush.pdfbox.cos.COSStream, Boolean>())
            val replacements = IdentityHashMap<com.tom_roush.pdfbox.cos.COSStream, PDImageXObject>()
            fun compressResources(resources: PDResources?) {
                if (resources == null) return
                for (name in resources.xObjectNames.toList()) {
                    when (val obj = resources.getXObject(name)) {
                        is PDImageXObject -> {
                            val cached = replacements[obj.cosObject]
                            if (cached != null) { resources.put(name, cached); continue }
                            if (obj.isStencil || !seenImages.add(obj.cosObject) || obj.width.toLong() * obj.height > 40_000_000) continue
                            val original = obj.image ?: continue
                            var scaled: Bitmap? = null
                            try {
                                val scale = minOf(1f, maxSide.toFloat() / maxOf(original.width, original.height))
                                scaled = if (scale < 1f) Bitmap.createScaledBitmap(original, (original.width * scale).toInt().coerceAtLeast(1), (original.height * scale).toInt().coerceAtLeast(1), true) else original
                                val replacement = if (scaled.hasAlpha()) LosslessFactory.createFromImage(doc, scaled) else JPEGFactory.createFromImage(doc, scaled, quality)
                                if (replacement.cosObject.length < obj.cosObject.length) {
                                    resources.put(name, replacement); replacements[obj.cosObject] = replacement
                                }
                            } finally { if (scaled !== original) scaled?.recycle(); original.recycle() }
                        }
                        is PDFormXObject -> if (visited.add(obj.cosObject)) compressResources(obj.resources)
                    }
                }
            }
            doc.pages.forEach { compressResources(it.resources) }
            doc.save(output)
        }
    }
}

data class PdfPermissions(val print: Boolean = true, val copy: Boolean = true, val edit: Boolean = true) {
    val isRestricted: Boolean get() = !print || !copy || !edit
}

internal enum class PdfUnlockStatus { UNENCRYPTED, OPENS_WITHOUT_PASSWORD, PASSWORD_REQUIRED }

internal fun inspectPdfProtection(context: Context, source: Uri): PdfUnlockStatus =
    try {
        context.contentResolver.openInputStream(source).use { input ->
            PDDocument.load(requireNotNull(input) { "无法打开 PDF" }).use { doc ->
                if (doc.isEncrypted) PdfUnlockStatus.OPENS_WITHOUT_PASSWORD else PdfUnlockStatus.UNENCRYPTED
            }
        }
    } catch (_: InvalidPasswordException) {
        PdfUnlockStatus.PASSWORD_REQUIRED
    }

fun protectPdf(context: Context, source: Uri, output: File, password: String, remove: Boolean,
    ownerPassword: String = password, permissions: PdfPermissions = PdfPermissions()) {
    if (!remove) {
        require(ownerPassword.isNotBlank()) { "请输入所有者密码" }
        if (permissions.isRestricted) require(password != ownerPassword) { "打开密码和所有者密码必须不同" }
    }
    context.contentResolver.openInputStream(source).use { input ->
        PDDocument.load(requireNotNull(input), if (remove) password else "").use { doc ->
            if (remove) {
                require(doc.isEncrypted) { "该文档没有加密" }
                val access = doc.currentAccessPermission
                // PDFBox's owner predicate also matches a user granted every permission.
                // An empty password must actually open the file before this branch is reached.
                if (password.isNotEmpty()) {
                    require(!access.isReadOnly && access.isOwnerPermission) { "需要文档所有者密码才能移除保护" }
                }
                doc.isAllSecurityToBeRemoved = true
            } else {
                require(!doc.isEncrypted) { "请先用所有者密码解除原有保护" }
                val access = AccessPermission().apply {
                    setCanPrint(permissions.print)
                    setCanPrintFaithful(permissions.print)
                    setCanExtractContent(permissions.copy)
                    setCanModify(permissions.edit)
                    setCanModifyAnnotations(permissions.edit)
                    setCanFillInForm(permissions.edit)
                    setCanAssembleDocument(permissions.edit)
                }
                val policy = StandardProtectionPolicy(ownerPassword, password, access).apply {
                    encryptionKeyLength = 256
                    isPreferAES = true
                }
                doc.protect(policy)
            }
            doc.save(output)
        }
    }
}
