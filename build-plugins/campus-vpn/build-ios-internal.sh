#!/bin/bash
# Export locally for internal TestFlight only. Never submit or upload the archive.
set -euo pipefail
cd "$(dirname "$0")/../.."
root="$PWD"
out="$root/build/campusvpn/ios-distribution"
mkdir -p "$out"
run=$(mktemp -d "$out/internal.XXXXXXXX")
archive="$run/Pomegranate.xcarchive"
app="$archive/Products/Applications/Pomegranate.app"

# A team without registered devices cannot create development profiles.
# Supply each target's entitlements before Xcode applies distribution signing.
xcodebuild archive -project iosApp/module.xcodeproj -scheme iosApp \
    -destination 'generic/platform=iOS' -configuration Release CODE_SIGNING_ALLOWED=NO \
    -derivedDataPath "$out/DerivedData" -archivePath "$archive"
for target in TodayWidget CampusTunnel Pomegranate; do
    case "$target" in
        TodayWidget) bundle="$app/PlugIns/TodayWidget.appex"; caps=Today ;;
        CampusTunnel) bundle="$app/PlugIns/CampusTunnel.appex"; caps=CampusVPN ;;
        Pomegranate) bundle="$app"; caps=CampusVPN ;;
    esac
    codesign --force --sign - --timestamp=none --entitlements "iosApp/$caps.entitlements" "$bundle"
done

python3 - "$run/ExportOptions.plist" <<'PY'
import plistlib
import re
import sys
from pathlib import Path

config = Path("iosApp/Configuration/Config.xcconfig").read_text()
team = re.search(r"^TEAM_ID\s*=\s*([A-Z0-9]{10})\b", config, re.M)
if not team:
    sys.exit("Set TEAM_ID in iosApp/Configuration/Config.xcconfig")
with open(sys.argv[1], "wb") as file:
    plistlib.dump(dict(method="app-store-connect", destination="export", teamID=team[1],
                       signingStyle="automatic", testFlightInternalTestingOnly=True,
                       manageAppVersionAndBuildNumber=False, uploadSymbols=False), file)
PY
xcodebuild -exportArchive -archivePath "$archive" -exportOptionsPlist "$run/ExportOptions.plist" \
    -exportPath "$run/out" -allowProvisioningUpdates

# Verify the actual distribution signatures, not the intermediate archive.
ipa="$run/out/Pomegranate.ipa"
ditto -x -k "$ipa" "$run/check"
app="$run/check/Payload/Pomegranate.app"
for bundle in "$app" "$app/PlugIns/CampusTunnel.appex" "$app/PlugIns/TodayWidget.appex"; do
    codesign --verify --strict "$bundle"
    caps="$run/$(basename "$bundle").caps"
    codesign -d --entitlements - "$bundle" > "$caps"
    grep -Fq 'group.com.chow.pomegranate' "$caps" || { echo "Missing App Group in $bundle" >&2; exit 1; }
    if [[ "$bundle" != */TodayWidget.appex ]]; then
        grep -Fq 'packet-tunnel-provider' "$caps" || { echo "Missing Packet Tunnel in $bundle" >&2; exit 1; }
    fi
done
echo "Internal TestFlight IPA: $ipa"
