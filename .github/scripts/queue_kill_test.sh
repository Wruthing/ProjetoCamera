#!/usr/bin/env bash
# P1.7: the export queue survives the app process being killed (phase 1 -> force-stop -> phase 2).
set -u
RUNNER=br.com.projetocamera.test/androidx.test.runner.AndroidJUnitRunner
CLS=br.com.projetocamera.app.QueueRestoreTest
./gradlew -q :app:installDebug :app:installDebugAndroidTest || exit 1
for p in POST_NOTIFICATIONS READ_MEDIA_VIDEO READ_MEDIA_IMAGES; do adb shell pm grant br.com.projetocamera android.permission.$p || true; done
adb shell am instrument -w -e fase 1 -e class "$CLS#phase1EnqueueAndDie" $RUNNER | tee /tmp/fase1.txt
adb shell am force-stop br.com.projetocamera
sleep 2
adb shell am instrument -w -e fase 2 -e class "$CLS#phase2ResumeAfterKill" $RUNNER | tee /tmp/fase2.txt
adb shell am force-stop br.com.projetocamera
grep -q "OK (1 test)" /tmp/fase1.txt && grep -q "OK (1 test)" /tmp/fase2.txt && echo "Fila sobreviveu ao kill: OK" && exit 0
echo "Teste da fila depois do kill falhou"; exit 1
