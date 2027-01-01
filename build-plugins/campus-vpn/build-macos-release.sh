#!/bin/bash
# Build everything before exposing any signing credentials to the runner.
set -euo pipefail
cd "$(dirname "$0")/../.."
app=desktopApp/build/compose/binaries/main-release/app/com.chow.pomegranate.app
[[ -d $app ]] || { echo "Run :desktopApp:createReleaseDistributable first" >&2; exit 1; }
out="$PWD/build/campusvpn/macos-release"
team=$(awk -F= '/^TEAM_ID[[:space:]]*=/{gsub(/[[:space:]]/, "", $2); print $2}' iosApp/Configuration/Config.xcconfig)
[[ $team =~ ^[A-Z0-9]{10}$ ]] || { echo "Missing TEAM_ID" >&2; exit 1; }
version=$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Contents/Info.plist")
xcodebuild -project desktopApp/src/macos/CampusVPN.xcodeproj -target DesktopHost \
    -sdk macosx -arch arm64 -configuration Release CODE_SIGNING_ALLOWED=NO \
    SYMROOT="$out/products" OBJROOT="$out/intermediates" TeamIdentifierPrefix="$team." \
    MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$version" \
    POM_PREBUILT_TUNNEL="${POM_PREBUILT_TUNNEL:-}" build
bundle="$out/products/Release/com.chow.pomegranate.app"
ext="$bundle/Contents/Library/SystemExtensions/com.chow.pomegranate.MacCampusTunnel.systemextension"
test -x "$ext/Contents/MacOS/com.chow.pomegranate.MacCampusTunnel"
test -s "$ext/Contents/Resources/gateway-issuer.pem"
test -s "$bundle/Contents/Frameworks/libCampusVPN.dylib"
[[ $(/usr/libexec/PlistBuddy -c 'Print :CampusVPNGroup' "$ext/Contents/Info.plist") == "$team.com.chow.pomegranate.vpn" ]]
