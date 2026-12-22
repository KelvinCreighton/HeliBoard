#!/usr/bin/env bash
# Builds libsmartlm.so (llama.cpp + scorer + JNI) and puts it into app/src/main/jniLibs/<abi>/.
# usage: smart/tools/build_native_lm.sh [arm64-v8a] [x86_64]   (default: both)
#        smart/tools/build_native_lm.sh host                  (lm_eval for the benchmarks, on this computer)
# Needs ANDROID_HOME (not for 'host'). llama.cpp is fetched automatically; set LLAMA_DIR to use your own checkout.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LLAMA_COMMIT=ee4671584cbb7da8a281e7ee846c61083fb63f58
LLAMA="${LLAMA_DIR:-$ROOT/smart/third_party/llama.cpp}"

if [ -z "${LLAMA_DIR:-}" ] && [ "$(git -C "$LLAMA" rev-parse HEAD 2>/dev/null || true)" != "$LLAMA_COMMIT" -o ! -f "$LLAMA/CMakeLists.txt" ]; then
  echo "fetching llama.cpp $LLAMA_COMMIT"
  mkdir -p "$LLAMA"
  [ -d "$LLAMA/.git" ] || git -C "$LLAMA" init -q
  git -C "$LLAMA" fetch -q --depth 1 https://github.com/ggml-org/llama.cpp.git "$LLAMA_COMMIT"
  git -C "$LLAMA" checkout -q --force "$LLAMA_COMMIT"
fi

if [ "${1:-}" = host ]; then
  cmake -S "$ROOT/app/src/main/cpp-lm" -B "$ROOT/smart/build-host" -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR="$LLAMA"
  cmake --build "$ROOT/smart/build-host" -j --target lm_eval
  cmake --build "$ROOT/smart/build-host" -j --target smartlm || echo "no JNI found: libsmartlm for JVM tests not built"
  exit 0
fi

: "${ANDROID_HOME:?set ANDROID_HOME to your Android SDK}"
NDK_VERSION="$(sed -n 's/.*ndkVersion = "\(.*\)".*/\1/p' "$ROOT/app/build.gradle.kts")"
NDK="${ANDROID_NDK:-$ANDROID_HOME/ndk/$NDK_VERSION}"
CMAKE_BIN="$ANDROID_HOME/cmake/3.22.1/bin"
CMAKE="${CMAKE:-$CMAKE_BIN/cmake}"
[ -x "$CMAKE" ] || CMAKE=cmake
NINJA="$CMAKE_BIN/ninja"
[ -x "$NINJA" ] || NINJA="$(command -v ninja)"

ABIS=("$@"); [ $# -gt 0 ] || ABIS=(arm64-v8a x86_64)
# arm64 gets three builds; the app loads the fastest one the CPU supports (LlamaLm.kt). An unsupported instruction
# kills the whole keyboard (SIGILL), so the plain libsmartlm.so must stay at the armv8-a baseline.
TARGETS=()
for ABI in "${ABIS[@]}"; do
  if [ "$ABI" = arm64-v8a ]; then TARGETS+=(arm64-v8a: arm64-v8a:_dotprod arm64-v8a:_i8mm); else TARGETS+=("$ABI:"); fi
done
for TARGET in "${TARGETS[@]}"; do
  ABI="${TARGET%%:*}"; VARIANT="${TARGET#*:}"
  B="$ROOT/smart/build-native/$ABI$VARIANT"
  LIB="libsmartlm$VARIANT.so"
  case $ABI$VARIANT in
    arm64-v8a)         EXTRA="-DGGML_CPU_ARM_ARCH=armv8-a" ;;                        # any 64-bit phone
    arm64-v8a_dotprod) EXTRA="-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16" ;;         # about 2018-2021 (Galaxy S21)
    arm64-v8a_i8mm)    EXTRA="-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16" ;;    # recent phones (Pixel 8)
    x86_64)    EXTRA="-DGGML_NATIVE=OFF -DGGML_AVX=ON -DGGML_AVX2=OFF -DGGML_FMA=OFF -DGGML_F16C=OFF -DGGML_BMI2=OFF" ;;  # emulators
    *) echo "unsupported ABI: $ABI" >&2; exit 1 ;;
  esac
  # $EXTRA is deliberately split into separate options
  "$CMAKE" -S "$ROOT/app/src/main/cpp-lm" -B "$B" -G Ninja -DCMAKE_MAKE_PROGRAM="$NINJA" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR="$LLAMA" -DCMAKE_ANDROID_ARCH_ABI="$ABI" $EXTRA
  "$CMAKE" --build "$B" --target smartlm
  mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
  cp "$B/libsmartlm.so" "$ROOT/app/src/main/jniLibs/$ABI/$LIB"
  for STRIP in "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-strip; do "$STRIP" "$ROOT/app/src/main/jniLibs/$ABI/$LIB"; done
done
