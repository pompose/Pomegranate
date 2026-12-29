#!/usr/bin/env bash
# Rebuild the ARM64 Android VPN library using the project's pinned NDK.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
export ANDROID_NDK_HOME="${ANDROID_HOME:?}/ndk/28.2.13676358"
export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
tools=("$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)
export PATH="${tools[0]}:$PATH"
cc=aarch64-linux-android30-clang
command -v "$cc" >/dev/null
source "$here/common.sh"
# Recompile static dependencies when the compiler or build options change.
work="$archives/$(cat "$here/build.sh" "$here/common.sh" "$here/array-framing.patch" "$here/tunnel-result.h" | shasum -a 256 | cut -c1-12)"
out="$root/androidApp/build/campusvpn/arm64-v8a"
mkdir -p "$work" "$out"
cd "$work"

# An untrusted chain-building candidate, never a root or a server pin.
issuer=DigiCertBasicOVG2TLSCNRSA4096SHA2562022CA1.crt
fetch "https://cacerts.digicert.com/$issuer" \
    f16c99cde19ed1ace8b4fbc700e05e7eff2116fd6a22427766b251c6e8bb3ce7
perl -0777 -ne 'print join(",", unpack("C*", $_))' "$archives/$issuer" > gateway-issuer.inc

ssl=openssl-3.5.10
unpack "https://github.com/openssl/openssl/releases/download/$ssl/$ssl.tar.gz" \
    809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03 "$ssl"
unpack_xml
prepare_openconnect

size_flags=(-fPIC -Oz -ffunction-sections -fdata-sections)
flags=("${size_flags[@]}" -flto=thin)
if [[ ! -f $ssl/libssl.a || ! -f $ssl/libcrypto.a ]]; then
    (cd "$ssl"
     ./Configure android-arm64 -D__ANDROID_API__=30 "${size_flags[@]}" -flto=full -DOPENSSL_SMALL_FOOTPRINT \
         no-shared no-tests no-module no-engine no-filenames no-sm2-precomp no-quic
     make -j8 build_libs)
fi
export CC=$cc AR=llvm-ar RANLIB=llvm-ranlib CFLAGS="${flags[*]}"
common=(--host=aarch64-linux-android --disable-shared --enable-static)
if [[ ! -f $xml/.libs/libxml2.a ]]; then
    (cd "$xml"
     ./configure "${common[@]}" --without-python --without-iconv --without-lzma --without-zlib --without-icu --without-readline
     make -j8 libxml2.la)
fi
if [[ ! -f $oc/.libs/libopenconnect.a ]]; then
    (cd "$oc"
     # Only Array is reachable through our JNI API. The upstream protocol table
     # otherwise retains every protocol's callbacks even with section GC.
     # Always start from the pinned source, including after an interrupted build.
     [[ -f library.c.upstream ]] || cp library.c library.c.upstream
     perl -0777 -pe '
         s/openconnect_set_protocol\(vpninfo, "anyconnect"\)/openconnect_set_protocol(vpninfo, "array")/
             or die "Unexpected OpenConnect default protocol";
         s/\.name = "anyconnect",.*?(?=\.name = "array",)//s
             or die "Unexpected OpenConnect protocol table";
     ' library.c.upstream > library.c
     # Observe only successful OpenConnect tunnel I/O. No hooks on process or transport sockets.
     [[ -f tun.c.upstream ]] || cp tun.c tun.c.upstream
     perl -0777 -pe '
         s/^int os_read_tun\(/extern void pom_tun_packet(void *, const unsigned char *, int, int);\nint os_read_tun(/m
             or die "Unexpected tun declaration";
         s/(pkt->len = len - prefix_size;)/$1\n\tpom_tun_packet(vpninfo->cbdata, pkt->data, pkt->len, 1);/
             or die "Unexpected tun read";
         s/(strerror\(errno\)\);\n\t\})(\n\treturn 0;\n\n\}\n\nvoid os_shutdown_tun)/$1 else pom_tun_packet(vpninfo->cbdata, pkt->data, pkt->len, 0);$2/
             or die "Unexpected tun write";
     ' tun.c.upstream > tun.c
     LIBXML2_CFLAGS="-I$work/$xml/include" LIBXML2_LIBS="$work/$xml/.libs/libxml2.a" \
     ./configure "${oc_options[@]}" --host=aarch64-linux-android --with-pic --with-openssl="$work/$ssl"
     make -j8 libopenconnect.la)
fi

# libtool may nest the static dependency archives. Link each exactly once.
cp "$oc/.libs/libopenconnect.a" libvpn-core.a
llvm-ar d libvpn-core.a libssl.a libcrypto.a libxml2.a
"$cc" -shared "${flags[@]}" -fvisibility=hidden -Wl,--exclude-libs,ALL -Wl,-z,defs,-z,max-page-size=16384 \
    -Wl,--gc-sections,--icf=safe,--pack-dyn-relocs=android+relr \
    -I"$oc" -I"$ssl/include" -I"$work" "$here/tunnel.c" libvpn-core.a "$xml/.libs/libxml2.a" \
    "$ssl/libssl.a" "$ssl/libcrypto.a" -ldl -lz -lm -o "$out/libcampusvpn.so"

licenses="$root/androidApp/build/campusvpn-assets/licenses"
mkdir -p "$licenses"
rm -f "$licenses/openconnect-9.12.txt"
cp "$oc/COPYING.LGPL" "$licenses/$oc.txt"
cp "$oc/json/LICENSE" "$licenses/json-parser.txt"
cp "$ssl/LICENSE.txt" "$licenses/$ssl.txt"
cp "$xml/Copyright" "$licenses/$xml.txt"
