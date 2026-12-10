# PDFBox resolves filters, font encodings and security handlers reflectively.
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn javax.naming.**
-dontwarn javax.xml.stream.**
