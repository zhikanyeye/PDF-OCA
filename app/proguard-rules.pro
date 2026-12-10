# MuPDF resolves Java methods from its native JNI bindings.
-keep class com.artifex.mupdf.fitz.** { *; }
# PDFBox resolves filters, font encodings and security handlers reflectively.
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn javax.naming.**
-dontwarn javax.xml.stream.**
