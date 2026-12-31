# Native entry points and JNA structures used by desktop OCR.
# Tess4J enumerates this directory to extract Tesseract and Leptonica together.
-keepdirectories win32-x86-64
# Keep the JNA core intact. Retain names and reflective members only for reachable platform bindings.
-keep class !com.sun.jna.platform.**,com.sun.jna.** { *; }
-keepnames class com.sun.jna.platform.**
-keepclassmembers class com.sun.jna.platform.** { *; }
-keep interface com.chow.pomegranate.vpn.MacVpnLibrary { *; }
-keep interface com.chow.pomegranate.vpn.MacVpnEvent { *; }
-keepclassmembers class * implements com.chow.pomegranate.vpn.MacVpnEvent { public *; }
-keep class net.sourceforge.tess4j.** { *; }
# JNA reads Leptonica structure fields and constructors through reflection.
-keep class net.sourceforge.lept4j.** extends com.sun.jna.Structure {
    public <fields>;
    public <init>(...);
}
-keep class kotlinx.coroutines.swing.SwingDispatcherFactory
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# sqliteJni looks up this class by name and calls ThrowNew on constraint violations.
-keep class androidx.sqlite.SQLiteException { *; }

# EnumMap, EnumSet and reflective enum lookup require these methods at runtime.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keyring backends use reflection and native bindings. D-Bus uses Java interface names.
-keep class com.github.javakeyring.internal.** { *; }
-keep class org.freedesktop.dbus.** { *; }

# Kotlin serialization and service loaders need their runtime metadata.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keepclassmembers class **$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.chow.pomegranate.**$$serializer { *; }
-adaptresourcefilecontents META-INF/services/**

# Optional integrations which are not used by this JVM application.
-dontwarn okhttp3.internal.graal.**
-dontwarn okhttp3.internal.platform.BouncyCastlePlatform
-dontwarn okhttp3.internal.platform.ConscryptPlatform**
-dontwarn okhttp3.internal.platform.OpenJSSEPlatform
-dontwarn org.apache.commons.logging.impl.Log4jApiLogFactory**
-dontwarn org.apache.commons.logging.impl.Log4JLogger
-dontwarn org.apache.commons.logging.impl.AvalonLogger
-dontwarn org.apache.commons.logging.impl.LogKitLogger
-dontwarn org.apache.commons.logging.impl.ServletContextCleaner
-dontwarn org.apache.commons.logging.jakarta.ServletContextCleaner
-dontwarn org.jboss.vfs.**

# The system WebView JNI bridge resolves Java classes and callbacks by name.
-keep class ca.weblite.webview.** { *; }

# Signature-polymorphic MethodHandle calls are resolved by the JVM at runtime.
-dontwarn com.conamobile.pdfkmp.viewer.TrackpadMagnify_jvmKt
-dontwarn org.apache.pdfbox.io.IOUtils

# Optional backends of kotlin-logging and Ktor OpenAPI. MCP uses neither Logback nor JWT.
-dontwarn io.github.oshai.kotlinlogging.logback.**
-dontwarn com.oracle.svm.core.annotate.**
-dontwarn io.ktor.server.auth.jwt.JWTAuthenticationProvider
