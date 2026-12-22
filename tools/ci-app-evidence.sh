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
# A gate that has never failed on purpose is not a gate: prove first that it fails for the right reason on
# inputs built to be wrong (no board, shifted rect, a white piece with no outline, an unreadable file).
if python3 tools/BoardContrast.py --selftest > artifacts/gate-selftest.txt 2>&1; then
  echo "board gate selftest: passed"
else
  echo "board gate selftest: FAILED - the gate cannot be trusted this run"
  cat artifacts/gate-selftest.txt 2>/dev/null || true
fi

# Contrast of every painted colour pair, measured rather than eyeballed: six black palette pieces shipped
# invisible because their glyph was one shade off the chip behind them. Colours come from Theme.kt.
if javac -d /tmp/contrast tools/ContrastTest.java >/dev/null 2>&1 && java -cp /tmp/contrast ContrastTest > artifacts/contrast.txt 2>&1; then
  echo "contrast: every painted pair passes"
else
  echo "contrast: FAILED"
  cat artifacts/contrast.txt 2>/dev/null || true
fi

if launch_app; then
  # Give the first frame and the Arabic banner time to draw before the still.
  sleep 5
  timeout 30 adb exec-out screencap -p > artifacts/screen-3-app.png || true
  # The Live tab is where the "pieces learned for this theme" line lives; the first screen only shows the
  # first-run card. Tap it by its share of the screen so the capture works at any resolution.
  SIZE=$(adb shell wm size 2>/dev/null | grep -oE '[0-9]+x[0-9]+' | head -1)
  W=${SIZE%x*}
  H=${SIZE#*x}
  # Taps a node by its text, using the accessibility tree rather than guessed coordinates: a fixed tap at the
  # dialog's position missed entirely (measured: screen-3b-live.png was byte-identical to the home still), and
  # the tab bar is RTL, so the visual order is not the order the code thinks it is.
  tap_text() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml artifacts/ui.xml >/dev/null 2>&1 || true
    local point
    # Compose draws a Button as a clickable View wrapping a TextView: the node with the text is not clickable,
    # and the clickable one has no text. tools/ui_tap_point.py walks up to the clickable ancestor; matching the
    # text node alone tapped the section header "تحليل" and the still then read as "the button does nothing".
    point=$(python3 tools/ui_tap_point.py artifacts/ui.xml "$1" 2>/dev/null) || true
    if [ -z "$point" ]; then
      echo "no tappable node with text $1 in the accessibility tree"
      return 1
    fi
    adb shell input tap ${point% *} ${point#* } || true
    echo "tapped $1 at ${point% *},${point#* }"
    sleep 3
  }
  tap_text "فهمت" || true
  # Training mode governs live suggestions and the overlay, not the review screen's analyse button; it is
  # switched on here so the session matches the app's training/review mode.
  tap_text "تشغيل التدريب" || true
  sleep 2
  tap_text "فهمت" || true
  sleep 1
  # Live: the status line "pieces learned for this theme" lives here.
  tap_text "مباشر" || true
  # The start button only exists on the Live screen, so capture is started here, after that tab is open.
  # Start capture so the blank-frame panel is actually exercised. The consent dialog's wording varies by
  # platform version, so the same labels CaptureReadTest uses are tried in turn, polling for up to 20 s.
  # Starting capture first opens the overlay permission screen when that permission is missing, which is what
  # left run 50737106781 sitting on "Display over other apps" instead of the projection dialog. The
  # instrumented test grants it the same way, so the evidence path does too.
  adb shell appops set com.chessvision.ai.debug SYSTEM_ALERT_WINDOW allow || true
  sleep 1
  tap_text "ابدأ التقاط الشاشة" || true
  # Only the MediaProjection dialog's own labels are tapped. A generic "Allow" matched the system settings
  # list instead and left the run on the "Display over other apps" page (measured: screen-3a-capturing.png in
  # run 50734306747 was that settings screen), so the app was never photographed capturing.
  CONSENTED=0
  for i in $(seq 1 20); do
    if tap_text "Start now" || tap_text "Entire screen"; then
      CONSENTED=1
      break
    fi
    # If a settings page opened by mistake, leave it.
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml artifacts/ui.xml >/dev/null 2>&1 || true
    if grep -q 'text="Display over other apps"' artifacts/ui.xml 2>/dev/null; then
      adb shell input keyevent KEYCODE_BACK || true
      sleep 2
    fi
    sleep 1
  done
  echo "consent tapped: $CONSENTED"
  sleep 10
  timeout 30 adb exec-out screencap -p > artifacts/screen-3a-capturing.png || true
  timeout 30 adb exec-out screencap -p > artifacts/screen-3b-live.png || true
  # Import a real frame through the app's own pipeline, then photograph import -> read -> review -> engine.
  # The system photo picker does not survive an unattended run (measured: the picker opened and no image
  # landed), so the debug build accepts the picture path directly; the read is the shipping reader on the
  # same real device frame the JVM harnesses use.
  FRAME_DIR=/sdcard/Android/data/com.chessvision.ai.debug/files
  adb push app/src/androidTest/assets/field_start_02.jpg "$FRAME_DIR/import_frame.jpg" >/dev/null 2>&1 || true
  adb shell am force-stop com.chessvision.ai.debug || true
  sleep 2
  adb shell am start -n com.chessvision.ai.debug/com.chessvision.ai.MainActivity \
    --es import_frame_path "$FRAME_DIR/import_frame.jpg" >/dev/null 2>&1 || true
  sleep 18
  tap_text "فهمت" || true
  tap_text "مراجعة" || true
  sleep 3
  adb exec-out screencap -p > artifacts/screen-3b-review-imported.png || true
  # Measure the pieces as they are drawn: a colour pair list said PASS while eight white pieces were invisible
  # on the light squares, so the board is read out of this screenshot pixel by pixel.
  BOARD_RECT=$(adb logcat -d -s CVBOARD 2>/dev/null | grep -o 'rect=[0-9,]*' | cut -d= -f2 | paste -sd';' -)
  BOARD_FEN=$(grep -o 'text="[rnbqkpRNBQKP1-8/]* [wb] [^"]*"' artifacts/ui-review.xml 2>/dev/null | head -1 | sed 's/^text="//;s/"$//')
  if [ -n "$BOARD_RECT" ]; then
    echo "board rect from logcat: $BOARD_RECT"
    python3 tools/BoardContrast.py artifacts/screen-3b-review-imported.png "$BOARD_RECT" \
        "${BOARD_FEN:-rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1}" artifacts/board-contrast.txt
    case $? in
      0) echo "board contrast: every piece reads" ;;
      2) echo "board contrast: RECT WRONG - the gate did not look at the board, fix the rect before reading any number" ;;
      3) echo "board contrast: GATE_UNAVAILABLE - the screenshot could not be read, so this run says nothing about the board" ;;
      *) echo "board contrast: PIECES BELOW THE BAR" ;;
    esac
  else
    echo "board contrast: no CVBOARD rect in logcat"
  fi
  # Review: the drawn board, which is where a mirrored board shows (the start position's pieces are symmetric,
  # so the file labels a..h from the left are the tell).
  tap_text "مراجعة" || true
  sleep 3
  # Analyse the position the reader produced: this is the proof that the chain runs to the engine and shows
  # its answer on screen, not just that a board was read.
  # The analysis panel sits below the board and Compose only composes what is on screen, so the button is not
  # in the accessibility tree at all until the page is scrolled (measured: "no tappable node with text تحليل",
  # and the poll below then read the missing panel as "analysed"). Scroll it into view first.
  # The section label "تحليل" can be visible at the very bottom edge while the button under it is still behind
  # the navigation bar, and a tap there does nothing (measured: "tapped تحليل at 965,2110", no analysis).
  # Scroll until the label resolves to a point that is actually on the page.
  for i in 1 2 3 4 5 6 7 8; do
    adb shell uiautomator dump /sdcard/ui-pre.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui-pre.xml artifacts/ui-pre.xml >/dev/null 2>&1 || true
    POINT=$(python3 tools/ui_tap_point.py artifacts/ui-pre.xml "تحليل" 2>/dev/null) || true
    if [ -n "$POINT" ]; then
      PY=${POINT#* }
      if [ "$PY" -gt 200 ] && [ "$PY" -lt 2100 ]; then
        echo "analyse button at $POINT"
        break
      fi
    fi
    adb shell input swipe 540 1700 540 1000 300 || true
    sleep 1
  done
  adb exec-out screencap -p > artifacts/screen-3b2-pre-analysis.png || true
  tap_text "تحليل" || true
  # Wait for the engine to answer. Success is the panel showing "أفضل نقلة" with "متحللتش" gone; a panel that
  # is simply not on screen is not an answer, which is why both halves are checked.
  for i in 1 2 3 4 5 6 7 8 9 10; do
    sleep 4
    adb shell uiautomator dump /sdcard/ui-probe.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui-probe.xml artifacts/ui-probe.xml >/dev/null 2>&1 || true
    if grep -q "المحرك مش جاهز" artifacts/ui-probe.xml 2>/dev/null; then
      echo "engine refused to start:"
      grep -o 'text="المحرك مش جاهز[^"]*"' artifacts/ui-probe.xml | head -2
      break
    fi
    if grep -q "أفضل نقلة" artifacts/ui-probe.xml 2>/dev/null && ! grep -q "متحللتش" artifacts/ui-probe.xml 2>/dev/null; then
      echo "analysis answered after $((i * 4))s"
      grep -o 'text="أفضل نقلة[^"]*"' artifacts/ui-probe.xml | head -2
      break
    fi
    if [ "$i" = "4" ]; then
      # Second attempt: the first tap may have landed while the panel was still laying out.
      tap_text "تحليل" || true
    fi
  done
  sleep 1
  timeout 30 adb exec-out screencap -p > artifacts/screen-3c-review.png || true
  adb shell uiautomator dump /sdcard/ui-review.xml >/dev/null 2>&1 || true
  adb pull /sdcard/ui-review.xml artifacts/ui-review.xml >/dev/null 2>&1 || true
  # The corners screen, which is the manual path: a frame the user drags with the grid inside it and a live
  # read. Photographed so the delivery has a still of it, not only a harness.
  tap_text "الأركان" || true
  sleep 3
  # The emulator's projection delivers blank frames, so there is no captured frame to drag the rectangle on;
  # import a real board image instead, which is the same screen and the same code path a user takes.
  adb push app/src/androidTest/assets/field_start_02.jpg /sdcard/Pictures/board.jpg >/dev/null 2>&1 || true
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/board.jpg >/dev/null 2>&1 || true
  tap_text "استيراد صورة" || true
  sleep 4
  # The system photo picker: take the first photo it offers.
  adb shell input tap 180 620 || true
  sleep 4
  adb shell input tap 180 620 || true
  sleep 5
  timeout 30 adb exec-out screencap -p > artifacts/screen-3d-corners.png || true
  adb shell uiautomator dump /sdcard/ui-corners.xml >/dev/null 2>&1 || true
  adb pull /sdcard/ui-corners.xml artifacts/ui-corners.xml >/dev/null 2>&1 || true

  # The screens the review pass has to look at: history and settings (and the licences screen behind settings).
  tap_text "السجل" || true
  sleep 3
  timeout 30 adb exec-out screencap -p > artifacts/screen-5-history.png || true
  tap_text "الإعدادات" || true
  sleep 3
  timeout 30 adb exec-out screencap -p > artifacts/screen-6-settings.png || true
  adb shell input swipe 540 1700 540 900 300 || true
  sleep 2
  timeout 30 adb exec-out screencap -p > artifacts/screen-6b-settings-scrolled.png || true
  tap_text "التراخيص" || true
  sleep 3
  timeout 30 adb exec-out screencap -p > artifacts/screen-7-licenses.png || true
  tap_text "الرئيسية" || true
  sleep 2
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
# The floating card drawn with a board that was actually read, from HudEvidenceTest. It is a render of the
# real card on the device, not a live capture: the emulator's MediaProjection delivers no picture.
# The card drawn with a board that was actually read, from HudEvidenceTest. It is a render of the real card
# on the device, not a live capture. The test writes it to the app's internal files dir because on API 34 the
# adb shell user cannot read /sdcard/Android/data/<package>/files ("cat: ... Permission denied", measured),
# so it is read out with run-as, which runs as the app's own uid.
rm -f artifacts/hud-analyze-enabled.png
# Three routes, each logged, because the first two each failed once: the direct pull on the app's own
# directory is refused to the adb shell user on API 34, and run-as came back empty in run 50990613145.
adb shell ls -l /sdcard/Download/hud-analyze-enabled.png 2>&1 | head -3 || true
timeout 30 adb pull /sdcard/Download/hud-analyze-enabled.png artifacts/hud-analyze-enabled.png 2>&1 | tail -2 || true
if ! (head -c 8 artifacts/hud-analyze-enabled.png 2>/dev/null | grep -q PNG); then
  adb shell run-as com.chessvision.ai.debug ls -l files/ 2>&1 | head -5 || true
  timeout 30 adb exec-out run-as com.chessvision.ai.debug cat files/hud-analyze-enabled.png > artifacts/hud-analyze-enabled.png 2>&1 || true
fi
if [ -s artifacts/hud-analyze-enabled.png ] && head -c 8 artifacts/hud-analyze-enabled.png | grep -q PNG; then
  echo "hud evidence: $(wc -c < artifacts/hud-analyze-enabled.png) bytes"
else
  echo "hud evidence: MISSING"
  rm -f artifacts/hud-analyze-enabled.png
fi
timeout 30 adb exec-out screencap -p > artifacts/screen-4-after-recording.png || true
