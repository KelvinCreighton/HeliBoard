#!/usr/bin/env bash
# Builds HeliBoard Smart from a fresh clone and installs it on the connected Android device.
#   ./install.sh               build and install
#   ./install.sh --build-only  build the APK, don't touch any device
# Downloads on first run: Android SDK parts, llama.cpp and the language model (~145 MB).
set -euo pipefail
cd "$(dirname "$0")"

BUILD_ONLY=0
case "${1:-}" in
  "") ;;
  --build-only) BUILD_ONLY=1 ;;
  -h|--help) sed -n '2,5p' install.sh; exit 0 ;;
  *) echo "unknown option: $1 (see --help)" >&2; exit 2 ;;
esac

say() { printf '\n==> %s\n' "$*"; }
die() { printf '\nERROR: %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "'$1' is not installed. $2"; }

need git "Install git."
need curl "Install curl."

# --- Java 17 or newer (a JDK, not just a runtime) ---
java_major() { "$1/bin/javac" -version 2>&1 | sed -n 's/^javac \([0-9]*\).*/\1/p'; }
java_ok() { [ -x "$1/bin/javac" ] && [ "$(java_major "$1")" -ge 17 ] 2>/dev/null; }
if [ -z "${JAVA_HOME:-}" ] || ! java_ok "$JAVA_HOME"; then
  JAVA_HOME=""
  for d in /usr/lib/jvm/*17* /usr/lib/jvm/*21* /usr/lib/jvm/* \
           "$(/usr/libexec/java_home -v 17+ 2>/dev/null || true)" \
           "/Applications/Android Studio.app/Contents/jbr/Contents/Home" /opt/android-studio/jbr; do
    if java_ok "$d"; then JAVA_HOME="$d"; break; fi
  done
  [ -n "$JAVA_HOME" ] || die "No JDK 17 or newer found. Install one (Debian/Ubuntu: sudo apt install openjdk-17-jdk) or set JAVA_HOME."
fi
export JAVA_HOME

# --- Android SDK ---
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -f local.properties ]; then SDK="$(sed -n 's/^sdk\.dir=//p' local.properties)"; fi
if [ -z "$SDK" ]; then
  for d in "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" "$HOME/android-sdk"; do
    if [ -d "$d" ]; then SDK="$d"; break; fi
  done
fi
[ -d "$SDK" ] || die "Android SDK not found. Install Android Studio, or the command line tools from
https://developer.android.com/studio#command-line-tools-only , then set ANDROID_HOME."
export ANDROID_HOME="$SDK"

NDK_VERSION="$(sed -n 's/.*ndkVersion = "\(.*\)".*/\1/p' app/build.gradle.kts)"
CMAKE_VERSION=3.22.1
MISSING=()
[ -d "$SDK/platform-tools" ] || MISSING+=("platform-tools")
[ -d "$SDK/platforms/android-37.0" ] || MISSING+=("platforms;android-37.0")
[ -d "$SDK/build-tools/36.0.0" ] || MISSING+=("build-tools;36.0.0")
[ -d "$SDK/ndk/$NDK_VERSION" ] || MISSING+=("ndk;$NDK_VERSION")
[ -x "$SDK/cmake/$CMAKE_VERSION/bin/cmake" ] || MISSING+=("cmake;$CMAKE_VERSION")
if [ ${#MISSING[@]} -gt 0 ]; then
  SDKMANAGER=""
  for m in "$SDK"/cmdline-tools/*/bin/sdkmanager; do [ -x "$m" ] && SDKMANAGER="$m"; done
  [ -n "$SDKMANAGER" ] || die "Missing SDK parts: ${MISSING[*]}
Install them in Android Studio (SDK Manager), or add the 'cmdline-tools' package and run this again."
  say "Installing Android SDK parts: ${MISSING[*]} (accept the licences if asked)"
  "$SDKMANAGER" --sdk_root="$SDK" "${MISSING[@]}"
fi

# --- language model and its native library ---
say "Language model"
smart/tools/fetch_model.sh
say "Native library"
smart/tools/build_native_lm.sh

say "Building the app (the first time takes several minutes)"
./gradlew :app:assembleSmart --console=plain
APK="$(ls app/build/outputs/apk/smart/*.apk | head -1)"
say "Built: $APK"
[ "$BUILD_ONLY" = 1 ] && exit 0

# --- install ---
ADB="$SDK/platform-tools/adb"
DEVICES="$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1}')"
COUNT="$(printf '%s' "$DEVICES" | grep -c . || true)"
if [ -z "${ANDROID_SERIAL:-}" ]; then
  [ "$COUNT" -ge 1 ] || die "No device found. On the phone enable Developer options > USB debugging, plug it in, accept the prompt,
then run this again. (Or copy $APK to the phone and open it.)"
  [ "$COUNT" -eq 1 ] || die "Several devices are connected. Pick one: ANDROID_SERIAL=<serial> ./install.sh
$DEVICES"
fi
case "$("$ADB" shell getprop ro.product.cpu.abilist </dev/null)" in
  *arm64-v8a*|*x86_64*) ;;
  *) echo "Note: this device is not 64-bit. The keyboard works, but without sentence understanding." ;;
esac
say "Installing"
if ! OUT="$("$ADB" install -r "$APK" 2>&1)"; then
  echo "$OUT"
  case "$OUT" in
    *UPDATE_INCOMPATIBLE*) die "The installed copy was signed with a different key (for example, built on another computer).
Back up first (keyboard Settings > Backup and restore), uninstall 'helium314.keyboard.smart', then run this again.
Or build with the original key: SMART_KEYSTORE=/path/to/smart.jks ./install.sh" ;;
    *) die "Installation failed." ;;
  esac
fi
"$ADB" shell am start -a android.settings.INPUT_METHOD_SETTINGS </dev/null >/dev/null 2>&1 || true
say "Installed. On the device: turn the new HeliBoard on in the keyboard list that just opened,
then select it as your keyboard (keyboard icon or globe key while typing)."
