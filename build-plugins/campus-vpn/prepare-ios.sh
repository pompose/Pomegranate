#!/bin/bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
source "$here/common.sh"
arch=arm64
case "$PLATFORM_NAME" in
    iphoneos) target=arm64-apple-ios16.0; ssl_target=ios64-xcrun ;;
    iphonesimulator) target=arm64-apple-ios16.0-simulator; ssl_target=iossimulator-arm64-xcrun ;;
    macosx)
        arch=$(uname -m)
        target=$arch-apple-macos12.0
        ssl_target=darwin64-$arch-cc
        ;;
    *) echo "Unsupported platform $PLATFORM_NAME" >&2; exit 1 ;;
esac
output="$DERIVED_FILE_DIR/CampusOpenConnect"
if [[ "$PLATFORM_NAME" == macosx && -n ${POM_PREBUILT_TUNNEL:-} ]]; then
    mkdir -p "$output/Headers"
    cp "$POM_PREBUILT_TUNNEL/Headers/openconnect.h" "$output/Headers/"
    cp "$POM_PREBUILT_TUNNEL/libopenconnect-all.a" "$output/"
    exit 0
fi
sdk=$(xcrun --sdk "$PLATFORM_NAME" --show-sdk-path)
work="$archives/$target-$(xcrun --sdk "$PLATFORM_NAME" --show-sdk-version)"
mkdir -p "$work" "$output/Headers"
cd "$work"
# Build the same SSL version as OpenConnectKit 9.21.3. Keep the two SDK slices separate.
ssl=openssl-3.6.5
unpack "https://github.com/openssl/openssl/releases/download/$ssl/$ssl.tar.gz" \
    a2157c2830efdec3788939b00c9b0638306d3f0bbb76dc4832ee503bb397df98 "$ssl"
unset CC CXX CPP CFLAGS LDFLAGS AR RANLIB LD LIBTOOL ARFLAGS ARCHS CURRENT_ARCH OBJECT_FILE_DIR STRIP_STYLE MAKEFLAGS
export SDKROOT="$sdk"
if [[ ! -f $ssl/.campus-built ]]; then
    (cd "$ssl"
     ./Configure "$ssl_target" -Os "--target=$target" no-shared no-tests no-apps no-docs no-module no-engine no-quic no-sm2-precomp
     make -j6 build_libs
     touch .campus-built)
fi

prepare_openconnect
(cd "$oc"
 # Network extensions use an existing socketpair. No script, subprocess or external browser.
 cat > ios-extension.h <<'EOF'
#include <unistd.h>
#include <errno.h>
#define fork() (errno = ENOTSUP, -1)
#define execl(...) (errno = ENOTSUP, -1)
#define execv(...) (errno = ENOTSUP, -1)
EOF
 export CC="clang -target $target -isysroot $sdk"
 export CFLAGS="-Os" LIBXML2_CFLAGS="-I$sdk/usr/include/libxml2" LIBXML2_LIBS="-lxml2"
 ac_cv_func_posix_spawn=no ac_cv_func_strchrnul=no ./configure "${oc_options[@]}" --host="${arch/arm64/aarch64}-apple-darwin" --with-openssl="$work/$ssl"
 make -j6 CPPFLAGS="-include $PWD/ios-extension.h" libopenconnect.la)
cp "$oc/openconnect.h" "$output/Headers/"
# Do not nest libtool's static dependency archives inside the Xcode library.
xcrun libtool -static -no_warning_for_no_symbols -o "$output/libopenconnect-all.a" \
    "$oc"/libopenconnect_la-*.o "$oc"/json/libopenconnect_la-json.o "$ssl/libssl.a" "$ssl/libcrypto.a"
