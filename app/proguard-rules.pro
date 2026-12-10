# PDFBox resolves filters, font encodings and security handlers reflectively.
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn javax.naming.**
-dontwarn javax.xml.stream.**
# Optional JPEG2000 codec is absent upstream. Existing JPX image streams are
# copied during page export without decoding, rendering uses Android PDFium.
-dontwarn com.gemalto.jp2.**
