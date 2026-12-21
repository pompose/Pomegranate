package com.chow.pomegranate.build

import org.jetbrains.amper.plugins.Classpath
import org.jetbrains.amper.plugins.CompilationArtifact
import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import proguard.Configuration
import proguard.ConfigurationParser
import proguard.ProGuard
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipFile
import kotlin.io.path.*

/** Replaces Compose Desktop's release ProGuard and native-distribution tasks. */
@TaskAction(executionAvoidance = ExecutionAvoidance.Disabled)
fun packageDesktop(
    @Input runtimeClasspath: Classpath,
    @Input appJar: CompilationArtifact,
    @Input moduleRoot: Path,
    @Input catalogFile: Path,
    @Output outputDirectory: Path,
) {
    val environment = System.getenv()
    val os = System.getProperty("os.name").lowercase()
    val windows = os.startsWith("windows")
    val mac = os.contains("mac")
    val platform = desktopTarget(os, System.getProperty("os.arch").lowercase())
    val format = environment["PACKAGE_FORMAT"] ?: environment["PACKAGE_EXTENSION"]
    ?: if (windows) "msi" else if (mac) "dmg" else "deb"
    require(
        format in setOf(
            "msi",
            "dmg",
            "deb",
            "app-image"
        )
    ) { "Unsupported PACKAGE_FORMAT: $format" }
    val catalog = catalogFile.readText()
    val version = environment["PACKAGE_VERSION"]
        ?: Regex("(?m)^versionName\\s*=\\s*\"([^\"]+)\"").find(catalog)!!.groupValues[1]
    require(Regex("[0-9]+(\\.[0-9]+){1,2}").matches(version)) { "PACKAGE_VERSION must be numeric: $version" }
    // CI supplies a full JDK via setup-java. A bootstrap JRE cannot run jpackage.
    val jdk = sequenceOf(
        environment["JPACKAGE_JAVA_HOME"],
        environment["JAVA_HOME"],
        System.getProperty("java.home")
    )
        .filterNotNull().map(Path::of)
        .firstOrNull { it.resolve("bin/jpackage${if (windows) ".exe" else ""}").isRegularFile() }
        ?: error("Set JPACKAGE_JAVA_HOME or JAVA_HOME to a full JDK 21 containing jpackage and jmods")
    val input = outputDirectory.resolve("input")
    check(input.toFile().deleteRecursively()) { "Could not clear desktop packaging input: $input" }
    input.createDirectories()
    val sources = (listOf(appJar.artifact) + runtimeClasspath.resolvedFiles).distinct()
    require(sources.all { it.isRegularFile() && it.extension == "jar" }) { "Expected a JAR runtime classpath: $sources" }
    val outputs = sources.mapIndexed { index, jar ->
        input.resolve(if (index == 0) "pomegranate.jar" else "${index}-${jar.fileName}")
    }
    val consumerRules = outputDirectory.resolve("consumer-rules.pro")
    consumerRules.writeText(collectConsumerRules(sources))
    val rules = outputDirectory.resolve("release.pro")
    fun quote(path: Path) =
        "'${path.toAbsolutePath().toString().replace('\\', '/').replace("'", "\\'")}'"

    val modelPath = "tessdata/eng.traineddata"
    val windowsOcr = environment["POMEGRANATE_WINDOWS_OCR_DLL"]?.let {
        require(platform == DesktopTarget.WINDOWS_X64)
        Path.of(it).also { dll -> require(dll.isRegularFile()) { "Missing Windows OCR library: $dll" } }
    }
    var hasModel = false
    rules.writeText(buildString {
        sources.zip(outputs).forEach { (source, target) ->
            val exclusions = mutableListOf("module-info.class", "META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
            // jpackage reads these from the source tree and embeds the launcher icon itself.
            if (source == appJar.artifact) exclusions += "icons/Pomegranate.*"
            ZipFile(source.toFile()).use { zip ->
                if (platform != null) exclusions += platform.exclusions(source.name, zip, windowsOcr != null)
                // Tess4J also ships a full English model. Always use the project's compact one.
                if (source.name.startsWith("tess4j-")) {
                    exclusions += modelPath
                } else if (zip.getEntry(modelPath) != null) {
                    check(!hasModel) { "Multiple project OCR models, including $source" }
                    hasModel = true
                }
            }
            // Leave multi-release selection to ProGuard's default, as Compose did.
            appendLine("-injars ${quote(source)}(${exclusions.joinToString(",") { "!$it" }})")
            appendLine("-outjars ${quote(target)}")
        }
        check(hasModel) { "Missing project OCR model $modelPath" }
        jdk.resolve("jmods").listDirectoryEntries("*.jmod").sorted().forEach {
            appendLine("-libraryjars ${quote(it)}(!**.jar;!module-info.class)")
        }
        appendLine("-dontoptimize")
        appendLine("-include ${quote(moduleRoot.resolve("compose-desktop-rules.pro"))}")
        appendLine("-keep public class com.chow.pomegranate.MainKt { public static void main(java.lang.String[]); }")
        appendLine("-include ${quote(moduleRoot.resolve("proguard-rules.pro"))}")
        appendLine("-include ${quote(consumerRules)}")
        appendLine("-printmapping ${quote(outputDirectory.resolve("mapping.txt"))}")
    })
    val configuration = Configuration()
    ConfigurationParser(rules.toFile(), System.getProperties()).use { it.parse(configuration) }
    ProGuard(configuration).execute()
    // Keep per-library JARs, including native libraries, service descriptors and OCR data.
    val classPath =
        outputs.drop(1).filter { it.exists() }.joinToString(" ") { it.fileName.toString() }
    addManifest(outputs.first(), classPath, windowsOcr)
    platform?.verify(outputs.filter { it.exists() }, windowsOcr != null)
    if (mac) {
        // Load the bridge in the packaged JVM so macOS grants permission to the app itself.
        val compiler = ProcessBuilder(
            "xcrun", "clang", "-dynamiclib", "-fobjc-arc", "-mmacosx-version-min=11.0",
            "-I${jdk.resolve("include")}", "-I${jdk.resolve("include/darwin")}",
            "-framework", "Foundation", "-framework", "UserNotifications",
            moduleRoot.resolve("src/macos/MeterNotifications.m").toString(),
            "-o", input.resolve("libMeterNotifications.dylib").toString(),
        ).inheritIO().start()
        check(compiler.waitFor() == 0) { "Could not build the macOS notification bridge" }
    }
    val destination =
        moduleRoot.resolve("build/release/desktop/${if (format == "app-image") "app" else format}")
    destination.toFile().deleteRecursively()
    destination.createDirectories()
    val icon =
        moduleRoot.resolve("src/main/resources/icons/Pomegranate.${if (windows) "ico" else if (mac) "icns" else "png"}")
    val command = mutableListOf(
        jdk.resolve("bin/jpackage${if (windows) ".exe" else ""}").toString(),
        "--type", format, "--name", "com.chow.pomegranate", "--app-version", version,
        "--input", input.toString(), "--main-jar", "pomegranate.jar",
        "--main-class", "com.chow.pomegranate.MainKt", "--dest", destination.toString(),
        "--icon", icon.toString(), "--add-modules", runtimeModules(windows),
        // Keep jpackage's stripping defaults and compress the installed runtime image.
        "--jlink-options", "--strip-native-commands --strip-debug --no-man-pages --no-header-files --compress=zip-6",
    )
    if (mac) command += listOf("--mac-package-identifier", "com.chow.pomegranate")
    if (!mac && !windows && format == "deb") command += listOf(
        "--linux-package-name", "com.chow.pomegranate",
        "--linux-package-deps", "libwebkit2gtk-4.1-0, libtesseract5",
    )
    val process = ProcessBuilder(command).inheritIO().start()
    check(process.waitFor() == 0) { "jpackage failed for $format" }
    println("Desktop distribution: $destination")
}

// jdeps sees the AWT and networking APIs but misses service providers and reflective access.
private fun runtimeModules(windows: Boolean) = buildList {
    addAll(listOf("java.desktop", "java.logging", "java.management", "java.naming", "java.net.http",
        "java.security.jgss", "java.sql", "java.xml.crypto", "java.instrument"))
    addAll(listOf("jdk.accessibility", "jdk.charsets", "jdk.localedata", "jdk.management", "jdk.net",
        "jdk.crypto.ec", "jdk.crypto.cryptoki", "jdk.naming.dns", "jdk.security.auth", "jdk.security.jgss",
        "jdk.unsupported", "jdk.unsupported.desktop", "jdk.zipfs"))
    if (windows) add("jdk.crypto.mscapi")
}.joinToString(",")

private fun collectConsumerRules(jars: List<Path>): String = buildString {
    val className = Regex("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")
    jars.forEach { jar ->
        ZipFile(jar.toFile()).use { zip ->
            zip.entries().asSequence().filterNot { it.isDirectory }.sortedBy { it.name }
                .forEach { entry ->
                    if (entry.name.startsWith("META-INF/proguard/") && entry.name.endsWith(".pro")) {
                        appendLine("# ${jar.fileName}: ${entry.name}")
                        appendLine(zip.getInputStream(entry).bufferedReader().use { it.readText() })
                    } else if (entry.name.startsWith("META-INF/services/")) {
                        val service = entry.name.removePrefix("META-INF/services/")
                        if (className.matches(service)) appendLine("-keepnames class $service")
                        zip.getInputStream(entry).bufferedReader().use { it.readLines() }
                            .map { it.substringBefore('#').trim() }.filter { className.matches(it) }
                            .forEach { appendLine("-keep class $it { public <init>(); }") }
                    }
                }
        }
    }
}

private fun addManifest(jar: Path, classPath: String, windowsOcr: Path?) {
    val temporary = jar.resolveSibling("manifest-${jar.fileName}")
    JarFile(jar.toFile()).use { source ->
        val manifest = source.manifest ?: Manifest()
        manifest.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
        manifest.mainAttributes[Attributes.Name.MAIN_CLASS] = "com.chow.pomegranate.MainKt"
        manifest.mainAttributes[Attributes.Name.CLASS_PATH] = classPath
        JarOutputStream(Files.newOutputStream(temporary), manifest).use { target ->
            if (windowsOcr != null) {
                // Tess4J discovers DLLs by enumerating the directory on the classpath.
                target.putNextEntry(JarEntry("win32-x86-64/"))
                target.closeEntry()
                target.putNextEntry(JarEntry("win32-x86-64/${windowsOcr.fileName}"))
                Files.copy(windowsOcr, target)
                target.closeEntry()
            }
            source.entries().asSequence().filter { !it.name.equals("META-INF/MANIFEST.MF", true) }
                .forEach {
                    target.putNextEntry(JarEntry(it.name))
                    source.getInputStream(it).use { input -> input.copyTo(target) }
                    target.closeEntry()
                }
        }
    }
    Files.move(temporary, jar, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
}
