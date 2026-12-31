package com.zhikanyeye.pdfoca.documents

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.form.*
import java.io.File

internal enum class FormKind { TEXT, CHECK, CHOICE }
internal data class FormOption(val value: String, val label: String)
internal data class FormInput(val id: String, val label: String, val value: String, val kind: FormKind,
    val required: Boolean, val options: List<FormOption> = emptyList())

internal inline fun <T> withPdfDocument(context: Context, uri: Uri, block: (PDDocument) -> T): T {
    PDFBoxResourceLoader.init(context)
    return context.contentResolver.openInputStream(uri).use { input ->
        val memory = MemoryUsageSetting.setupMixed(32L * 1024 * 1024).setTempDir(context.cacheDir)
        PDDocument.load(requireNotNull(input) { "无法打开 PDF" }, memory).use { document ->
            require(!document.isEncrypted) { "请先使用所有者密码解密 PDF" }
            block(document)
        }
    }
}

internal fun readPdfForm(context: Context, uri: Uri): List<FormInput> = withPdfDocument(context, uri) { document ->
    val form = requireNotNull(document.documentCatalog.acroForm) { "此 PDF 没有可填写的交互表单" }
    require(!form.xfaIsDynamic()) { "暂不支持动态 XFA 表单" }
    form.fieldTree.mapNotNull { field ->
        if (field.isReadOnly) return@mapNotNull null
        val id = field.fullyQualifiedName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val label = field.alternateFieldName?.takeIf { it.isNotBlank() } ?: id
        when (field) {
            is PDTextField -> if (field.isFileSelect) null else FormInput(id, label, field.valueAsString, FormKind.TEXT, field.isRequired)
            is PDCheckBox -> FormInput(id, label, field.isChecked.toString(), FormKind.CHECK, field.isRequired)
            is PDChoice -> {
                if (field.isMultiSelect) return@mapNotNull null
                val labels = field.optionsDisplayValues
                val options = field.optionsExportValues.mapIndexed { index, value -> FormOption(value, labels.getOrNull(index) ?: value) }
                FormInput(id, label, field.value.firstOrNull().orEmpty(), FormKind.CHOICE, field.isRequired, options)
            }
            is PDRadioButton -> FormInput(id, label, field.valueAsString, FormKind.CHOICE, field.isRequired,
                field.onValues.map { FormOption(it, it) })
            else -> null
        }
    }.toList()
}

internal fun fillPdfForm(context: Context, uri: Uri, values: Map<String, String>, output: File) =
    withPdfDocument(context, uri) { document ->
        val form = requireNotNull(document.documentCatalog.acroForm) { "此 PDF 没有可填写的交互表单" }
        require(!form.xfaIsDynamic()) { "暂不支持动态 XFA 表单" }
        for ((id, value) in values) {
            val field = requireNotNull(form.getField(id)) { "找不到表单字段 $id" }
            require(!field.isReadOnly) { "字段 $id 为只读" }
            try {
                when (field) {
                    is PDCheckBox -> if (value == "true") field.check() else field.unCheck()
                    is PDTextField, is PDChoice, is PDRadioButton -> field.setValue(value)
                    else -> error("不支持的表单字段")
                }
            } catch (e: Exception) {
                throw IllegalArgumentException("字段 $id 无法写入：${e.message.orEmpty()}", e)
            }
        }
        document.save(output)
    }
