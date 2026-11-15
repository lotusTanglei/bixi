#!/bin/sh
set -eu

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TEST_DIR="$(mktemp -d)"
trap 'rm -rf "$TEST_DIR"' EXIT HUP INT TERM

package="$TEST_DIR/package"
mkdir -p "$package/jars" "$package/ui"
printf 'commit=%s\nversion=1.0.0\nmode=single\nnamespace=bixi-prod\n' \
    0123456789abcdef0123456789abcdef01234567 >"$package/BUILD_INFO"
printf 'jar\n' >"$package/jars/single.jar"
printf '<html>ok</html>\n' >"$package/ui/index.html"
(cd "$package" && sha256sum ./BUILD_INFO ./jars/single.jar ./ui/index.html >SHA256SUMS)

"$ROOT/scripts/verify-release-package.sh" single "$package" \
    0123456789abcdef0123456789abcdef01234567 >/dev/null

if "$ROOT/scripts/verify-release-package.sh" cloud "$package" >/dev/null 2>&1; then
    echo 'mode mismatch was accepted' >&2
    exit 1
fi
printf 'tampered\n' >>"$package/ui/index.html"
if "$ROOT/scripts/verify-release-package.sh" single "$package" >/dev/null 2>&1; then
    echo 'checksum mismatch was accepted' >&2
    exit 1
fi
printf 'extra\n' >"$package/extra.txt"
if "$ROOT/scripts/verify-release-package.sh" single "$package" >/dev/null 2>&1; then
    echo 'unlisted package file was accepted' >&2
    exit 1
fi

echo 'release package verification tests passed'
