plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeHotReload)
}

android {
    namespace = "com.chow.pomegranate"
    val sdk = libs.versions.android.compileSdk.get().split('.')
    compileSdk {
        version = release(sdk.first().toInt()) { minorApiLevel = sdk.last().toInt() }
    }
    ndkVersion = "28.2.13676358"
    val arm64Only = providers.gradleProperty("arm64Only").orNull.toBoolean()
    defaultConfig {
        applicationId = "com.chow.pomegranate"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = libs.versions.android.versionCode.get().toInt()
        versionName = libs.versions.versionName.get()
        if (arm64Only) ndk.abiFilters += "arm64-v8a"
    }
    sourceSets["main"].apply {
        manifest.srcFile("src/AndroidManifest.xml")
        kotlin.setSrcDirs(listOf("src"))
        res.setSrcDirs(listOf("res"))
    }
    packaging.resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1")
    buildTypes.getByName("release") {
        optimization {
            enable = true
        }
    }
}

dependencies {
    implementation(projects.shared)
    implementation(platform(libs.koin.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.uiToolingPreview)
    implementation(libs.koin.android)
    debugImplementation(libs.compose.uiTooling)
}

// Hot Reload 1.4.0-alpha01 会保留新增类导致的失败请求。重新安装时重建基线，
// 普通 reload 仍使用增量快照。
if (gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "hotRun" }) {
    tasks.matching { it.name == "hotSnapshot" }.configureEach {
        outputs.upToDateWhen { false }
    }
}
