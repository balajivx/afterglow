#!/bin/bash
# Rebuilds libspake2.so (Wireless debugging pairing, from github.com/MuntashirAkon/spake2-java, LGPL-3.0) with the
# current NDK so it is 16 KB page aligned (the prebuilt spake2-android 2.2.1 isn't: Android 17 warned at launch).
# Output: app/src/main/jniLibs/<abi>/libspake2.so, which replaces the prebuilt one (see app/build.gradle).
set -e
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$(brew --prefix)/share/android-commandlinetools}"
NDK=$(ls -d "$SDK"/ndk/* | sort -V | tail -1)
TC="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin"
SRC=spake2-src/android/src/main/cpp
[ -d "$SRC/spake2-c" ] || { echo "run: git clone --recurse-submodules https://github.com/MuntashirAkon/spake2-java native/spake2-src"; exit 1; }
for pair in "arm64-v8a:aarch64-linux-android29" "armeabi-v7a:armv7a-linux-androideabi29" "x86_64:x86_64-linux-android29" "x86:i686-linux-android29"; do
  abi="${pair%%:*}"; target="${pair##*:}"
  out=../app/src/main/jniLibs/$abi; mkdir -p "$out"
  FLAGS="-O2 -fPIC -fvisibility=hidden -fdata-sections -ffunction-sections -I$SRC/spake2-c/include"
  "$TC/clang" --target=$target $FLAGS -c "$SRC/spake2-c/sha512.c" -o /tmp/spake2_sha512_$abi.o
  "$TC/clang" --target=$target $FLAGS -c "$SRC/spake2-c/spake2.c" -o /tmp/spake2_spake2_$abi.o
  "$TC/clang++" --target=$target $FLAGS -std=c++17 -fno-exceptions -fno-rtti -c "$SRC/spake2_jni.cpp" -o /tmp/spake2_jni_$abi.o
  "$TC/clang++" --target=$target -shared -static-libstdc++ -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 \
      -o "$out/libspake2.so" /tmp/spake2_sha512_$abi.o /tmp/spake2_spake2_$abi.o /tmp/spake2_jni_$abi.o
  "$TC/llvm-strip" --strip-unneeded "$out/libspake2.so"
  echo "built $abi: $(wc -c < "$out/libspake2.so") bytes"
done
rm -f /tmp/spake2_*.o
