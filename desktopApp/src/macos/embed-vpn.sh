#!/bin/bash
# Stage a separate app for development or Developer ID signing. Never modify the Gradle-built app.
set -euo pipefail
dest="$TARGET_BUILD_DIR/$CONTENTS_FOLDER_PATH"
for dir in MacOS Resources app runtime; do
    ditto "$POM_APP/Contents/$dir" "$dest/$dir"
done
ext=com.chow.pomegranate.MacCampusTunnel.systemextension
ditto "$BUILT_PRODUCTS_DIR/$ext" "$dest/Library/SystemExtensions/$ext"

mkdir -p "$dest/Frameworks"
bridge="$dest/Frameworks/libCampusVPN.dylib"
xcrun swiftc -O -emit-library -target "$(uname -m)-apple-macos$MACOSX_DEPLOYMENT_TARGET" \
    "$SRCROOT/MacVPN.swift" "$POM_ROOT/iosApp/src/CampusVPN.swift" -o "$bridge"
if [[ ${CODE_SIGNING_ALLOWED:-NO} == YES ]]; then
    codesign --force --timestamp=none --sign "$EXPANDED_CODE_SIGN_IDENTITY" "$bridge"
fi
