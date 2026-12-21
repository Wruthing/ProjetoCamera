#!/usr/bin/env bash
# P5.7: install the PREVIOUS commit's APK, leave data in the old formats (as v2.5.0 wrote them),
# install the new APK over it and check with UpdateTest that nothing was lost.
set -u
PKG=br.com.projetocamera
RUNNER=br.com.projetocamera.test/androidx.test.runner.AndroidJUnitRunner
PREV=$(git rev-parse HEAD~1)
git worktree add -f /tmp/anterior "$PREV" > /dev/null 2>&1 || { echo "sem commit anterior"; exit 1; }
(cd /tmp/anterior && ./gradlew -q :app:assembleDebug) || { echo "build da versão anterior falhou"; exit 1; }
adb uninstall $PKG > /dev/null 2>&1 || true
adb install -r /tmp/anterior/app/build/outputs/apk/debug/app-debug.apk || exit 1
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 > /dev/null; sleep 6; adb shell am force-stop $PKG
# old-format data
for f in app.json galeria.json fila.json index.json antigo1.cube; do adb push .github/atualizacao/$f /data/local/tmp/$f > /dev/null; adb shell chmod 644 /data/local/tmp/$f; done
adb shell run-as $PKG mkdir -p files/luts
adb shell run-as $PKG cp /data/local/tmp/app.json files/app.json
adb shell run-as $PKG cp /data/local/tmp/galeria.json files/galeria.json
adb shell run-as $PKG cp /data/local/tmp/fila.json files/fila.json
adb shell run-as $PKG cp /data/local/tmp/index.json files/luts/index.json
adb shell run-as $PKG cp /data/local/tmp/antigo1.cube files/luts/antigo1.cube
# the update itself (keeps the data: same package, same debug key)
./gradlew -q :app:installDebug :app:installDebugAndroidTest || exit 1
adb shell am instrument -w -e fase atualizacao -e class br.com.projetocamera.app.UpdateTest $RUNNER | tee /tmp/atualizacao.txt
grep -q "OK (1 test)" /tmp/atualizacao.txt && echo "Atualização sem perda de dados: OK" && exit 0
echo "Teste de atualização falhou"; exit 1
