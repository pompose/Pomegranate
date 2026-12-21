# Desktop release packaging

`./kotlin do packageDesktop -m desktopApp` shrinks and obfuscates the desktop runtime with ProGuard, imports the Compose 1.12.1 defaults and dependency consumer/service rules, then calls JDK `jpackage`.

Installers are written to `desktopApp/build/release/desktop/{dmg,msi,deb}`. `PACKAGE_FORMAT=app-image` writes a portable application with its Java runtime to `desktopApp/build/release/desktop/app`.

The release task selects Java modules in `runtimeModules`, including providers loaded through reflection and service discovery. `jlinkOptions` retains English and Chinese locale data and omits extra editor fonts from JetBrains Runtime. When adding languages or fonts, update the filters and the runtime smoke test.

For macOS arm64, Windows x64 and Linux x64, `DesktopTarget` filters platform-specific resources in known JARs and checks the required files after ProGuard. Other hosts keep all native variants. The app uses the English single-line OCR model. Windows releases bundle the LSTM engine with Leptonica statically linked. macOS and Linux use system libraries. If OCR starts using orientation or script detection, restore `tessdata/osd.traineddata`.

Environment variables:

- `POMEGRANATE_WINDOWS_OCR_DLL`: absolute path to the x64 DLL built by `python build-plugins/ocr/build.py windows` with MinGW-w64. Without it, local Windows builds use the original Tess4J and Lept4J DLLs.
- `PACKAGE_VERSION`: numeric installer version; defaults to the catalog's `versionName`.
- `PACKAGE_FORMAT`: `dmg`, `msi`, `deb` or `app-image`; takes precedence over `PACKAGE_EXTENSION`.
- `PACKAGE_EXTENSION`: CI's installer format; defaults to the host's installer format.
- `JPACKAGE_JAVA_HOME`: full JDK containing `jpackage` and `jmods`; falls back to `JAVA_HOME`, then the build JVM. Use JDK 21 to match CI.

Run packaging on its target OS. Windows requires WiX. Linux x64 uses `strip` from binutils on the staged application image before building the DEB with the system packaging tools. The task does not sign, upload or publish installers.

Run `python .github/scripts/verify_desktop_runtime.py` with `JAVA_HOME` set to the packaging JDK after building the Linux DEB or a Windows or macOS app image. The script adds a Java launcher to a temporary copy of the packaged runtime and checks locale data, fonts, application loading and OCR on Windows and Linux. Linux requires the system Tesseract library (`libtesseract5` on Ubuntu).

macOS packaging requires Xcode Command Line Tools and a JDK with JNI headers. Test notifications from the packaged `.app` so macOS can associate permission with its bundle identifier. Running the main class directly from the IDE has no app bundle.
