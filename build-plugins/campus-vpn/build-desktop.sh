#!/usr/bin/env bash
# Build a standalone client for the packaged desktop app. Windows x64 is cross-built like OCR.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
source "$here/common.sh"
platform=${1:-$(uname -s)}
work="$archives/desktop-$platform-$(uname -m)"
out="$archives/client-$platform"
mkdir -p "$work" "$out/licenses"
cd "$work"
# OpenConnect delegates interface and split-route configuration to this separate project.
revision=ce9e961bd0f6b867e1c7c35f78f6fb973f6ff101
scripts=vpnc-scripts-$revision
fetch "https://gitlab.com/openconnect/vpnc-scripts/-/archive/$revision/$scripts.tar.gz" \
    4c50aedfcabf5d8ef3219a06fc8797790d370cd317e6f6da0064be75a0ce77c0
script=vpnc-script
if [[ $platform == Windows ]]; then script=vpnc-script-win.js; fi
tar -xOf "$archives/$scripts.tar.gz" "$scripts/$script" > "$out/$script"
tar -xOf "$archives/$scripts.tar.gz" "$scripts/COPYING" > "$out/licenses/vpnc-scripts.txt"
if [[ $platform != Windows ]]; then chmod 755 "$out/$script"; fi
client=openconnect
ssl=openssl-3.5.10
case "$platform" in
    Darwin) ssl_target=darwin64-$(uname -m)-cc ;;
    Windows) ssl_target=mingw64; client=openconnect.exe ;;
    Linux) ;;
    *) echo "Unsupported desktop system: $platform" >&2; exit 1 ;;
esac
if [[ $platform != Linux ]]; then
    unpack "https://github.com/openssl/openssl/releases/download/$ssl/$ssl.tar.gz" \
        809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03 "$ssl"
    if [[ ! -f $ssl/.campus-built ]]; then
        (cd "$ssl"
         if [[ $platform == Windows ]]; then export CROSS_COMPILE=x86_64-w64-mingw32-; fi
         ./Configure "$ssl_target" -Os no-shared no-tests no-module no-docs no-apps no-engine no-quic no-sm2-precomp
         make -j6 build_libs
         touch .campus-built)
    fi
    export OPENSSL_CFLAGS="-I$work/$ssl/include" OPENSSL_LIBS="-L$work/$ssl -lssl -lcrypto"
    cp "$ssl/LICENSE.txt" "$out/licenses/$ssl.txt"
fi
case "$platform" in
    Darwin)
        export LIBXML2_CFLAGS="-I$(xcrun --sdk macosx --show-sdk-path)/usr/include/libxml2" LIBXML2_LIBS="-lxml2"
        export LDFLAGS="-Wl,-dead_strip"
        ;;
    Linux)
        export LIBXML2_CFLAGS="$(pkg-config --cflags libxml-2.0)" LIBXML2_LIBS="$(pkg-config --libs libxml-2.0)"
        ;;
    Windows)
        export CC=x86_64-w64-mingw32-gcc AR=x86_64-w64-mingw32-ar RANLIB=x86_64-w64-mingw32-ranlib
        export LDFLAGS="-static -Wl,--gc-sections"
        export OPENSSL_LIBS="$OPENSSL_LIBS -lcrypt32 -lws2_32 -lgdi32 -lbcrypt"
        zlib=zlib-1.3.2
        unpack "https://zlib.net/fossils/$zlib.tar.gz" \
            bb329a0a2cd0274d05519d61c667c062e06990d72e125ee2dfa8de64f0119d16 "$zlib"
        (cd "$zlib" && make -j6 -f win32/Makefile.gcc PREFIX=x86_64-w64-mingw32- libz.a)
        export ZLIB_CFLAGS="-I$work/$zlib" ZLIB_LIBS="-L$work/$zlib -lz"
        unpack_xml
        if [[ ! -f $xml/.libs/libxml2.a ]]; then
            (cd "$xml"
             ./configure --host=x86_64-w64-mingw32 --disable-shared --enable-static --without-iconv \
                --without-python --without-lzma --without-zlib --without-icu --without-readline
             make -j6 libxml2.la)
        fi
        export LIBXML2_CFLAGS="-DLIBXML_STATIC -I$work/$xml/include" LIBXML2_LIBS="-L$work/$xml/.libs -lxml2 -lws2_32"
        oc_options+=(--host=x86_64-w64-mingw32)
        cp "$zlib/LICENSE" "$out/licenses/$zlib.txt"
        cp "$xml/Copyright" "$out/licenses/$xml.txt"
        ;;
esac
prepare_openconnect
(cd "$oc"
 tar -xOf "$archives/$oc.tar.gz" "$oc/mainloop.c" > mainloop.c
 tar -xOf "$archives/$oc.tar.gz" "$oc/main.c" > main.c
 cp "$here/flows.h" "$here/desktop-records.h" .
 patch -s -f -F 0 -p1 < "$here/desktop-stats.patch"
 CFLAGS="-Os -DPOM_DESKTOP" ./configure "${oc_options[@]}" --with-openssl
 make -j6 "$client")
cp "$oc/$client" "$out/$client"
cp "$oc/COPYING.LGPL" "$out/licenses/$oc.txt"
cp "$oc/json/LICENSE" "$out/licenses/json-parser.txt"
if [[ $platform == Windows ]]; then
    x86_64-w64-mingw32-strip "$out/$client"
    # Upstream's Windows loader looks only beside openconnect.exe.
    fetch https://www.wintun.net/builds/wintun-0.14.1.zip \
        07c256185d6ee3652e09fa55c0b673e2624b565e02c4b9091c79ca7d2f24ef51
    unzip -p "$archives/wintun-0.14.1.zip" wintun/bin/amd64/wintun.dll > "$out/wintun.dll"
    unzip -p "$archives/wintun-0.14.1.zip" wintun/LICENSE.txt > "$out/licenses/wintun.txt"
else
    strip "$out/$client"
    if [[ $platform == Darwin ]]; then codesign --force --sign - "$out/$client"; fi
    "$out/$client" --version
fi
