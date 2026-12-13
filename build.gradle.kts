// 根构建文件：只声明插件版本，实际应用在各模块中完成
plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9.0+ 内置 Kotlin 支持，无需单独声明 kotlin-android
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
