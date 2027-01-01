"""Build the release OCR libraries from pinned sources in an isolated directory."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
ANDROID_TASK = Path('androidApp/build/outputs')
OUTPUT = Path('build/ocr').resolve()
LIBS = ('jpeg', 'pngx', 'leptonica', 'tesseract')


def run(*args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def unpack(work, archives, name, repo, version, digest):
    archive = (archives or work) / (name + '.tar.gz')
    if not archives:
        url = f'https://codeload.github.com/{repo}/tar.gz/refs/tags/{version}'
        run('curl', '-fsSL', '--retry', '3', '-o', archive, url)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != digest:
        raise ValueError(f'Unexpected source archive for {repo} {version}')
    run('tar', '-xzf', archive, '-C', work)


def build(work, platform, *options):
    out = work / 'build'
    run('cmake', '-S', ROOT / platform, '-B', out, '-DCMAKE_BUILD_TYPE=Release',
        f'-DSOURCES={work.as_posix()}', *options)
    run('cmake', '--build', out, '--parallel', str(min(8, os.cpu_count() or 2)))
    return out


def android(work, archives, aar=None, libraries_dir=None):
    if 'module = "cz.adaptech.tesseract4android:tesseract4android", version = "4.9.0"' not in Path('gradle/libs.versions.toml').read_text():
        raise ValueError('Review Tesseract4Android JNI and update the pinned sources')
    if aar:
        if hashlib.sha256(aar.read_bytes()).hexdigest() != 'bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a':
            raise ValueError('Unexpected Tesseract4Android AAR')
    else:
        apk, = ANDROID_TASK.glob('apk/release/*-unsigned.apk')
    sdk = Path(os.environ['ANDROID_HOME'])
    ndk = sdk / 'ndk/28.2.13676358'
    tools, = (ndk / 'toolchains/llvm/prebuilt').glob('*/bin')

    def symbols(path, kind):
        lines = subprocess.check_output([tools / 'llvm-nm', '-D', kind, path], text=True)
        return {line.split()[-1] for line in lines.splitlines() if line.strip()}

    # Keep the Java ABI and all symbols referenced across the four original DSOs.
    libraries = {name: Path('lib/arm64-v8a') / f'lib{name}.so' for name in LIBS}
    with ZipFile(aar or apk) as original:
        for path in libraries.values():
            entry = 'jni/arm64-v8a/' + path.name if aar else path.as_posix()
            (work / path).parent.mkdir(parents=True, exist_ok=True)
            (work / path).write_bytes(original.read(entry))
    imports = set().union(*(symbols(work / path, '--undefined-only') for path in libraries.values()))
    jni_exports = {}
    for name, path in libraries.items():
        exports = symbols(work / path, '--defined-only')
        jni_exports[name] = {s for s in exports if s.startswith(('Java_', 'JNI_'))}
        keep = jni_exports[name] | (exports & imports)
        (work / f'{name}.map').write_text('{ global: ' + '; '.join(sorted(keep)) + '; local: *; };\n')

    # Match the actual APK's JNI and inter-library ABI even on a cache hit.
    abi = hashlib.sha256(b''.join((work / f'{name}.map').read_bytes() for name in LIBS)).hexdigest()
    reusable = (not aar and libraries_dir and (libraries_dir / 'abi').is_file()
                and (libraries_dir / 'abi').read_text() == abi
                and all((libraries_dir / path.name).is_file() for path in libraries.values()))
    if reusable:
        print('Reusing Android OCR libraries')
        for path in libraries.values():
            shutil.copyfile(libraries_dir / path.name, work / path)
    else:
        print('Building Android OCR libraries')
        unpack(work, archives, 'android', 'adaptech-cz/Tesseract4Android', '4.9.0',
               '4569f9093d641d13188ba2dd36a74396661eaa3f9e44637ff1cac9a36076a20e')

        # Clear() still releases the current image. Only the old classifier is absent.
        jni = work / 'Tesseract4Android-4.9.0/tesseract4android/src/main/cpp/tesseract/tessbaseapi.cpp'
        source = jni.read_text()
        call = 'nat->api.ClearAdaptiveClassifier();'
        if source.count(call) != 1:
            raise ValueError('Unexpected legacy JNI implementation')
        jni.write_text(source.replace(call, '/* LSTM has no adaptive classifier. */'))

        out = build(work, 'android', f'-DCMAKE_TOOLCHAIN_FILE={ndk}/build/cmake/android.toolchain.cmake',
                    '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-30',
                    '-DANDROID_STL=c++_static', '-DCMAKE_POLICY_VERSION_MINIMUM=3.5')
        for name, path in libraries.items():
            lib, = out.glob(f'native/*/{path.name}')
            run(tools / 'llvm-strip', '--strip-unneeded', lib, '-o', work / path)
    for name, path in libraries.items():
        if not jni_exports[name] <= symbols(work / path, '--defined-only'):
            raise ValueError(f'Missing JNI exports in {path}')

    if aar:
        libraries_dir.mkdir(parents=True, exist_ok=True)
        for path in libraries.values():
            shutil.copyfile(work / path, libraries_dir / path.name)
        (libraries_dir / 'abi').write_text(abi)
        return

    # Update just these entries before signing. Preserve the original DEX and resources.
    raw = work / 'raw.apk'
    shutil.copyfile(apk, raw)
    run('zip', '-q', '-0', raw, *libraries.values(), cwd=work)
    run(sdk / 'build-tools/37.0.0/zipalign', '-f', '-P', '16', '4', raw, OUTPUT / 'release-unsigned.apk')


def windows(work, archives):
    unpack(work, archives, 'windows', 'tesseract-ocr/tesseract', '5.5.5',
           'b02cf6f37cfc95be5bf7e4b2d39e51997b1ac41f7beb4e2bd16777bb67561c79')
    unpack(work, archives, 'lept', 'DanBloomberg/leptonica', '1.87.0',
           'fa2b40c5caea96d1bb93a97486262aed8731b69ce25a84a6bf5d25323e33f631')
    out = build(work, 'windows', '-DCMAKE_SYSTEM_NAME=Windows',
                '-DCMAKE_C_COMPILER=x86_64-w64-mingw32-gcc',
                '-DCMAKE_CXX_COMPILER=x86_64-w64-mingw32-g++')
    shutil.copyfile(out / 'libtesseract555.dll', OUTPUT / 'libtesseract555.dll')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('platform', choices=('android', 'windows'))
    parser.add_argument('--archives', type=Path, help='Use locally downloaded source archives')
    parser.add_argument('--android-aar', type=Path, help='Prebuild OCR from the pinned AAR instead of packaging an APK')
    parser.add_argument('--android-libs', type=Path, help='Prebuilt OCR library directory')
    args = parser.parse_args()
    if args.android_aar and not args.android_libs:
        parser.error('--android-aar requires --android-libs')
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as directory:
        if args.platform == 'android':
            android(Path(directory), args.archives, args.android_aar, args.android_libs)
        else:
            windows(Path(directory), args.archives)
