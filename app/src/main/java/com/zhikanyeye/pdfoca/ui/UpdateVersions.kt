package com.zhikanyeye.pdfoca.ui

internal fun compatibleApk(abis: List<String>, urls: Map<String, String>): String? = abis.firstNotNullOfOrNull { urls[it] }

internal fun isNewerVersion(candidate: String, current: String): Boolean {
    fun parts(value: String): List<Long>? {
        if (!value.matches(Regex("[0-9]+(\\.[0-9]+)*"))) return null
        val parsed = value.split('.').map { it.toLongOrNull() }
        return if (parsed.any { it == null }) null else parsed.filterNotNull()
    }
    val left = parts(candidate) ?: return false
    val right = parts(current.substringBefore('-')) ?: return false
    for (index in 0 until maxOf(left.size, right.size)) {
        val a = left.getOrElse(index) { 0L }
        val b = right.getOrElse(index) { 0L }
        if (a != b) return a > b
    }
    return current.contains('-')
}
