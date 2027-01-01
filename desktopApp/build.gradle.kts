import org.jetbrains.compose.desktop.application.dsl.AotMode
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeHotReload)
}

val packagingTools = configurations.create("packagingTools") {
    isCanBeConsumed = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
}

dependencies {
    implementation(libs.compose.ui)
    implementation(libs.compose.runtime)
    implementation(libs.kotlinx.coroutinesSwing)
    implementation(projects.shared)
    packagingTools(projects.desktopPackaging)
}

val host = System.getProperty("os.name").lowercase()
val windowsHost = host.startsWith("windows")
val format = providers.environmentVariable("PACKAGE_FORMAT")
    .orElse(providers.environmentVariable("PACKAGE_EXTENSION"))
    .getOrElse(if (windowsHost) "msi" else if (host.contains("mac")) "dmg" else "deb")
val appName = "com.chow.pomegranate"
val appVersion = providers.environmentVariable("PACKAGE_VERSION").getOrElse(libs.versions.versionName.get())
val jdk = providers.environmentVariable("JPACKAGE_JAVA_HOME").getOrElse(System.getProperty("java.home"))
val stage = layout.buildDirectory.dir("packaging")
val releaseDir = layout.buildDirectory.dir("compose/binaries/main-release")

val releaseClasspath = tasks.register("releaseClasspath") {
    val jars = files(tasks.jar, configurations.runtimeClasspath)
    val list = layout.buildDirectory.file("packaging-classpath.txt")
    inputs.files(jars).withPathSensitivity(PathSensitivity.ABSOLUTE)
    outputs.file(list)
    doLast { list.get().asFile.writeText(jars.files.joinToString("\n") { it.absolutePath }) }
}

// Windows x64 uses the same MinGW build host as the OCR engine.
val vpnPlatform = when {
    windowsHost -> "Windows"
    host.contains("mac") -> "Darwin"
    else -> "Linux"
}
val vpnClient = rootProject.layout.buildDirectory.dir("campusvpn/client-$vpnPlatform")
val buildDesktopVpn = tasks.register<Exec>("buildDesktopVpn") {
    val sources = rootProject.file("build-plugins/campus-vpn")
    inputs.files(fileTree(sources).matching {
        include("build-desktop.sh", "common.sh", "*.h", "*.patch")
    })
    outputs.dir(vpnClient)
    enabled = !windowsHost
    commandLine("bash", sources.resolve("build-desktop.sh"), vpnPlatform)
}

val prepareDesktop = tasks.register<JavaExec>("prepareDesktop") {
    setExecutable(file(if (windowsHost) "$jdk/bin/java.exe" else "$jdk/bin/java"))
    classpath = packagingTools
    mainClass.set("com.chow.pomegranate.build.PackageDesktopKt")
    maxHeapSize = "3g"
    inputs.files(releaseClasspath, tasks.jar, configurations.runtimeClasspath)
    inputs.files("proguard-rules.pro", "compose-desktop-rules.pro", "src/macos/MeterNotifications.m", "src/macos/DesktopTray.m")
    inputs.property("jdk", jdk)
    inputs.file("$jdk/release")
    providers.environmentVariable("POMEGRANATE_WINDOWS_OCR_DLL").orNull?.let { inputs.file(it) }
    outputs.dir(stage)
    args(projectDir, stage.get().asFile, releaseClasspath.get().outputs.files.singleFile)
}

compose.desktop {
    application {
        mainClass = "com.chow.pomegranate.MainKt"
        javaHome = jdk
        jvmArgs("-Dpomegranate.distribution=$format", "--enable-native-access=ALL-UNNAMED")
        buildTypes.release {
            // The project shrinker keeps JNI, service descriptors and the platform OCR libraries.
            proguard { isEnabled.set(false) }
            if (!windowsHost) aot { mode = AotMode.AotPrebuild }
        }
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = appName
            packageVersion = appVersion
            macOS {
                bundleID = appName
                iconFile.set(project.file("src/main/resources/icons/Pomegranate.icns"))
            }
            windows { iconFile.set(project.file("src/main/resources/icons/Pomegranate.ico")) }
            linux {
                packageName = appName
                shortcut = true
                iconFile.set(project.file("src/main/resources/icons/Pomegranate.png"))
            }
        }
    }
}

// Compose runs AOT training against the final obfuscated JARs and the actual bundled JVM.
tasks.matching { it.name == "createReleaseRuntimeImage" }.configureEach { enabled = false }
afterEvaluate {
    tasks.named<AbstractJPackageTask>("createReleaseDistributableImpl") {
        dependsOn(prepareDesktop, buildDesktopVpn)
        val vpnSource = vpnClient.get().asFile
        inputs.dir(vpnSource)
        // Compose flattens input trees and drops executable bits. Install the
        // helper directly in the finished app image, before packaging it.
        val vpnDir = when {
            windowsHost -> "app/$appName/app/campus-vpn"
            host.contains("mac") -> "app/$appName.app/Contents/app/campus-vpn"
            else -> "app/$appName/lib/app/campus-vpn"
        }
        val vpnTarget = releaseDir.map { it.dir(vpnDir) }
        val isWindows = windowsHost
        val vpnName = if (isWindows) "openconnect.exe" else "openconnect"
        doLast {
            val destination = vpnTarget.get().asFile
            vpnSource.copyRecursively(destination, overwrite = true)
            val script = destination.resolve(if (isWindows) "vpnc-script-win.js" else "vpnc-script")
            check(script.isFile && script.length() > 0 && (isWindows || script.setExecutable(true, false))) {
                "Missing vpnc-script. Rebuild the desktop VPN client with build-desktop.sh."
            }
            val executable = destination.resolve(vpnName)
            check(executable.isFile && (isWindows || executable.setExecutable(true, false))) {
                "Missing OpenConnect 9.21. For Windows, run build-desktop.sh Windows on a MinGW host first."
            }
        }
        files.setFrom(fileTree(stage.map { it.dir("input") }))
        launcherMainJar.set(stage.map { it.file("input/pomegranate.jar") })
        mangleJarFilesNames.set(false)
        runtimeImage.set(stage.map { it.dir("runtime") })
        if (windowsHost) {
            // CAB and ZIP round timestamps to two seconds. Run training after jpackage
            // copies the JARs, with timestamps that survive installation.
            val name = appName
            val image = releaseDir.map { it.dir("app/$name") }
            doLast {
                val root = image.get().asFile
                val app = root.resolve("app")
                app.listFiles()!!.filter { it.extension == "jar" }.forEach { jar ->
                    check(jar.setLastModified(jar.lastModified() / 2000 * 2000)) { "Cannot timestamp $jar" }
                }
                val cfg = app.resolve("$name.cfg")
                val original = cfg.readText().trimEnd() + "\n"
                val cache = "\$APPDIR/app.aot"
                try {
                    cfg.writeText(original + "java-options=-XX:AOTCacheOutput=$cache\n" +
                        "java-options=-Dcompose.aot.training-run=true\n")
                    val log = root.parentFile.parentFile.resolve("aot-training.log")
                    val process = ProcessBuilder(root.resolve("$name.exe").absolutePath)
                        .redirectErrorStream(true).redirectOutput(log).start()
                    check(process.waitFor() == 0 && app.resolve("app.aot").length() > 0) {
                        "Windows AOT training failed. See $log"
                    }
                } finally {
                    cfg.writeText(original + "java-options=-XX:AOTCache=$cache\n")
                }
            }
        }
    }
}

// Compose's DEB DSL does not expose jpackage's extra native dependencies.
val createDeb = tasks.register<Exec>("createDeb") {
    dependsOn("createReleaseDistributable")
    val destination = layout.buildDirectory.dir("intermediates/deb").get().asFile
    doFirst { destination.deleteRecursively(); destination.mkdirs() }
    commandLine("$jdk/bin/jpackage", "--name", appName, "--app-version", appVersion,
        "--type", "deb", "--dest", destination, "--app-image", releaseDir.get().dir("app/$appName"),
        "--linux-package-name", appName, "--linux-shortcut",
        "--icon", file("src/main/resources/icons/Pomegranate.png"),
        "--linux-package-deps", "libwebkit2gtk-4.1-0, libtesseract5")
}

val linuxInstaller = tasks.register<Exec>("linuxInstaller") {
    dependsOn(createDeb)
    commandLine("bash", project.file("../build-plugins/desktop-package/restore-deb-times.sh"),
        layout.buildDirectory.dir("intermediates/deb").get().asFile,
        releaseDir.get().asFile, appName)
}

tasks.register("packageDesktop") {
    dependsOn(when (format) {
        "deb" -> linuxInstaller
        "msi" -> "packageReleaseMsi"
        "dmg" -> "packageReleaseDmg"
        "app-image" -> "createReleaseDistributable"
        else -> error("Unsupported desktop package format: $format")
    })
}
