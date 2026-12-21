set -eu
PATH=/usr/bin:/bin:/usr/sbin:/sbin
export PATH
id=com.chow.pomegranate
launcher=$POM_LAUNCHER
package=$POM_PACKAGE
hash=$POM_SHA256
parent=$POM_PID
ready=$POM_READY
unset POM_LAUNCHER POM_PACKAGE POM_SHA256 POM_PID POM_READY

wait_for_exit() {
    printf 'ready\n' > "$ready"
    remaining=60
    while kill -0 "$parent" 2>/dev/null; do
        [ "$remaining" -gt 0 ] || return 1
        sleep 1
        remaining=$((remaining - 1))
    done
}

case "$1" in
dmg)
    app=${launcher%/Contents/MacOS/*}
    [ -d "$app" ] && [ ! -L "$app" ] && [ -w "${app%/*}" ] || exit 1
    actual=$(shasum -a 256 < "$package")
    [ "${actual%% *}" = "$hash" ] || exit 1
    work=$(mktemp -d "${app%/*}/.pomegranate-update.XXXXXXXX")
    mount=$work/volume
    cleanup() {
        if [ -d "$mount" ]; then
            hdiutil detach "$mount" || return
        fi
        # Leave a recoverable copy if restoring the old app failed.
        if [ ! -e "$work/old.app" ]; then rm -rf "$work"; fi
    }
    trap cleanup EXIT
    trap 'exit 1' TERM INT HUP
    hdiutil attach -readonly -nobrowse -noautoopen -mountpoint "$mount" "$package"
    source=$mount/$id.app
    [ ! -L "$source" ] && [ -x "$source/Contents/MacOS/$id" ] || exit 1
    [ "$(plutil -extract CFBundleIdentifier raw "$source/Contents/Info.plist")" = "$id" ] || exit 1
    ditto "$source" "$work/new.app"
    hdiutil detach "$mount"
    wait_for_exit
    if mv "$app" "$work/old.app"; then
        if mv "$work/new.app" "$app" && open "$app"; then
            rm -rf "$work/old.app"
            exit 0
        fi
        if [ -e "$app" ]; then mv "$app" "$work/failed.app"; fi
        mv "$work/old.app" "$app"
    fi
    open "$app"
    exit 1
    ;;
deb)
    [ -x /usr/bin/pkexec ] && [ -x /usr/bin/apt-get ] || exit 1
    [ "$(dpkg-deb -f "$package" Package)" = "$id" ] || exit 1
    wait_for_exit
    actual=$(sha256sum < "$package") || actual=''
    if [ "${actual%% *}" = "$hash" ]; then
        /usr/bin/pkexec /usr/bin/apt-get install -y --no-remove "$package" || echo "Installation failed"
    fi
    # Restart as the desktop user, including when authorization was cancelled.
    exec "$launcher"
    ;;
*) exit 1 ;;
esac
