# Shared sources and options for all platforms.
archives="$here/../../build/campusvpn"
mkdir -p "$archives"
archives=$(cd "$archives" && pwd)
oc=openconnect-9.21
xml=libxml2-2.14.6

fetch() {
    local url=$1 sha=$2 file="$archives/${1##*/}"
    if [[ ! -f $file ]]; then
        local temp
        temp=$(mktemp "$file.XXXXXX")
        curl -fLsS --proto-redir '=https' --proto '=https' --retry 3 -o "$temp" "$url"
        echo "$sha  $temp" | shasum -a 256 -c -
        mv "$temp" "$file"
    fi
    echo "$sha  $file" | shasum -a 256 -c -
}

unpack() {
    local dir=$3 file="$archives/${1##*/}"
    fetch "$1" "$2"
    if [[ ! -d $dir ]]; then tar xf "$file"; fi
}

unpack_xml() {
    unpack "https://download.gnome.org/sources/libxml2/2.14/$xml.tar.xz" \
        7ce458a0affeb83f0b55f1f4f9e0e55735dbfc1a9de124ee86fb4a66b597203a "$xml"
}

prepare_openconnect() {
    unpack "https://www.infradead.org/openconnect/download/$oc.tar.gz" \
        5b32369467db6e5f317aa1ed12cfcbb81ed00bdbc765450b6bfcbdc300944a58 "$oc"
    (cd "$oc"
     tar -xOf "$archives/$oc.tar.gz" "$oc/array.c" > array.c
     patch -s -f -F 0 -p1 < "$here/array-framing.patch"
     cp "$here/tunnel-result.h" .)
    # 9.21 requires a pkg-config command. Keep the cross build isolated from
    # host packages. All required target CFLAGS and LIBS are passed explicitly.
    cat > "$oc/target-pkg-config" <<'EOF'
#!/bin/sh
test "$1" = --atleast-pkgconfig-version
EOF
    chmod +x "$oc/target-pkg-config"
    export PKG_CONFIG="$PWD/$oc/target-pkg-config"
}

oc_options=(--disable-shared --enable-static --disable-nls --with-builtin-json
    --without-gssapi --without-libproxy --without-stoken --without-libpcsclite
    --without-libpskc --without-lz4 --with-vpnc-script=/dev/null)
