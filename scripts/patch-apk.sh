#!/usr/bin/env bash
# Build the patches, apply them to an APK with fingerprint validation, and keep the evidence.
#
# Usage: scripts/patch-apk.sh [options] <app.apk|.apkm|.xapk> [-- <extra morphe-desktop patch args>]
#
#   --no-build          reuse the newest patches/build/libs/patches-*.mpp
#   --no-validate       skip --validate (faster; never for final verification)
#   --install[=SERIAL]  install the patched APK on the adb device
#   --force             skip the app version check (finding a patch's minimum version)
#
# Morphe Desktop: $MORPHE_DESKTOP_JAR, else the newest tools/morphe-desktop-*-all.jar.
# Output: artifacts/patched/<apk name>/<timestamp>/{<name>-patched.apk,result.json,patch.log}
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
build=1 validate=1 install="" force=0 apk="" extra=()

while (($#)); do
  case "$1" in
    --no-build) build=0 ;;
    --no-validate) validate=0 ;;
    --install) install="--install" ;;
    --install=*) install="--install=${1#--install=}" ;;
    --force) force=1 ;;
    --) shift; extra=("$@"); break ;;
    -h|--help) sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "unknown option: $1" >&2; exit 2 ;;
    *) apk="$1" ;;
  esac
  shift
done

[[ -n "$apk" && -f "$apk" ]] || { echo "usage: scripts/patch-apk.sh [options] <app.apk> (see --help)" >&2; exit 2; }
apk="$(cd "$(dirname "$apk")" && pwd)/$(basename "$apk")"

jar="${MORPHE_DESKTOP_JAR:-$(ls -t "$root"/tools/morphe-desktop-*-all.jar 2>/dev/null | head -n1 || true)}"
[[ -n "$jar" && -f "$jar" ]] || {
  echo "Morphe Desktop jar not found. Download it with:" >&2
  echo "  gh release download -R MorpheApp/morphe-desktop --pattern '*-all.jar' -D tools" >&2
  echo "or set MORPHE_DESKTOP_JAR." >&2
  exit 2
}

if ((build)); then
  (cd "$root" && ./gradlew buildAndroid --console=plain -q)
fi
mpp="$(ls -t "$root"/patches/build/libs/patches-*.mpp 2>/dev/null | head -n1 || true)"
[[ -n "$mpp" ]] || { echo "no patches/build/libs/patches-*.mpp; run without --no-build" >&2; exit 1; }

name="$(basename "${apk%.*}")"
out="$root/artifacts/patched/$name/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$out"

args=(patch --patches "$mpp" --result-file "$out/result.json" --out "$out/$name-patched.apk")
((validate)) && args+=(--validate)
((force)) && args+=(--force)
[[ -n "$install" ]] && args+=("$install")
args+=("${extra[@]}" "$apk")

echo "patches: $(basename "$mpp")"
echo "output:  ${out#"$root"/}"
set +e
java -Xms1024m -jar "$jar" "${args[@]}" 2>&1 | tee "$out/patch.log"
status=${PIPESTATUS[0]}
set -e
echo "exit $status; log and result in ${out#"$root"/}"
exit "$status"
