package com.zhikanyeye.pdfoca.ui

import org.junit.Assert.*
import org.junit.Test

class AppUpdatesTest {
    @Test fun comparesVersionsNumerically() {
        assertTrue(isNewerVersion("1.10.0", "1.9.9"))
        assertTrue(isNewerVersion("1.0.1", "1.0"))
        assertFalse(isNewerVersion("1.0", "1.0.0"))
        assertFalse(isNewerVersion("0.9.0", "1.0.0"))
    }
    @Test fun matchesArchitectureInDevicePreferenceOrder() {
        val urls = mapOf("x86" to "32", "arm64-v8a" to "64", "armeabi-v7a" to "arm32")
        assertEquals("64", compatibleApk(listOf("arm64-v8a", "armeabi-v7a"), urls))
        assertEquals("32", compatibleApk(listOf("x86_64", "x86"), urls))
        assertNull(compatibleApk(listOf("unknown"), urls))
    }
    @Test fun stableReplacesSameVersionPreview() { assertTrue(isNewerVersion("1.0.0", "1.0.0-preview")) }
    @Test fun rejectsMalformedAndPrereleaseVersions() {
        assertFalse(isNewerVersion("1.1.0-beta", "1.0.0"))
        assertFalse(isNewerVersion("garbage", "1.0.0"))
        assertFalse(isNewerVersion("999999999999999999999", "1.0"))
    }
}
