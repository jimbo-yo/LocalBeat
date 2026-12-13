#!/usr/bin/env bash
# Put the Connected APK on the server's admin page, where new people download
# it while onboarding (https://<server>:8443/app/localbeat.apk, served from
# /etc/localbeat/LocalBeat-Connected.apk).
#
#   ./gradlew dist            # first: builds dist/LocalBeat-Connected-<version>.apk
#   tools/publish-apk.sh      # asks for your sudo password on the server
#   tools/publish-apk.sh dist/LocalBeat-Connected-0.9.37.apk   # a particular build
#
# The server's SSH login goes in local.properties (not in git):
#   localbeat.server.ssh=user@server-address
#
# On Windows (Git Bash) the SSH key lives in WSL, so the script reruns itself
# there. The old APK is kept next to the new one as .prev-<date> (the last three).
# For unattended use: SUDO_PASSWORD_FILE=<file> (read by sudo -S; from Git Bash
# also WSLENV=SUDO_PASSWORD_FILE/p so it reaches WSL).
set -euo pipefail
cd "$(dirname "$0")/.."

case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*)
        exec wsl.exe -- bash tools/publish-apk.sh "$@" ;;
esac

die() { echo "publish-apk: $*" >&2; exit 1; }

target=$(sed -n 's/^localbeat\.server\.ssh=//p' local.properties 2>/dev/null | tr -d '\r' | tail -1)
[ -n "$target" ] || die "no localbeat.server.ssh=user@host in local.properties"
host=${target#*@}

version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)
apk=${1:-dist/LocalBeat-Connected-$version.apk}
[ -f "$apk" ] || die "$apk not found: run ./gradlew dist first"

# Without the tunnel library new people's app could never reach the server.
listing=$(unzip -l "$apk") || die "$apk is not an APK"
grep -q 'lib/arm64-v8a/liblocalbeat_tunnel.so' <<<"$listing" ||
    die "$apk has no tunnel library (app/src/connected/jniLibs missing?): it could not reach the server"

sum=$(sha256sum "$apk" | cut -d' ' -f1)
echo "Publishing $apk to $target"

tmp="LocalBeat-Connected.apk.upload"
scp -q "$apk" "$target:$tmp"

install_cmd="set -e
f=/etc/localbeat/LocalBeat-Connected.apk
[ -f \$f ] && cp -p \$f \$f.prev-\$(date +%Y%m%d-%H%M%S)
install -o root -g root -m 644 $tmp \$f
ls -t \$f.prev-* 2>/dev/null | tail -n +4 | xargs -r rm --
"
if [ -n "${SUDO_PASSWORD_FILE:-}" ]; then
    ssh "$target" "sudo -S -p '' sh -c '$install_cmd'; rm -f $tmp" <"$SUDO_PASSWORD_FILE"
else
    ssh -t "$target" "sudo sh -c '$install_cmd'; rm -f $tmp"
fi

# Check what a new person would download.
got=$(curl -sfk "https://$host:8443/app/localbeat.apk" | sha256sum | cut -d' ' -f1)
[ "$got" = "$sum" ] || die "the admin page serves something else (sha256 $got): check /etc/localbeat on the server"
echo "Done: https://$host:8443/app/localbeat.apk is now $(basename "$apk") (sha256 ${sum:0:12}…)"
