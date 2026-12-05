#!/usr/bin/env bash
set -uo pipefail
adb logcat -c
bash ./gradlew --no-daemon :app-tv:connectedQaAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.animeflix.tv.TvRemoteNavigationTest
result=$?
adb logcat -d > tv-remote-logcat.txt
adb pull /sdcard/Android/data/com.animeflix.tv.qa/files tv-remote-screenshots || true
exit "$result"
