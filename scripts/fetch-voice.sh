#!/usr/bin/env bash
# Downloads the built-in "Read it" voice (KittenTTS mini, Apache-2.0 licence) and puts it where
# the app build expects it. The voice is too big to keep in the code repo, so the build fetches
# it and checks it is exactly the expected file. Safe to run again: it skips what is already there.
set -euo pipefail

DEST="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/assets/tts"
NAME="kitten-mini-en-v0_8"
URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$NAME.tar.bz2"
SHA256="518f9b130320f690d5b5476df77bde4215fca67773cda16710318e5081234b9d"

if [ -s "$DEST/model.onnx" ] && [ -s "$DEST/voices.bin" ] && [ -s "$DEST/tokens.txt" ]; then
    echo "The Read it voice is already in place."
    exit 0
fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
echo "Downloading the Read it voice..."
curl -fL --retry 3 -o "$WORK/voice.tar.bz2" "$URL"
echo "$SHA256  $WORK/voice.tar.bz2" | sha256sum -c -
tar -xjf "$WORK/voice.tar.bz2" -C "$WORK"

mkdir -p "$DEST"
cp "$(find "$WORK" -name 'model.onnx' | head -1)" "$DEST/model.onnx"
cp "$(find "$WORK" -name 'voices.bin' | head -1)" "$DEST/voices.bin"
cp "$(find "$WORK" -name 'tokens.txt' | head -1)" "$DEST/tokens.txt"
LICENSE_FILE="$(find "$WORK" -iname 'LICENSE*' -not -path '*espeak*' | head -1 || true)"
if [ -n "$LICENSE_FILE" ]; then cp "$LICENSE_FILE" "$DEST/LICENSE.txt"; fi
ls -l "$DEST"
