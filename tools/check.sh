#!/bin/sh
# Unit tests and the in-game test side by side; prints failures and lists screenshots.
cd "$(dirname "$0")/.." || exit 1
mkdir -p build
rm -f build/run/clientGameTest/screenshots/*.png
./gradlew test runClientGameTest --parallel --continue --console=plain > build/check.log 2>&1
code=$?
python tools/testfail.py
grep -nE "FAILED|^BUILD|AssertionError|error:|Exception|at dev\.progression|ProgressionMaster/?(WARN|ERROR)" build/check.log | grep -v Realms | cut -c1-240 | head -30
ls build/run/clientGameTest/screenshots 2>/dev/null
exit $code
