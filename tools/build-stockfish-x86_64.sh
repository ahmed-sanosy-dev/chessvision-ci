#!/usr/bin/env bash
# Builds Stockfish 16 for Android x86_64 (emulators) from the official source, with the same NNUE
# network the arm64 build uses, and installs it where Android extracts it with execute permission.
#
# Requires the Android NDK (r27c was used) at $NDK, and Stockfish source at $SF_SRC.
set -euo pipefail
NDK="${NDK:?set NDK to the Android NDK path}"
SF_SRC="${SF_SRC:?set SF_SRC to a Stockfish 16 source tree}"
DEST="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/jniLibs/x86_64"

export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
cd "$SF_SRC/src"
make -j"$(nproc)" build ARCH=x86-64 COMP=ndk \
     CXX=x86_64-linux-android21-clang++ STRIP=llvm-strip

mkdir -p "$DEST"
cp stockfish "$DEST/libstockfish.so"
chmod +x "$DEST/libstockfish.so"
file "$DEST/libstockfish.so"
echo "Installed $DEST/libstockfish.so"
