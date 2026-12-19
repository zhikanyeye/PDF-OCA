package com.zhikanyeye.pdfoca.pdf

/**
 * Persistent content-level edits. Coordinates are normalized to the page's
 * visible crop box, with (0,0) at the top-left.
 */
sealed interface PdfContentEdit {
    val pageSourceIndex: Int
    val pageId: Long? get() = null
}

data class PdfTextEdit(
    override val pageSourceIndex: Int,
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float = .4f,
    val fontSize: Float = 16f,
    val colorArgb: Int = 0xFF202124.toInt(),
    val fontFamily: String = "sans-serif",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val alignment: String = "left",
    override val pageId: Long? = null
) : PdfContentEdit

data class PdfImageEdit(
    override val pageSourceIndex: Int,
    val bytes: ByteArray,
    val x: Float,
    val y: Float,
    val width: Float = .3f,
    val height: Float = .2f,
    val opacity: Float = 1f,
    override val pageId: Long? = null
) : PdfContentEdit

data class PdfWatermarkEdit(
    override val pageSourceIndex: Int,
    val text: String,
    val fontSize: Float = 28f,
    val colorArgb: Int = 0x66333333,
    val rotation: Float = -35f,
    val opacity: Float = .3f,
    override val pageId: Long? = null,
    val tiled: Boolean = false,
    val position: String = "center",
    val image: ByteArray? = null,
    val imageWidth: Float = .35f
) : PdfContentEdit

data class PdfAnnotationEdit(
    override val pageSourceIndex: Int,
    val rect: CropRect,
    val colorArgb: Int = 0x66FFF176,
    val opacity: Float = .45f,
    override val pageId: Long? = null,
    val kind: MarkupKind = MarkupKind.HIGHLIGHT
) : PdfContentEdit

data class PdfNativeTextEdit(
    override val pageSourceIndex: Int,
    override val pageId: Long,
    val tokenIndex: Int,
    val text: String
) : PdfContentEdit

/** Removes only the selected original drawing instruction or watermark annotation. */
data class PdfObjectRemovalEdit(
    override val pageSourceIndex: Int,
    override val pageId: Long,
    val objectIndex: Int,
    val kind: String,
    val signature: String
) : PdfContentEdit


data class PdfImageReplacement(
    override val pageSourceIndex: Int,
    override val pageId: Long,
    val objectIndex: Int,
    val resourceName: String,
    val bytes: ByteArray
) : PdfContentEdit

data class ScanTextPlacement(val rect: CropRect, val text: String, val color: Int = 0xFF202124.toInt())

data class ScanImagePlacement(val rect: CropRect, val bytes: ByteArray)

/** Rebuilt scan background with the edited pixels removed and separate PDF objects above it. */
data class PdfScanEdit(
    override val pageSourceIndex: Int,
    override val pageId: Long,
    val background: ByteArray,
    val lines: List<ScanTextPlacement>,
    val pictures: List<ScanImagePlacement>,
    val recognized: List<ScanTextPlacement> = emptyList(),
    val searchable: List<ScanTextPlacement> = emptyList(),
    val sourceRotation: Int = 0
) : PdfContentEdit
