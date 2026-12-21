#!/usr/bin/env bash
# Generates the Baseline + Startup Profile on the running emulator; up to 3 documented attempts (P1.2).
set -u
: > perfil-tentativas.txt
for i in 1 2 3; do
  echo "tentativa $i: $(date -u '+%H:%M:%S')" | tee -a perfil-tentativas.txt
  if ./gradlew :app:generateBaselineProfile -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=BaselineProfile; then
    echo "tentativa $i: OK" | tee -a perfil-tentativas.txt
    ls -la app/src/release/generated/baselineProfiles/ | tee -a perfil-tentativas.txt
    exit 0
  fi
  echo "tentativa $i: falhou" | tee -a perfil-tentativas.txt
  adb shell am force-stop br.com.projetocamera || true
done
exit 1
