"""Sign the staged macOS app from the inside out, then notarize the single release DMG."""
import base64
import contextlib
import datetime
import hashlib
import json
import os
from pathlib import Path
import plistlib
import re
import secrets
import ssl
import subprocess
import sys
import tempfile
from zipfile import ZipFile

HOST = 'com.chow.pomegranate'
TUNNEL = HOST + '.MacCampusTunnel'
APP = Path('build/campusvpn/macos-release/products/Release') / (HOST + '.app')
DMG = Path('desktopApp/build/compose/binaries/main-release/dmg/Pomegranate.dmg')
CAPABILITY = 'com.apple.developer.networking.networkextension'
INSTALL = 'com.apple.developer.system-extension.install'
PROVIDER = 'packet-tunnel-provider-systemextension'
JVM = {
    # Extra jpackage exceptions are incompatible with system extension hosts.
    'com.apple.security.cs.allow-jit': True,
}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def run(*args, capture=False):
    # Do not include arguments in exceptions. Some security commands take passwords.
    proc = subprocess.run(args, stdout=subprocess.PIPE if capture else None)
    require(proc.returncode == 0, f'{args[0]} failed (exit {proc.returncode})')
    return proc.stdout


def take(name):
    value = os.environ.pop(name, '')
    require(value, f'Missing {name} in the macos-release environment')
    return value


def decode(name, file):
    file.write_bytes(base64.b64decode(take(name), validate=True))


def team_id():
    config = Path('iosApp/Configuration/Config.xcconfig').read_text()
    match = re.search(r'^TEAM_ID\s*=\s*([A-Z0-9]{10})\b', config, re.M)
    require(match, 'Missing Apple development team')
    return match[1]


def capabilities(profile, identifier, team, cert):
    app_id = team + '.' + identifier
    ent = profile['Entitlements']
    require('OSX' in profile['Platform'] and profile.get('ProvisionsAllDevices')
            and not profile.get('ProvisionedDevices'), 'Expected a Developer ID macOS profile')
    require(team in profile['TeamIdentifier'] and ent.get('com.apple.application-identifier') == app_id,
            f'Profile does not match {identifier} or team')
    require(profile['ExpirationDate'] > datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None),
            f'Expired profile for {identifier}')
    require(cert in profile['DeveloperCertificates'], f'Certificate not authorized for {identifier}')
    require(PROVIDER in ent.get(CAPABILITY, []), f'Missing Developer ID packet tunnel capability for {identifier}')
    result = {
        'com.apple.application-identifier': app_id,
        'com.apple.developer.team-identifier': team,
        'com.apple.security.application-groups': [team + '.' + HOST + '.vpn'],
        CAPABILITY: [PROVIDER],
    }
    if identifier == HOST:
        require(ent.get(INSTALL), 'Host profile must allow system extension installation')
        result.update(JVM)
        result[INSTALL] = True
    else:
        result.update({'com.apple.security.app-sandbox': True, 'com.apple.security.network.client': True})
    return result


@contextlib.contextmanager
def signing_keychain(work, team):
    keychain = work / 'signing.keychain-db'
    password = secrets.token_urlsafe(32)
    p12 = work / 'identity.p12'
    decode('MACOS_CERTIFICATE_BASE64', p12)
    p12_password = take('MACOS_CERTIFICATE_PASSWORD')
    previous = run('security', 'list-keychains', '-d', 'user', capture=True).decode().splitlines()
    previous = [line.strip().strip('"') for line in previous if line.strip()]
    run('security', 'create-keychain', '-p', password, keychain)
    try:
        run('security', 'set-keychain-settings', '-lut', '3600', keychain)
        run('security', 'unlock-keychain', '-p', password, keychain)
        run('security', 'import', p12, '-k', keychain, '-P', p12_password, '-T', '/usr/bin/codesign')
        p12.unlink()
        run('security', 'set-key-partition-list', '-S', 'apple-tool:,apple:,codesign:',
            '-s', '-k', password, keychain, capture=True)
        run('security', 'list-keychains', '-d', 'user', '-s', keychain, *previous)
        identities = run('security', 'find-identity', '-v', '-p', 'codesigning', keychain, capture=True).decode()
        matches = re.findall(r'([A-Fa-f0-9]{40}) "Developer ID Application: [^"]+ \(' + team + r'\)"', identities)
        require(len(matches) == 1, 'Expected one valid Developer ID Application identity for this team')
        pem = run('security', 'find-certificate', '-c', 'Developer ID Application:', '-p', keychain, capture=True)
        cert = ssl.PEM_cert_to_DER_cert(pem.decode().strip())
        yield matches[0], cert
    finally:
        run('security', 'delete-keychain', keychain)
        run('security', 'list-keychains', '-d', 'user', '-s', *previous)


def sign_jars(folder, work, sign):
    # JNI libraries extracted at runtime must have the same team as the executable.
    # Rewrite before AOT training, since the cache records JAR sizes and timestamps.
    # jkeychain ships a universal Mach-O under a .so name alongside other platforms' libraries.
    required = {'libsqliteJni.dylib', 'libwebview.dylib', 'libjnidispatch.jnilib', 'osxkeychain.so'}
    for jar in folder.glob('*.jar'):
        with ZipFile(jar) as original:
            names = {name for name in original.namelist()
                     if (name.endswith(('.dylib', '.jnilib')) or Path(name).name == 'osxkeychain.so')
                     and not name.startswith('libskiko-')}
            if not names:
                continue
            staged = jar.with_suffix('.signed')
            with ZipFile(staged, 'w') as output:
                for item in original.infolist():
                    data = original.read(item)
                    if item.filename in names:
                        file = work / Path(item.filename).name
                        file.write_bytes(data)
                        sign(file)
                        run('codesign', '--verify', '--strict', file)
                        data = file.read_bytes()
                        required.discard(file.name)
                    output.writestr(item, data)
        staged.replace(jar)
    require(not required, f'Missing JVM native libraries: {sorted(required)}')


def libraries(work):
    with signing_keychain(work, team_id()) as (identity, _):
        def sign(file):
            run('codesign', '--force', '--sign', identity, '--timestamp', '--options', 'runtime', file)
        sign_jars(APP / 'Contents/app', work, sign)


def train():
    # Compose applies ad hoc signatures during jpackage, so Developer ID signing must
    # follow jpackage. Retrain on the final JARs without any signing secrets present.
    folder = APP / 'Contents/app'
    cfg = folder / (HOST + '.cfg')
    original = cfg.read_text()
    option = 'java-options=-XX:AOTCache=$APPDIR/app.aot'
    require(original.count(option) == 1, 'Unexpected AOT configuration')
    cache = folder / 'app.aot'
    cache.unlink(missing_ok=True)
    try:
        cfg.write_text(original.replace(option, 'java-options=-XX:AOTCacheOutput=$APPDIR/app.aot') +
                       '\njava-options=-Dcompose.aot.training-run=true\n')
        run(APP / 'Contents/MacOS' / HOST)
        require(cache.stat().st_size > 0, 'Failed to rebuild macOS AOT cache')
    finally:
        cfg.write_text(original)


def sign_app(app, sign, host_caps, tunnel_caps):
    contents = app / 'Contents'
    extension = contents / 'Library/SystemExtensions' / (TUNNEL + '.systemextension')
    runtime = contents / 'runtime'
    java = runtime / 'Contents/Home'
    for file in sorted(java.rglob('*.dylib')):
        if not file.is_symlink():
            sign(file)
    for file in sorted((java / 'bin').iterdir()):
        if not file.is_symlink() and file.is_file():
            sign(file, JVM)
    sign(java / 'lib/jspawnhelper')
    sign(runtime)
    for file in sorted((contents / 'app').glob('*.dylib')):
        sign(file)
        digest = file.with_suffix('.dylib.sha256')
        if digest.exists():
            digest.write_text(hashlib.sha256(file.read_bytes()).hexdigest())
    sign(contents / 'app/campus-vpn/openconnect')
    sign(contents / 'Frameworks/libCampusVPN.dylib')
    sign(extension, tunnel_caps)
    sign(app, host_caps)
    for target in (extension, app):
        run('codesign', '--verify', '--strict', '--deep', target)


def create_dmg(app, path, work):
    source = work / 'image'
    source.mkdir()
    run('ditto', app, source / app.name)
    (source / 'Applications').symlink_to('/Applications')
    path.parent.mkdir(parents=True, exist_ok=True)
    run('hdiutil', 'create', '-ov', '-volname', 'Pomegranate', '-srcfolder', source,
        '-fs', 'HFS+', '-format', 'UDZO', path)
    run('hdiutil', 'verify', path)


def package(work):
    team = team_id()
    ext = APP / 'Contents/Library/SystemExtensions' / (TUNNEL + '.systemextension')
    info = plistlib.loads((ext / 'Contents/Info.plist').read_bytes())
    require(info['CampusVPNGroup'] == team + '.' + HOST + '.vpn', 'Invalid system extension group')
    with signing_keychain(work, team) as (identity, cert):
        def profile(bundle, identifier, secret):
            file = bundle / 'Contents/embedded.provisionprofile'
            decode(secret, file)
            data = plistlib.loads(run('security', 'cms', '-D', '-i', file, capture=True))
            return capabilities(data, identifier, team, cert)

        def sign(file, entitlements=None):
            args = ['codesign', '--force', '--sign', identity, '--timestamp', '--options', 'runtime']
            if entitlements:
                path = work / 'signing.plist'
                path.write_bytes(plistlib.dumps(entitlements))
                args.extend(['--entitlements', path])
            run(*args, file)

        host_caps = profile(APP, HOST, 'MACOS_HOST_PROFILE_BASE64')
        tunnel_caps = profile(ext, TUNNEL, 'MACOS_TUNNEL_PROFILE_BASE64')
        sign_app(APP, sign, host_caps, tunnel_caps)
        create_dmg(APP, DMG, work)
        run('codesign', '--sign', identity, '--timestamp', DMG)
        run('codesign', '--verify', '--strict', DMG)


def notarize(work):
    key = work / 'notary.p8'
    decode('MACOS_NOTARY_KEY_BASE64', key)
    auth = ['--key', key, '--key-id', take('MACOS_NOTARY_KEY_ID')]
    issuer = os.environ.pop('MACOS_NOTARY_ISSUER_ID', '')
    if issuer:
        auth.extend(['--issuer', issuer])
    result = json.loads(run('xcrun', 'notarytool', 'submit', DMG, *auth, '--wait', '--timeout', '45m',
                            '--output-format', 'json', capture=True))
    print(f"Apple notarization {result['id']}: {result['status']}", flush=True)
    if result['status'] != 'Accepted':
        report = json.loads(run('xcrun', 'notarytool', 'log', result['id'], *auth, capture=True))
        for issue in report.get('issues') or []:
            print(f"{issue['path']}: {issue['message']}")
        raise SystemExit('Apple did not accept the DMG for notarization')
    run('xcrun', 'stapler', 'staple', DMG)
    run('xcrun', 'stapler', 'validate', DMG)
    run('spctl', '--assess', '--type', 'open', '--context', 'context:primary-signature', DMG)


if __name__ == '__main__':
    os.umask(0o077)
    if sys.argv[1] == 'train':
        train()
        sys.exit(0)
    with tempfile.TemporaryDirectory(dir=os.environ.get('RUNNER_TEMP')) as tmp:
        {'libraries': libraries, 'package': package, 'notarize': notarize}[sys.argv[1]](Path(tmp))
