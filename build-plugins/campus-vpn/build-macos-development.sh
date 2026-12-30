#!/bin/bash
# Run after :desktopApp:createReleaseDistributable. Xcode handles development profiles.
set -euo pipefail
cd "$(dirname "$0")/../.."
app=desktopApp/build/compose/binaries/main-release/app/com.chow.pomegranate.app
[[ -d $app ]] || { echo "Run :desktopApp:createReleaseDistributable first" >&2; exit 1; }
out="$PWD/build/campusvpn/macos-development"
version=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Contents/Info.plist")
xcodebuild -project desktopApp/src/macos/CampusVPN.xcodeproj -target DesktopHost \
    -sdk macosx -arch "$(uname -m)" -configuration Debug -allowProvisioningUpdates \
    SYMROOT="$out/products" OBJROOT="$out/intermediates" \
    MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$version" build
bundle="$out/products/Debug/com.chow.pomegranate.app"
extension="$bundle/Contents/Library/SystemExtensions/com.chow.pomegranate.MacCampusTunnel.systemextension"
codesign --verify --strict --deep "$bundle"
codesign --verify --strict "$extension"
codesign --verify --strict "$bundle/Contents/Frameworks/libCampusVPN.dylib"
for target in "$bundle" "$extension"; do
    test -s "$target/Contents/embedded.provisionprofile"
    caps=$(codesign -d --entitlements - "$target" 2>/dev/null)
    grep -Fq 'packet-tunnel-provider' <<<"$caps"
    if [[ $target == "$bundle" ]]; then
        grep -Fq 'com.apple.developer.system-extension.install' <<<"$caps"
    fi
done
echo "Signed macOS development app: $bundle"
