#!/usr/bin/env bash
# Runs the real-model tests (helium314.keyboard.latin.smart.*) on another computer, e.g. a faster one.
# usage: smart/tools/remote_test.sh <host> <TestClass> [VAR=value ...]
# The host needs: java 17, and in REMOTE_DIR (default /root/smartbench): build/libsmartlm.so (built there with
# cmake -S app/src/main/cpp-lm -DLLAMA_DIR=... -DGGML_NATIVE=ON), smollm2-135m-q8.gguf, main_en_US.combined,
# big.txt, SMSSpamCollection. The test classpath is copied over with the same paths (first run: all of it).
set -euo pipefail
HOST=$1; CLASS=$2; shift 2
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
R=${REMOTE_DIR:-/root/smartbench}
CP="$ROOT/app/build/smart-classpath.txt"
cd "$ROOT"
SMART_CLASSPATH="$CP" ./gradlew -q :app:testDebugUnitTest --tests "*ClasspathDump" --rerun >/dev/null
# the project's own classes change, the libraries don't
tr ':' '\n' < "$CP" | grep -v '^$' | grep "^$ROOT" | sed 's|^/||' > "$CP.local"
rsync -aR --delete-after --files-from="$CP.local" -r / "$HOST":/ 2>/dev/null
[ "${FULL_SYNC:-}" ] && tr ':' '\n' < "$CP" | grep -v '^$' | sed 's|^/||' | rsync -aR --files-from=- -r / "$HOST":/
rsync -aR "$ROOT/smart/tests" "$HOST":/ 2>/dev/null
ENV="SMART_LM_MODEL=$R/smollm2-135m-q8.gguf SMART_WORDLIST=$R/main_en_US.combined SMART_BOOK=$R/big.txt SMART_SMS=$R/SMSSpamCollection $*"
ssh "$HOST" "cd $ROOT && env $ENV java -Xmx6g -Djava.library.path=$R/build -cp \$(cat /dev/stdin) \
  org.junit.runner.JUnitCore helium314.keyboard.latin.smart.$CLASS" < "$CP" 2>&1 | grep -v "bind: warning"
rsync -a "$HOST:$ROOT/app/build/smart-report/" "$ROOT/app/build/smart-report/" 2>/dev/null || true
