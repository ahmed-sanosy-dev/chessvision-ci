#!/usr/bin/env bash
# Downloads the official Stockfish 16 Android binary and installs it as the app's native engine.
#
# The binary is not committed to this repository: it is 41 MB and it is a GPLv3 build published by
# the Stockfish project. This script fetches exactly the release asset that was tested, verifies its
# SHA-256, and drops it where Android will extract it with execute permission.
set -euo pipefail

TAG="sf_16"
ASSET="stockfish-android-armv8.tar"
URL="https://github.com/official-stockfish/Stockfish/releases/download/${TAG}/${ASSET}"
SHA256="20cd4814b889180dbebce81f30cdaacd6a88bfa5fb8b4264d48196456dae1d18"

DEST="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$DEST"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "Downloading ${ASSET} (${TAG}) ..."
curl -fL -o "$TMP/${ASSET}" "$URL"
echo "${SHA256}  $TMP/${ASSET}" | shasum -a 256 -c -
tar xf "$TMP/${ASSET}" -C "$TMP"
cp "$TMP/stockfish/stockfish-android-armv8" "$DEST/libstockfish.so"
chmod +x "$DEST/libstockfish.so"
echo "Installed $DEST/libstockfish.so"
