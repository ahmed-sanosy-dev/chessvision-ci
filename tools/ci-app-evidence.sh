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

# The instrumented test run uninstalls the app when it finishes: measured in run 50709655751, the logcat has
# "PACKAGE_FULLY_REMOVED for com.chessvision.ai.debug" and the launcher removing its icon, and every later
# `am start` is answered with result code=-92. Nothing can launch an app that is not installed, so put it back.
ensure_installed() {
  if adb shell pm list packages 2>/dev/null | grep -q "$PKG"; then
    echo "app still installed"
    return 0
  fi
  echo "app was uninstalled by the test run; reinstalling"
  timeout 180 adb install -r -t app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -2
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
  adb shell pm list packages 2>/dev/null | grep -c "$PKG"
}

launch_app() {
  for attempt in 1 2 3; do
    # The output is kept: swallowing it is why the first version could not say whether the launch was
    # rejected or the app died right after it (measured 21 Dec, run 50707133267: three attempts, no app).
    adb shell am start -W -n "$ACTIVITY" 2>&1 | sed "s/^/attempt $attempt: /" || true
    sleep 12
    if resumed; then
      echo "app resumed on attempt $attempt"
      return 0
    fi
    echo "attempt $attempt: app is not the resumed activity yet"
  done
  echo "app never became the resumed activity"
  adb shell dumpsys activity activities 2>/dev/null | grep -E 'mResumedActivity|topResumedActivity' | head -3
  # What the app itself said: a crash here is the whole explanation, and it belongs in the artifacts.
  timeout 30 adb logcat -d -b crash 2>/dev/null | tail -60 > artifacts/app-crash.txt || true
  timeout 30 adb logcat -d 2>/dev/null | grep -E 'chessvision|AndroidRuntime' | tail -60 > artifacts/app-logcat.txt || true
  echo "--- crash buffer"
  cat artifacts/app-crash.txt
  return 1
}

ensure_installed || true
if launch_app; then
  # Give the first frame and the Arabic banner time to draw before the still.
  sleep 5
  timeout 30 adb exec-out screencap -p > artifacts/screen-3-app.png || true
  # The Live tab is where the "pieces learned for this theme" line lives; the first screen only shows the
  # first-run card. Tap it by its share of the screen so the capture works at any resolution.
  SIZE=$(adb shell wm size 2>/dev/null | grep -oE '[0-9]+x[0-9]+' | head -1)
  W=${SIZE%x*}
  H=${SIZE#*x}
  if [ -n "$W" ] && [ -n "$H" ]; then
    # The training-only dialog sits over the tab bar until it is dismissed. A fixed tap at the dialog's
    # coordinates missed (measured: screen-3b-live.png was byte-identical to the home still), so the button is
    # located through the accessibility tree instead of guessed.
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml artifacts/ui.xml >/dev/null 2>&1 || true
    BUTTON=$(grep -o 'text="فهمت"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' artifacts/ui.xml 2>/dev/null | head -1)
    if [ -n "$BUTTON" ]; then
      read -r X1 Y1 X2 Y2 <<EOF
$(echo "$BUTTON" | grep -o '[0-9]\+' | paste -sd' ' -)
EOF
      adb shell input tap $(((X1 + X2) / 2)) $(((Y1 + Y2) / 2)) || true
      echo "dismissed the training dialog at $(((X1 + X2) / 2)),$(((Y1 + Y2) / 2))"
    else
      echo "training dialog button not found in the accessibility tree"
    fi
    sleep 3
    # The tab bar, measured from the review-tab still (run 50719974253): مباشر sits at x 520, y 1451 of a
    # 719x1598 image, which is 781,2180 on a 1080x2400 screen. The earlier x landed on مراجعة instead.
    adb shell input tap $((W * 781 / 1080)) $((H * 2180 / 2400)) || true
    sleep 4
    timeout 30 adb exec-out screencap -p > artifacts/screen-3b-live.png || true
  fi
else
  # No app on screen: keep the still so the failure is visible, and say so in the artifacts.
  timeout 30 adb exec-out screencap -p > artifacts/screen-3-app.png || true
  echo "no app on screen when the still was taken" > artifacts/app-missing.txt
fi

# Record only after the tests: while screenrecord runs, MediaProjection hands the app black frames
# (measured: 122 and then 65 "frame too dark (mean=0)" lines with every scenario at 0/64).
adb shell screenrecord --time-limit 20 --bit-rate 4000000 /sdcard/demo.mp4 &
RECORD_PID=$!
sleep 24
kill $RECORD_PID 2>/dev/null || true
sleep 2
timeout 90 adb pull /sdcard/demo.mp4 artifacts/run.mp4 || true
timeout 30 adb exec-out screencap -p > artifacts/screen-4-after-recording.png || true
