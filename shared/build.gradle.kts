import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.koinCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val generateBuildConfig = tasks.register("generateBuildConfig") {
    val configDir = layout.buildDirectory.dir("generated/version")
    val appVersion = libs.versions.versionName.get()
    inputs.property("version", appVersion)
    outputs.dir(configDir)
    doLast {
        require(appVersion.matches(Regex("[0-9A-Za-z+._-]+")))
        configDir.get().file("com/chow/pomegranate/BuildConfig.kt").asFile.apply {
            parentFile.mkdirs()
            writeText("""
                package com.chow.pomegranate

                object BuildConfig {
                    const val versionName = "$appVersion"
                }
            """.trimIndent())
        }
    }
}

kotlin {
    android {
        // AGP 自动将 src/{commonMain,androidMain}/keepRules/*.keep 作为 Android 消费者规则打入 AAR。
        namespace = "com.chow.pomegranate.shared"
        val sdk = libs.versions.android.compileSdk.get().split('.')
        compileSdk {
            version = release(sdk.first().toInt()) { minorApiLevel = sdk.last().toInt() }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
        androidResources.enable = true
    }
    jvm { compilerOptions.jvmTarget.set(JvmTarget.JVM_11) }

    val exports = file("ios-objc-exports.txt")
    val simulator = iosSimulatorArm64()
    val testEntitlements = file("test@ios/SimulatorTests.entitlements")
    listOf(iosArm64(), simulator).forEach { target ->
        target.binaries.framework {
            baseName = "KotlinModules"
            isStatic = true
            binaryOption("smallBinary", "true")
            binaryOption("objcExportEntryPointsPath", exports.absolutePath)
            linkTaskProvider.configure { inputs.file(exports) }
            linkerOpts("-lsqlite3")
        }
        target.binaries.withType<org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable>().configureEach {
            linkerOpts("-lsqlite3")
            if (target == simulator) {
                // simctl 启动的测试程序没有宿主应用，使用独立的模拟器钥匙串标识。
                linkerOpts("-sectcreate", "__TEXT", "__entitlements", testEntitlements.absolutePath)
                linkTaskProvider.configure { inputs.file(testEntitlements) }
            }
        }
    }
    compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")
    applyDefaultHierarchyTemplate()
    sourceSets {
        commonMain {
            kotlin.srcDir("src")
            kotlin.srcDir(generateBuildConfig)
            resources.srcDir("resources")
            dependencies {
                implementation(project.dependencies.platform(libs.koin.bom))
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
                api(libs.compose.components.resources)
                implementation(libs.compose.uiToolingPreview)
                implementation(libs.androidx.lifecycle.viewmodelCompose)
                implementation(libs.androidx.lifecycle.runtimeCompose)
                implementation(libs.androidx.paging.common)
                implementation(libs.androidx.paging.compose)
                implementation(libs.kotlinx.datetime)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.ktor.client.core)
                implementation(libs.cryptography.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.adaptive)
                implementation(libs.adaptive.layout)
                implementation(libs.adaptive.navigation3)
                implementation(libs.coil3.compose)
                implementation(libs.coil3.network.ktor3)
                implementation(libs.compose.shimmer)
                implementation(libs.reorderable)
                implementation(libs.liquid)
                implementation(libs.material.icons.core)
                implementation(libs.material.icons.extended)
                implementation(libs.materialKolor)
                implementation(libs.colorpicker)
                implementation(libs.navigation3.ui)
                implementation(libs.lifecycle.viewmodel.navigation3)
                implementation(libs.pdfkmp)
                implementation(libs.pdfkmp.viewer)
                implementation(libs.calendar.get().copy()) {
                    // Calendar still brings a macOS-only Skiko 0.9 runtime alongside Compose’s runtime-all.
                    exclude(group = "org.jetbrains.compose.desktop", module = "desktop-jvm-macos-arm64")
                }
                implementation(libs.vico.compose.m3)
                implementation(libs.markdown.renderer.core)
                implementation(libs.markdown.renderer.m3)
                implementation(libs.koin.core)
                implementation(libs.koin.annotations)
                implementation(libs.koin.compose)
                implementation(libs.koin.compose.viewmodel)
                implementation(libs.koin.compose.navigation3)
                implementation(libs.kotlinx.io.core)
                implementation(libs.ksoup)
                implementation(libs.room.runtime)
            }
        }
        commonTest {
            kotlin.srcDir("test")
            dependencies {
                implementation(libs.ktor.client.mock)
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
        val jvmAndroidMain = create("jvmAndroidMain") {
            kotlin.srcDir("src@jvmAndroid")
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.sqlite.bundled)
            }
        }
        val mobileMain = create("mobileMain") {
            kotlin.srcDir("src@mobile")
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.webview)
            }
        }
        androidMain {
            kotlin.srcDir("src@android")
            dependsOn(jvmAndroidMain)
            dependsOn(mobileMain)
            dependencies {
                implementation(libs.androidx.core.ktx)
                implementation(libs.androidx.webkit)
                implementation(libs.cryptography.jdk)
                implementation(libs.koin.android)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.camera.core)
                implementation(libs.androidx.camera.camera2)
                implementation(libs.androidx.camera.lifecycle)
                implementation(libs.androidx.camera.view)
                implementation(libs.zxing.core)
                implementation(libs.tess4Android)
            }
        }
        jvmMain {
            kotlin.srcDir("src@jvm")
            dependsOn(jvmAndroidMain)
            dependencies {
                implementation(libs.swingWebview)
                implementation(libs.mcp.server)
                implementation(libs.ktor.server.cio)
                implementation(libs.html.text)
                implementation(libs.cryptography.jdk)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.tess4j)
                implementation(libs.java.keyring)
                implementation(libs.jna)
                implementation(libs.zxing.core)
            }
        }
        iosMain {
            kotlin.srcDir("src@ios")
            dependsOn(mobileMain)
            dependencies {
                implementation(libs.sqlite.framework)
                implementation(libs.cryptography.apple)
                implementation(libs.ktor.client.darwin)
            }
        }
        jvmTest {
            kotlin.srcDir("test@jvm")
            dependencies { implementation(libs.mcp.client) }
        }
        iosTest {
            kotlin.srcDir("test@ios")
        }
    }
}

dependencies {
    listOf("kspAndroid", "kspJvm", "kspIosArm64", "kspIosSimulatorArm64").forEach {
        add(it, libs.room.compiler)
    }
}

// Rendering off-screen tray icons in tests must not start the macOS AppKit event loop.
tasks.named<Test>("jvmTest") {
    systemProperty("java.awt.headless", "true")
}

room3 { schemaDirectory("$projectDir/schemas") }

compose.resources {
    packageOfResClass = "com.chow.pomegranate"
    publicResClass = true
    val resourcesDir = layout.projectDirectory.dir("composeResources")
    customDirectory("commonMain", provider { resourcesDir })
}

// Standalone simctl processes lack the system trust services needed by live HTTPS tests.
abstract class TestSimulator : BuildService<BuildServiceParameters.None>, AutoCloseable {
    private var started: String? = null

    fun ensureBooted(id: String) {
        val boot = ProcessBuilder("xcrun", "simctl", "boot", id).redirectErrorStream(true).start()
        val message = boot.inputStream.bufferedReader().use { it.readText() }
        if (boot.waitFor() == 0) started = id
        // An already running simulator also accepts bootstatus. Leave it running afterwards.
        check(ProcessBuilder("xcrun", "simctl", "bootstatus", id).inheritIO().start().waitFor() == 0) {
            "Could not boot test simulator $id: $message"
        }
    }

    override fun close() {
        started?.let { ProcessBuilder("xcrun", "simctl", "shutdown", it).inheritIO().start().waitFor() }
    }
}

val testSimulator = gradle.sharedServices.registerIfAbsent("pomegranateSimulator", TestSimulator::class) {}
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    standalone.set(false)
    val simulator = testSimulator
    val id = device
    usesService(simulator)
    doFirst { simulator.get().ensureBooted(id.get()) }
}
