#!/usr/bin/env bash
set -uo pipefail
adb logcat -c
bash ./gradlew --no-daemon :app-tv:connectedQaAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.animeflix.tv.TvRemoteNavigationTest
result=$?
adb logcat -d > tv-remote-logcat.txt
adb pull /sdcard/Download/AnimeFlixTvRemote tv-remote-screenshots || true
exit "$result"
