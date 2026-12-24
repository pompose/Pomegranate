#!/usr/bin/env bash
set -euo pipefail

# jpackage changes JAR timestamps when copying the image. HotSpot checks them
# against the AOT archive, so restore the original times in the shipped DEB.
packages=("$1"/*.deb)
[[ ${#packages[@]} == 1 && -f ${packages[0]} ]]
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
dpkg-deb --raw-extract "${packages[0]}" "$work"
for jar in "$work/opt/$3/lib/app/"*.jar; do
    touch -r "$2/app/$3/lib/app/${jar##*/}" "$jar"
done
mkdir -p "$2/deb"
dpkg-deb --root-owner-group -Zxz -z3 --build "$work" "$2/deb/${packages[0]##*/}"
