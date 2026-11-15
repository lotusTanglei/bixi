#!/bin/sh
set -eu

fail() {
    echo "bixi package verify: $*" >&2
    exit 1
}

usage() {
    echo "usage: verify-release-package.sh cloud|single /absolute/package-directory [expected-commit]" >&2
    exit 2
}

mode="${1:-}"
package_dir="${2:-}"
expected_commit="${3:-}"
case "$mode" in
    cloud|single) ;;
    *) usage ;;
esac
[ -n "$package_dir" ] || usage
case "$package_dir" in
    /*) ;;
    *) fail 'package directory must be absolute' ;;
esac
[ -d "$package_dir" ] || fail "package directory does not exist: $package_dir"
[ -f "$package_dir/BUILD_INFO" ] || fail 'missing BUILD_INFO'
[ -f "$package_dir/SHA256SUMS" ] || fail 'missing SHA256SUMS'

read_field() {
    key="$1"
    awk -F= -v wanted="$key" '
        $1 == wanted { if (++count > 1) exit 2; value = substr($0, index($0, "=") + 1) }
        END { if (count != 1) exit 3; print value }
    ' "$package_dir/BUILD_INFO" || fail "BUILD_INFO must contain exactly one $key field"
}

commit="$(read_field commit)"
version="$(read_field version)"
manifest_mode="$(read_field mode)"
namespace="$(read_field namespace)"
case "$commit" in
    *[!0-9a-fA-F]*|'') fail 'BUILD_INFO commit must be a 40-character hexadecimal revision' ;;
esac
[ "${#commit}" -eq 40 ] || fail 'BUILD_INFO commit must be a 40-character hexadecimal revision'
case "$version" in
    [0-9]*.[0-9]*.[0-9]*) ;;
    *) fail 'BUILD_INFO version must be a semantic version' ;;
esac
[ "$manifest_mode" = "$mode" ] || fail "BUILD_INFO mode=$manifest_mode does not match requested mode=$mode"
[ "$namespace" = bixi-prod ] || fail 'BUILD_INFO namespace must be bixi-prod'
if [ -n "$expected_commit" ] && [ "$commit" != "$expected_commit" ]; then
    fail 'BUILD_INFO commit does not match expected commit'
fi

manifest_paths="$(mktemp "${TMPDIR:-/tmp}/bixi-release-manifest.XXXXXX")"
actual_paths="$(mktemp "${TMPDIR:-/tmp}/bixi-release-files.XXXXXX")"
trap 'rm -f "$manifest_paths" "$actual_paths"' EXIT HUP INT TERM

awk '
    NF != 2 || $1 !~ /^[0-9a-fA-F]{64}$/ || $2 !~ /^\.\// || $2 ~ /(^|\/\.\.)\// || $2 ~ /\/\.$/ {
        print "invalid SHA256SUMS entry: " $0 > "/dev/stderr"; bad = 1; next
    }
    { print $2; if (++seen[$2] > 1) { print "duplicate SHA256SUMS entry: " $2 > "/dev/stderr"; bad = 1 } }
    END { if (bad) exit 1 }
' "$package_dir/SHA256SUMS" >"$manifest_paths" || fail 'SHA256SUMS contains invalid or duplicate entries'

(cd "$package_dir" && find . -type f ! -name SHA256SUMS -print | LC_ALL=C sort) >"$actual_paths"
if ! sort "$manifest_paths" | cmp -s - "$actual_paths"; then
    fail 'SHA256SUMS does not list exactly the package files'
fi

if command -v sha256sum >/dev/null 2>&1; then
    (cd "$package_dir" && sha256sum -c SHA256SUMS) >/dev/null \
        || fail 'SHA256SUMS verification failed'
else
    command -v shasum >/dev/null 2>&1 || fail 'sha256sum or shasum is required'
    while IFS= read -r path; do
        expected="$(awk -v wanted="$path" '$2 == wanted { print $1 }' "$package_dir/SHA256SUMS")"
        actual="$(cd "$package_dir" && shasum -a 256 "$path" | awk '{print $1}')"
        [ "$expected" = "$actual" ] || fail "checksum mismatch: $path"
    done <"$manifest_paths"
fi

echo "verified release package: mode=$mode version=$version commit=$commit"
