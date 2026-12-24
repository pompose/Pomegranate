package com.chow.pomegranate.build

import java.nio.file.Path
import java.util.zip.ZipFile

// jpackage builds for the host. Leave unfamiliar platforms' dependencies intact.
internal fun desktopTarget(os: String, arch: String): DesktopTarget? {
    val x64 = arch == "amd64" || arch == "x86_64"
    return when {
        os.contains("mac") && arch in setOf("aarch64", "arm64") -> DesktopTarget.MAC_ARM64
        os.startsWith("windows") && x64 -> DesktopTarget.WINDOWS_X64
        os.startsWith("linux") && x64 -> DesktopTarget.LINUX_X64
        else -> null
    }
}

// Each dependency uses its own platform names. Only filter known resource families:
// for example, the macOS keychain bridge is named osxkeychain.so.
internal enum class DesktopTarget(val sqlite: String, val webview: String, val jna: String, val skiko: String) {
    MAC_ARM64("natives/osx_arm64/libsqliteJni.dylib", "osx_arm64/libwebview.dylib",
        "darwin-aarch64/libjnidispatch.jnilib", "macos-arm64"),
    WINDOWS_X64("natives/windows_x64/sqliteJni.dll", "windows_64/webview.dll",
        "win32-x86-64/jnidispatch.dll", "windows-x64"),
    LINUX_X64("natives/linux_x64/libsqliteJni.so", "linux_64/libwebview.so",
        "linux-x86-64/libjnidispatch.so", "linux-x64");

    // Transitive dependencies can bring in a second platform's Skiko runtime.
    fun acceptsJar(name: String) =
        !name.startsWith("skiko-awt-runtime-") || name.startsWith("skiko-awt-runtime-all-") ||
            name.startsWith("skiko-awt-runtime-$skiko-")

    fun exclusions(jar: String, zip: ZipFile, bundledOcr: Boolean = false): List<String> {
        val unwanted: (String) -> Boolean = when {
            jar.startsWith("sqlite-bundled-jvm-") -> { name ->
                name.startsWith("natives/") && "sqliteJni." in name && name != sqlite
            }
            jar.startsWith("webview-") -> { name ->
                name.substringAfterLast('/') in webviewLibraries && name != webview
            }
            jar.startsWith("jna-") -> { name ->
                name.startsWith("com/sun/jna/") && "jnidispatch." in name && name != "com/sun/jna/$jna"
            }
            jar.startsWith("skiko-awt-runtime-") -> { name ->
                // Compose 1.13 bundles every platform and its checksums in a single runtime.
                when {
                    name == "icudtl.dat" -> this != WINDOWS_X64
                    name.startsWith("libskiko-") || name.startsWith("skiko-") -> "skiko-$skiko." !in name
                    else -> false
                }
            }
            jar.startsWith("jkeychain-") && this != MAC_ARM64 -> { name -> name == "osxkeychain.so" }
            jar.startsWith("tess4j-") || jar.startsWith("lept4j-") -> { name ->
                // Captchas use single-line English recognition, never orientation/script detection.
                name == "tessdata/osd.traineddata" || ((this != WINDOWS_X64 || bundledOcr) && name.startsWith("win32-x86-64/"))
            }
            else -> return emptyList()
        }
        return zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.filter(unwanted).toList()
    }

    fun verify(jars: List<Path>, bundledOcr: Boolean = false) {
        val required = mutableSetOf(sqlite, webview, "com/sun/jna/$jna", "tessdata/eng.traineddata")
        // SQLite JNI needs the original exception class name even after ProGuard.
        required += "androidx/sqlite/SQLiteException.class"
        when (this) {
            MAC_ARM64 -> required += listOf("osxkeychain.so", "libskiko-$skiko.dylib")
            WINDOWS_X64 -> required += listOf("skiko-$skiko.dll", "icudtl.dat")
            LINUX_X64 -> required += "libskiko-$skiko.so"
        }
        // Windows DLL names contain the version supplied by Tess4J and Lept4J.
        if (this == WINDOWS_X64) {
            required += "win32-x86-64/libtesseract.dll"
            if (!bundledOcr) required += "win32-x86-64/libleptonica.dll"
        }
        for (jar in jars) {
            ZipFile(jar.toFile()).use { zip ->
                for (entry in zip.entries()) {
                    if (entry.size <= 0) continue
                    // Only OCR libraries have a version suffix. The "64" in skiko-windows-x64 is significant.
                    val name = entry.name
                    required.remove(if (name.startsWith("win32-x86-64/lib")) name.replace(dllVersion, ".dll") else name)
                }
            }
        }
        check(required.isEmpty()) { "Missing desktop resources for $this: $required" }
    }

    private companion object {
        val dllVersion = Regex("""\d+\.dll$""")
        val webviewLibraries = setOf("libwebview.dylib", "libwebview.so", "webview.dll")
    }
}
