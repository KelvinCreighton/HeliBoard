#!/usr/bin/env bash
# (re)compute LM scores for all dumped datasets with the batched scorer. usage: lm_all.sh <model.gguf> <tag>
set -euo pipefail
cd "$(dirname "$0")/.."
M=$1; TAG=$2
for s in v2_train v2_test sms0 sms1; do
  until [ -f out/$s/timing.txt ]; do sleep 10; done
  python3 tools/lm_dump.py out/$s/dump.jsonl "$M" out/lm_${TAG}_$s.json 4 2> out/lm_${TAG}_$s.log
done
echo done > out/lm_${TAG}.done
