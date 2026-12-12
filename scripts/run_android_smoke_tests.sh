#!/usr/bin/env bash
set -euo pipefail
mkdir -p device-review
app_apk=$(find test-apks -name '*x86_64-debug.apk' -type f -print -quit)
test_apk=$(find test-apks -name '*androidTest.apk' -type f -print -quit)
test -n "$app_apk"
test -n "$test_apk"
adb install -r "$app_apk"
adb install -r "$test_apk"
adb shell settings put system screen_off_timeout 1800000
adb shell input keyevent 82
adb shell wm dismiss-keyguard
set +e
adb shell am instrument -w -r -e class "${TEST_CLASS:-com.zhikanyeye.pdfoca.WorkspaceSmokeTest}" com.zhikanyeye.pdfoca.test/androidx.test.runner.AndroidJUnitRunner | tee device-review/instrumentation.txt
status=${PIPESTATUS[0]}
adb pull /sdcard/Android/data/com.zhikanyeye.pdfoca/files/ui-review device-review/screenshots
adb logcat -d -t 2000 > device-review/logcat.txt
set -e
if [ "$status" -ne 0 ] || ! grep -Eq 'OK \([1-9][0-9]* tests?\)' device-review/instrumentation.txt; then
    echo 'Android OCR or interface test failed'
    exit 1
fi
