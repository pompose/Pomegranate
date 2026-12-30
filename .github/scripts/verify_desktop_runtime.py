"""Run smoke tests with the shipped modules, fonts and JVM, including the stripped Linux libraries."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

desktop = Path('desktopApp/build/compose/binaries/main-release')
windows = sys.platform == 'win32'
java = 'java.exe' if windows else 'java'

with TemporaryDirectory() as tmp:
    work = Path(tmp)
    if sys.platform == 'linux':
        deb, = (desktop / 'deb').glob('*.deb')
        subprocess.run(['dpkg-deb', '-x', deb, work], check=True)
        image = work / 'opt/com.chow.pomegranate/lib'
        if not any(image.glob('*.desktop')):
            raise RuntimeError('Missing Linux desktop entry')
        app = image.parent / 'bin/com.chow.pomegranate'
    else:
        folder = 'com.chow.pomegranate' if windows else 'com.chow.pomegranate.app'
        # Move to an installation-like path to catch archives tied to the build directory.
        installed = work / 'Application Files' / folder
        source = desktop / 'app'
        if sys.platform == 'darwin' and 'MACOS_APP_DIR' in os.environ:
            source = Path(os.environ['MACOS_APP_DIR'])
            subprocess.run(['ditto', source / folder, installed], check=True)
            subprocess.run(['codesign', '--verify', '--deep', '--strict', installed], check=True)
        else:
            shutil.copytree(source / folder, installed, symlinks=True)
        image = installed if windows else installed / 'Contents'
        app = image / ('com.chow.pomegranate.exe' if windows else 'MacOS/com.chow.pomegranate')

    vpn = image / 'app/campus-vpn' / ('openconnect.exe' if windows else 'openconnect')
    if windows and not (vpn.parent / 'wintun.dll').is_file():
        raise RuntimeError('Missing Wintun library')
    version = subprocess.run([vpn, '--version'], check=True, capture_output=True, text=True, timeout=10)
    info = version.stdout + version.stderr
    if 'OpenConnect version v9.21' not in info or 'array' not in info:
        raise RuntimeError('Missing OpenConnect 9.21 with Array support')
    if not (image / 'app/app.aot').is_file():
        raise RuntimeError('Missing prebuilt AOT cache')
    # Require a usable cache here. Normal launches may fall back to ordinary class loading.
    env = dict(os.environ, JAVA_TOOL_OPTIONS='-XX:AOTMode=on -Dcompose.aot.training-run=true')
    subprocess.run([app], env=env, check=True, timeout=60)

    runtime = image / ('runtime/Contents/Home' if sys.platform == 'darwin' else 'runtime')
    launcher = runtime / 'bin' / java
    jar = image / 'app/pomegranate.jar'
    tests = [Path('build-plugins/desktop-package/smoke/RuntimeSmoke.java')]
    if windows or sys.platform == 'linux':
        tests.append(Path('build-plugins/ocr/windows/OcrSmoke.java'))
    subprocess.run(['javac', '-proc:none', '-encoding', 'UTF-8', '-d', work, '-cp', jar, *tests], check=True)
    for test in tests:
        subprocess.run([launcher, '-Djava.awt.headless=true', '-cp', os.pathsep.join(map(str, (work, jar))),
                        test.stem, runtime, jar.parent], check=True, timeout=60)
