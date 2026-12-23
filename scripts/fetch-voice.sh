#!/usr/bin/env bash
# Downloads the built-in "Read it" voices and puts them where the app build expects them:
#  - the small quick voices (KittenTTS mini, Apache-2.0 licence) in assets/tts
#  - the natural voices (Kokoro v1.0, compact version, Apache-2.0 licence) in assets/tts-natural
# The voices are too big to keep in the code repo, so the build fetches them and checks each is
# exactly the expected file. Safe to run again: it skips what is already there.
set -euo pipefail

ASSETS="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/assets"

# fetch <folder> <download name> <sha256> <model file in the download>
fetch() {
    local dest="$ASSETS/$1" name="$2" sha="$3" model="$4" work
    if [ -s "$dest/model.onnx" ] && [ -s "$dest/voices.bin" ] && [ -s "$dest/tokens.txt" ]; then
        echo "The $1 voice is already in place."
        return 0
    fi
    work="$(mktemp -d)"
    echo "Downloading the $1 voice ($name)..."
    curl -fL --retry 3 -o "$work/voice.tar.bz2" "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$name.tar.bz2"
    echo "$sha  $work/voice.tar.bz2" | sha256sum -c -
    # only the files the app uses are unpacked
    tar -xjf "$work/voice.tar.bz2" -C "$work" "$name/$model" "$name/voices.bin" "$name/tokens.txt" "$name/LICENSE" 2>/dev/null \
        || tar -xjf "$work/voice.tar.bz2" -C "$work"
    mkdir -p "$dest"
    cp "$(find "$work" -name "$model" | head -1)" "$dest/model.onnx"
    cp "$(find "$work" -name 'voices.bin' | head -1)" "$dest/voices.bin"
    cp "$(find "$work" -name 'tokens.txt' | head -1)" "$dest/tokens.txt"
    local licence
    licence="$(find "$work" -iname 'LICENSE*' -not -path '*espeak*' | head -1 || true)"
    if [ -n "$licence" ]; then cp "$licence" "$dest/LICENSE.txt"; fi
    rm -rf "$work"
    ls -l "$dest"
}

fetch tts kitten-mini-en-v0_8 518f9b130320f690d5b5476df77bde4215fca67773cda16710318e5081234b9d model.onnx
fetch tts-natural kokoro-int8-multi-lang-v1_0 72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653 model.int8.onnx
