#!/usr/bin/env bash
# Builds libsmartlm.so (llama.cpp + scorer + JNI) for Android and drops it into app/src/main/jniLibs/<abi>/.
# usage: tools/build_native_lm.sh [arm64-v8a] [x86_64]     (default: both)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK=${ANDROID_NDK:-/root/android-sdk/ndk/28.0.13004108}
CMAKE=${CMAKE:-cmake}
LLAMA=${LLAMA_DIR:-$ROOT/third_party_llama}
ABIS=("$@"); [ ${#ABIS[@]} -eq 0 ] && ABIS=(arm64-v8a x86_64)
for ABI in "${ABIS[@]}"; do
  B=$ROOT/build-native/$ABI; mkdir -p "$B"
  EXTRA=()
  case $ABI in
    arm64-v8a) EXTRA+=(-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16) ;;   # Pixel 8a (Tensor G3) supports these
    x86_64)    EXTRA+=(-DGGML_NATIVE=OFF -DGGML_AVX=ON -DGGML_AVX2=OFF -DGGML_FMA=OFF -DGGML_F16C=OFF -DGGML_BMI2=OFF) ;;  # emulator CPUs only expose AVX
  esac
  $CMAKE -S "$ROOT/src/app/src/main/cpp-lm" -B "$B" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR=$LLAMA "${EXTRA[@]}" -DCMAKE_ANDROID_ARCH_ABI=$ABI
  $CMAKE --build "$B" -j8 --target smartlm
  mkdir -p "$ROOT/src/app/src/main/jniLibs/$ABI"
  cp "$B/libsmartlm.so" "$ROOT/src/app/src/main/jniLibs/$ABI/"
  "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" "$ROOT/src/app/src/main/jniLibs/$ABI/libsmartlm.so" || true
  ls -la "$ROOT/src/app/src/main/jniLibs/$ABI/libsmartlm.so"
done
