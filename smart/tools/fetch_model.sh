#!/usr/bin/env bash
# Downloads the language model (SmolLM2-135M, Q8_0 GGUF, Apache-2.0) into the app's assets, verified by checksum.
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT=app/src/main/assets/smartlm/model.gguf
URL=https://huggingface.co/QuantFactory/SmolLM2-135M-GGUF/resolve/d948db3614be18259a175aafd7689a70f1cb4e2f/SmolLM2-135M.Q8_0.gguf
SHA=b761d9ccdfce67726e41ca2ef30e9dfbcf6a32ca2aaef47df5c049ec362d04cd
# the name the app shows for the model (Settings > Text correction > Status and learned words)
NAME="SmolLM2-135M (Q8_0)"
NAME_OUT=app/src/main/assets/smartlm/model.name
sum() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi | cut -d' ' -f1; }
if [ -f "$OUT" ]; then
  if [ "$(sum "$OUT")" = "$SHA" ]; then
    echo "model present"; printf '%s' "$NAME" > "$NAME_OUT"
  else
    echo "using your own model at $OUT (not the default one)"; printf '%s' "Own model" > "$NAME_OUT"
  fi
  exit 0
fi
mkdir -p "$(dirname "$OUT")"
# download outside the assets folder so a partial file can never end up in an APK
PART=smart/model.part
curl -fL --retry 3 -C - -o "$PART" "$URL"
[ "$(sum "$PART")" = "$SHA" ] || { rm -f "$PART"; echo "ERROR: downloaded model has the wrong checksum, run again" >&2; exit 1; }
mv "$PART" "$OUT"
printf '%s' "$NAME" > "$NAME_OUT"
echo "model downloaded"
