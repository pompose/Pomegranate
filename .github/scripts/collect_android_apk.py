"""Collect the signed APK after native library replacement and alignment."""
import os
from pathlib import Path
import shutil
from zipfile import ZipFile

apk_path = Path('build/ocr/release.apk')
abi = 'arm64-v8a'
with ZipFile(apk_path) as apk:
    abis = {name.split('/')[1] for name in apk.namelist()
            if name.startswith('lib/') and name.endswith('.so')}
if abis != {abi}:
    raise RuntimeError(f'Expected a release APK for {abi}, found native libraries for {sorted(abis)}')

Path('artifacts').mkdir(exist_ok=True)
shutil.copy2(apk_path, f"artifacts/Pomegranate-{os.environ['RELEASE_VERSION']}-android-{abi}-release.apk")
