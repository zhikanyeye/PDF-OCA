plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
}
val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")

android {
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
 namespace="com.zhikanyeye.pdfoca"
 compileSdk=35
 defaultConfig {
  applicationId="com.zhikanyeye.pdfoca"
  minSdk=26
  targetSdk=35
  versionCode=73
  versionName="0.9.0"
 }
 buildFeatures { buildConfig=true }
 if (!releaseKeystorePath.isNullOrBlank()) {
  signingConfigs.create("distribution") {
   storeFile = file(releaseKeystorePath)
   storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
   keyAlias = System.getenv("ANDROID_KEY_ALIAS")
   keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
  }
 }
 buildTypes {
  getByName("release") {
   if (!releaseKeystorePath.isNullOrBlank()) signingConfig = signingConfigs.getByName("distribution")
   isMinifyEnabled = true
   isShrinkResources = true
   proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
  }
  create("preview") {
   initWith(getByName("release"))
   signingConfig = signingConfigs.getByName("debug")
   matchingFallbacks += listOf("release")
  }
 }
 splits {
  abi {
   isEnable = true
   reset()
   include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
   isUniversalApk = false
  }
 }
}
dependencies {
 testImplementation("junit:junit:4.13.2")
 implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
 implementation("androidx.core:core-ktx:1.15.0")
 implementation("androidx.activity:activity-compose:1.10.0")
 implementation("androidx.compose.ui:ui:1.7.6")
 implementation("androidx.compose.material3:material3:1.3.1")
 implementation("androidx.compose.material:material-icons-extended:1.7.6")
 implementation("androidx.compose.ui:ui-tooling-preview:1.7.6")
 implementation("androidx.security:security-crypto:1.1.0-alpha06")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
 implementation("com.squareup.okhttp3:okhttp:4.12.0")
 implementation("com.tom-roush:pdfbox-android:2.0.27.0")
 implementation("androidx.documentfile:documentfile:1.0.1")
 debugImplementation("androidx.compose.ui:ui-tooling:1.7.6")
}
