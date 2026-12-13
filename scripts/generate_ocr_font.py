"""Generate the app's outline-free Unicode font for invisible PDF text."""
import gzip
from io import BytesIO
from pathlib import Path

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

blocks = [
    (0x20, 0x7E), (0xA0, 0x52F), (0x590, 0x8FF), (0x900, 0xDFF),
    (0xE00, 0x109F), (0x1100, 0x11FF), (0x1E00, 0x2BFF),
    (0x2E80, 0x33FF), (0x3400, 0x4DBF), (0x4E00, 0x9FFF),
    (0xAC00, 0xD7AF), (0xF900, 0xFAFF), (0xFF00, 0xFFEF),
]
codes = sorted({code for first, last in blocks for code in range(first, last + 1)})
names = {code: f"uni{code:04X}" for code in codes}
order = [".notdef", *names.values()]
# Keep a valid glyf table for PDFBox's subsetter. RenderingMode.NEITHER hides it.
pen = TTGlyphPen(None)
pen.moveTo((0, 0))
pen.lineTo((1, 0))
pen.lineTo((0, 1))
pen.closePath()
empty = pen.glyph()
font = FontBuilder(1000, isTTF=True)
font.setupGlyphOrder(order)
font.setupCharacterMap(names)
font.setupGlyf(dict.fromkeys(order, empty))
font.setupHorizontalMetrics({".notdef": (500, 0), **{
    name: (1000 if code >= 0x2E80 else 500, 0) for code, name in names.items()
}})
font.setupHorizontalHeader(ascent=850, descent=-150)
font.setupNameTable({"familyName": "PDF OCA OCR", "styleName": "Regular",
                     "fullName": "PDF OCA OCR Regular", "psName": "PDFOcaOCR-Regular"})
font.setupOS2(sTypoAscender=850, sTypoDescender=-150, usWinAscent=850, usWinDescent=150)
font.setupPost(keepGlyphNames=False)
font.font.recalcTimestamp = False
font.font["head"].created = 3786912000
font.font["head"].modified = 3786912000
buffer = BytesIO()
font.save(buffer)
target = Path(__file__).resolve().parents[1] / "app/src/main/assets/fonts/ocr-text.ttf.gz"
target.write_bytes(gzip.compress(buffer.getvalue(), mtime=0))
