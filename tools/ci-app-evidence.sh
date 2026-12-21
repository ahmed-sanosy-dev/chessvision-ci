#!/usr/bin/env bash
# Captures the app's own screen (and a short recording) on the emulator.
#
# Measured 21 Dec, run 50703943445: screen-3-app.png came out as the launcher, because the tests force-stop
# the app and `am start` was fired without checking that it came back. Every attempt is confirmed against
# `dumpsys activity activities` before anything is captured, and the app is relaunched if it is not resumed.
set -u

PKG=com.chessvision.ai.debug
ACTIVITY=$PKG/com.chessvision.ai.MainActivity

resumed() {
  adb shell dumpsys activity activities 2>/dev/null \
    | grep -E 'mResumedActivity|topResumedActivity' \
    | grep -q "$PKG"
}

launch_app() {
  for attempt in 1 2 3; do
    adb shell am start -W -n "$ACTIVITY" >/dev/null 2>&1 || true
    sleep 12
    if resumed; then
      echo "app resumed on attempt $attempt"
      return 0
    fi
    echo "attempt $attempt: app is not the resumed activity yet"
  done
  echo "app never became the resumed activity"
  adb shell dumpsys activity activities 2>/dev/null | grep -E 'mResumedActivity|topResumedActivity' | head -3
  return 1
}

launch_app || true
# Give the first frame and the Arabic banner time to draw before the still.
sleep 5
timeout 30 adb exec-out screencap -p > artifacts/screen-3-app.png || true

# Record only after the tests: while screenrecord runs, MediaProjection hands the app black frames
# (measured: 122 and then 65 "frame too dark (mean=0)" lines with every scenario at 0/64).
adb shell screenrecord --time-limit 20 --bit-rate 4000000 /sdcard/demo.mp4 &
RECORD_PID=$!
sleep 24
kill $RECORD_PID 2>/dev/null || true
sleep 2
timeout 90 adb pull /sdcard/demo.mp4 artifacts/run.mp4 || true
timeout 30 adb exec-out screencap -p > artifacts/screen-4-after-recording.png || true
