package com.zhikanyeye.pdfoca.pdf

import android.content.Context
import com.tom_roush.fontbox.ttf.TTFParser
import com.tom_roush.fontbox.ttf.TTFSubsetter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.BitSet
import java.util.zip.GZIPInputStream

/**
 * Both bundled fonts have ~50k glyphs. FontBox expands their full cmaps and widths
 * into boxed maps even when only a single line is edited. Select the needed codes
 * before loading the font, then let FontBox handle composites and valid TTF output.
 * Never use this private asset reader for user-supplied fonts.
 */
internal fun documentFont(context: Context, document: PDDocument, text: Sequence<String>,
                          invisible: Boolean = false): PDType0Font {
    val codes = BitSet(65536)
    codes.set(32) // replacement for unsupported OCR characters
    text.forEach { line -> line.codePoints().forEach { code ->
        if (code <= 0xffff || !invisible) codes.set(code)
    } }
    fun asset(): java.io.InputStream {
        if (!invisible) return context.assets.open("fonts/scan-edit.ttf")
        // Android packaging may already have expanded the gzipped asset.
        return try { context.assets.open("fonts/ocr-text.ttf") }
        catch (_: java.io.FileNotFoundException) {
            GZIPInputStream(context.assets.open("fonts/ocr-text.ttf.gz"))
        }
    }

    // FontBox's intermediate format 4 cmap has 16-bit lengths and BMP codes only.
    if (codes.length() > 65536 || codes.cardinality() > 8000)
        return asset().use { PDType0Font.load(document, it, true) }

    val file = File.createTempFile("pdfoca-font-", ".ttf", context.cacheDir)
    try {
        asset().use { source -> file.outputStream().use { source.copyTo(it) } }
        restrictBundledCmap(file, codes)
        val output = ByteArrayOutputStream()
        TTFParser(false, true).parse(file).use { font ->
            val subset = TTFSubsetter(font, listOf("cmap", "post", "name", "OS/2", "cvt ", "fpgm", "prep", "gasp"))
            codes.stream().forEach { subset.add(it) }
            // The assets have version 3 post tables (no names). The subset writer
            // emits version 2 and requires names for the retained component glyphs.
            val names = arrayOfNulls<String>(font.numberOfGlyphs)
            subset.getGIDMap().values.forEach { names[it] = if (it == 0) ".notdef" else "gid$it" }
            font.postScript.setGlyphNames(names)
            subset.writeToStream(output)
        }
        return output.toByteArray().inputStream().use { PDType0Font.load(document, it, true) }
    } finally { file.delete() }
}

// Only the throwaway input to TTFSubsetter is modified. It reads table offsets
// without checksums and rebuilds the directory and checksums in its output.
internal fun restrictBundledCmap(file: File, codes: BitSet) {
    RandomAccessFile(file, "rw").use { data ->
        data.seek(4)
        val entry = (0 until data.readUnsignedShort()).first { i ->
            data.seek(12L + 16L * i)
            data.readInt() == 0x636d6170 // cmap
        }
        val pointer = 12L + 16L * entry + 8
        data.seek(pointer)
        val start = data.readInt()
        val bytes = ByteArray(data.readInt())
        data.seek(start.toLong())
        data.readFully(bytes)
        val cmap = ByteBuffer.wrap(bytes)
        fun u16(at: Int) = cmap.getShort(at).toInt() and 65535
        val base = (0 until u16(2)).map { cmap.getInt(8 + it * 8) }.first { u16(it) == 4 }
        val segments = u16(base + 6) / 2
        val ends = base + 14
        val starts = ends + 2 * segments + 2
        val deltas = starts + 2 * segments
        val ranges = deltas + 2 * segments
        val offset = (data.length() + 3) and -4L
        data.seek(offset)
        data.writeInt(1) // one Windows Unicode format 12 subtable
        data.writeInt(0x0003000a)
        data.writeInt(12)
        data.writeInt(0x000c0000)
        data.writeInt(0)
        data.writeInt(0)
        data.writeInt(0)
        var count = 0
        var segment = 0
        var code = codes.nextSetBit(0)
        while (code >= 0 && code < 65535) {
            while (code > u16(ends + segment)) segment += 2
            val first = u16(starts + segment)
            if (code >= first) {
                val range = u16(ranges + segment)
                val raw = if (range == 0) code else u16(ranges + segment + range + 2 * (code - first))
                val glyph = if (range != 0 && raw == 0) 0 else (raw + u16(deltas + segment)) and 65535
                if (glyph != 0) {
                    data.writeInt(code)
                    data.writeInt(code)
                    data.writeInt(glyph)
                    count++
                }
            }
            code = codes.nextSetBit(code + 1)
        }
        data.seek(offset + 16)
        data.writeInt(16 + count * 12)
        data.seek(offset + 24)
        data.writeInt(count)
        data.seek(pointer)
        data.writeInt(offset.toInt())
        data.writeInt(28 + count * 12)
    }
}
