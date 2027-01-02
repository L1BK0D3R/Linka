#!/usr/bin/env bash
# Myanmar typing regression tests — run in CI before the APK
# build so a typing breakage fails the release. Pure JVM:
# compiles the Myanmar logic sources + tests with kotlinc.
set -euo pipefail
cd "$(dirname "$0")/.."
KOTLINC="${KOTLINC:-kotlinc}"
PURE="app/src/main/java/com/han/linka/MyanmarEInputLogic.kt app/src/main/java/com/han/linka/KeyDoubleTapLogic.kt app/src/main/java/com/han/linka/KeyLabelLogic.kt"
mkdir -p /tmp/linka-myanmar-tests
for t in tests/MyanmarEInputTest.kt tests/KeyDoubleTapLogicTest.kt \
         tests/KeyLabelLogicTest.kt tests/MyanmarTypingRegressionTest.kt; do
  name=$(basename "$t" .kt)
  echo "== $name"
  # shellcheck disable=SC2086
  "$KOTLINC" $PURE "$t" -include-runtime -d "/tmp/linka-myanmar-tests/$name.jar"
  java -jar "/tmp/linka-myanmar-tests/$name.jar"
done
echo "MYANMAR TESTS PASS"
