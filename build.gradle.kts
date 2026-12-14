plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// JitPack serves multi-module builds as com.github.<user>.<repo>:<module>:<tag>. Using the same group and
// version here makes the module-to-module dependencies in the published POMs resolve from JitPack too.
val onJitPack = System.getenv("JITPACK") == "true"
val libraryGroup = if (onJitPack) "${System.getenv("GROUP")}.${System.getenv("ARTIFACT")}" else providers.gradleProperty("GROUP").get()
val libraryVersion = if (onJitPack) System.getenv("VERSION") else providers.gradleProperty("VERSION_NAME").get()

subprojects {
    group = libraryGroup
    version = libraryVersion
}
