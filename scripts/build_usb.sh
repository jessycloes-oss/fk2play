#!/usr/bin/env bash
# Compile libfk2usb.so (reinitialisation USB du dongle). ndk-build efface les autres .so de libs/ :
# on les met de cote puis on les remet. Usage : NDK=/chemin/android-ndk-r17c ./scripts/build_usb.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${NDK:?Definissez NDK=/chemin/vers/android-ndk-r17c}"
M="$ROOT/app/src/main"; L="$M/libs/armeabi-v7a"; KEEP="$(mktemp -d)"; WORK="$(mktemp -d)"
mkdir -p "$L"; cp "$L"/*.so "$KEEP"/ 2>/dev/null || true
restore() {
  mkdir -p "$L"
  for f in "$KEEP"/*.so; do
    if [ -e "$f" ] && [ "$(basename "$f")" != libfk2usb.so ]; then cp "$f" "$L"/; fi
  done
}
trap restore EXIT   # meme si la compilation echoue
"$NDK/ndk-build" -C "$M" NDK_PROJECT_PATH="$M" APP_BUILD_SCRIPT="$M/jni-usb/Android.mk" \
  NDK_APPLICATION_MK="$M/jni-usb/Application.mk" NDK_OUT="$WORK"
