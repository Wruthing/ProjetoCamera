#!/usr/bin/env bash
# Macrobenchmark on the emulator (P1.3): informative only, the numbers do not represent the S25 Ultra (D22).
set -u
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY,UNLOCKED
s=$?
# the output folder has spaces ("test(AVD) - 15"): read the list line by line
find baselineprofile/build/outputs -name "*benchmarkData.json" | while IFS= read -r f; do
  python3 - "$f" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
for b in d.get("benchmarks", []):
    print("BENCHMARK", b["name"], {k: v.get("median") for k, v in b.get("metrics", {}).items()})
PY
done
exit $s
