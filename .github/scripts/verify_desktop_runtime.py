"""Run smoke tests with the shipped modules, fonts and JVM, including the stripped Linux libraries."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

desktop = Path('desktopApp/build/release/desktop')
jdk = Path(os.environ['JAVA_HOME'])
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
        runtime = image / 'runtime'
    else:
        image = desktop / ('app/com.chow.pomegranate' if windows else 'app/com.chow.pomegranate.app/Contents')
        source = image / ('runtime' if windows else 'runtime/Contents/Home')
        runtime = work / 'runtime'
        shutil.copytree(source, runtime, symlinks=True)

    # jpackage strips the command-line launcher. Add it only to our temporary copy.
    (runtime / 'bin').mkdir(exist_ok=True)
    launcher = runtime / 'bin' / java
    shutil.copy2(jdk / 'bin' / java, launcher)
    jar = image / 'app/pomegranate.jar'
    tests = [Path('build-plugins/desktop-package/smoke/RuntimeSmoke.java')]
    if windows or sys.platform == 'linux':
        tests.append(Path('build-plugins/ocr/windows/OcrSmoke.java'))
    subprocess.run(['javac', '-proc:none', '-encoding', 'UTF-8', '-d', work, '-cp', jar, *tests], check=True)
    for test in tests:
        subprocess.run([launcher, '-Djava.awt.headless=true', '-cp', os.pathsep.join(map(str, (work, jar))),
                        test.stem, runtime], check=True, timeout=60)
