"""Use the same inputs for selecting prebuilds and matching release caches."""
import hashlib
import json
import os
from pathlib import Path
import platform
import subprocess
import sys

VPN = 'build-plugins/campus-vpn/'
OCR = 'build-plugins/ocr/'
COMMON = ['common.sh', 'array-framing.patch', 'tunnel-result.h']
DESKTOP = COMMON + ['build-desktop.sh', 'desktop-records.h', 'desktop-stats.patch', 'flows.h']
INPUTS = {
    'android-ocr': [OCR + 'build.py', OCR + 'android/CMakeLists.txt'],
    'windows-ocr': [OCR + 'build.py', OCR + 'windows/CMakeLists.txt', OCR + 'windows/tess4j.def'],
    'android-vpn': [VPN + f for f in COMMON + ['build.sh', 'flows.h', 'tunnel.c']],
    'macos-extension': [VPN + f for f in COMMON + ['prepare-ios.sh']],
    **{os_name + '-vpn': [VPN + f for f in DESKTOP] for os_name in ('linux', 'windows', 'macos')},
}
SHARED = ['.github/actions/native/action.yml', '.github/scripts/native_cache.py']
OUTPUTS = {
    'android-ocr': ['build/ocr/android-libs'],
    'windows-ocr': ['build/ocr/libtesseract555.dll'],
    'android-vpn': ['androidApp/build/campusvpn', 'androidApp/build/campusvpn-assets'],
    'macos-extension': ['build/campusvpn/prebuilt/CampusOpenConnect'],
    'linux-vpn': ['build/campusvpn/client-Linux'],
    'windows-vpn': ['build/campusvpn/client-Windows'],
    'macos-vpn': ['build/campusvpn/client-Darwin'],
}


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def matrix(changed):
    runners = {'android': 'ubuntu-latest', 'macos': 'macos-26', 'linux': 'ubuntu-24.04', 'windows': 'ubuntu-24.04'}
    return [{'target': target, 'runner': runners[target.split('-')[0]]}
            for target, inputs in INPUTS.items()
            if changed is None or changed.intersection(inputs + SHARED)]


def toolchain(target):
    versions = [platform.system(), platform.machine()]
    if target.startswith('macos'):
        versions += [command('xcodebuild', '-version'), command('xcrun', '--sdk', 'macosx', '--show-sdk-version'),
                     command('clang', '--version')]
    elif target.startswith('android'):
        versions.append((Path(os.environ['ANDROID_HOME']) / 'ndk/28.2.13676358/source.properties').read_text())
    elif target.startswith('windows'):
        versions.append(command('dpkg-query', '-W', 'g++-mingw-w64-x86-64-posix',
                                'gcc-mingw-w64-x86-64-posix', 'mingw-w64-x86-64-dev', 'binutils-mingw-w64-x86-64'))
    else:
        versions += [command('gcc', '--version'), command('dpkg-query', '-W', 'libxml2-dev', 'libssl-dev', 'zlib1g-dev')]
    if target.endswith('ocr'):
        versions.append(command('cmake', '--version'))
    return versions


def cache_key(target, versions):
    digest = hashlib.sha256(json.dumps(versions).encode())
    for name in SHARED + INPUTS[target]:
        digest.update(name.encode())
        digest.update(hashlib.sha256(Path(name).read_bytes()).digest())
    return f'native-{target}-{digest.hexdigest()}'


if __name__ == '__main__':
    target = sys.argv[1]
    if target == 'plan':
        before = os.environ.get('BEFORE')
        changes = None
        if before and before != '0' * 40:
            changes = set(command('git', 'diff', '--name-only', before, 'HEAD').splitlines())
        jobs = matrix(changes)
        print('jobs=' + json.dumps(jobs))
    else:
        print('key=' + cache_key(target, toolchain(target)))
        print('paths<<EOF', *OUTPUTS[target], 'EOF', sep='\n')
