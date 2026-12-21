# Capability evidence table

One row per capability. "How proven" names the run id or commit and the artifact. No capability is called
working unless the row says proven yes.

| # | Capability | Proven | How proven | What is missing |
|---|---|---|---|---|
| 1 | Imported board read (screenshot → FEN) | **yes** | Emulator: run 50703943445, ImportReadTest — cold read refused ("Black has 0 kings"), then taught 32 templates at agreement 1.000, then `import read=rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR correct=64/64 legal=true`. App UI: run 50725235083, screen-3c-review.png — the Review screen shows that FEN with the matching board. JVM: tools/ThemeTransfer, flat and grey start screens 64/64. | Nothing on this path. |
| 2 | Live capture (MediaProjection) → board | **no** | Emulator: every run, every scenario — "frame too dark (mean=0)" on all frames; CaptureReadTest "no board was read at all". API 33 attempt: run 50728190928 — CaptureReadTest `expected=rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR got=null correct=0/64`, "no board was read at all"; EngineRunTest fails for the same reason. | Needs real-device verification. Two emulator images (API 34 and API 33) both deliver nothing; the wall is not the image level. |
| 3 | Engine analysis of a captured position | **no** (device) / **yes** (protocol) | Protocol on the JVM: tools/StaleMoveTest — start, cancel, start delivers `[e2e4]` only, control delivers `[a2a3]`; tools/EngineTests timings (500 ms budget → 505–551 ms to bestmove). Device: EngineRunTest fails because there is no captured position to analyse. | A captured frame on a device to feed the engine. |
| 4 | Arabic / RTL screens | **yes** | Runs 50722930900 and 50725235083: screen-3b-live.png (Live, "القطع مش متعلمة — دوس علّم"), screen-3c-review.png (Review, FEN + board), screen-1-home.png (first-run card + training dialog). Board mirroring in RTL found here and fixed (a9db6fc), verified by the same stills. | Nothing observed. |
| 5 | Teaching once per theme | **yes** | Run 50703943445 ImportReadTest: taught=32, agreement=1.000, then 64/64. JVM tools/ThemeTransfer: each of flat, grey and brown learns 32 at 1.000 and reads 64/64 after being taught. | Nothing on this path. |
| 6 | Per-theme banks | **yes** | Bank key measured per frame: flat and grey `L22-D16-C15-H0`, brown `L27-D18-C33-H3` (tools/ThemeTransfer + ThemeSignature). A bank taught on one theme reads its own theme 64/64 and another theme 0/64, which is why banks are keyed. | The key separates themes by brightness and hue; two themes identical in both still share a key, and the save guard is what protects them. |
| 7 | Guard on learn save | **yes** | Save refuses below 100% read-back of the confirmed board, and refuses to replace a stored bank that reads the frame better (MainViewModel.refuseToSave, CVLEARN log lines). Grid: tools/ShiftLearn — a 25% cell shift and a 50% shift are refused at learn time; a correct grid learns 32 at 1.000 and reads 64/64. | Nothing measured against a real user's mistake yet. |
| 8 | Live-play guard, kept separate from accuracy | **partly** | Code: guard off by default in the declaration and in load(); live analysis only in training/review mode; U-1..U-4 text checks. tools/CalibrationFramesTest 6/6 including "foreground screen is not read". | No end-to-end device run of a real game with the guard active, because live capture itself is not proven (row 2). |
| 9 | Floating panel / arrow over the game (needs "Display over other apps") | **partly** | The permission is requested when capture starts (MainActivity.startCapture → ACTION_MANAGE_OVERLAY_PERMISSION) and the result is reported ("إذن الكارت العايم ممنوح" / "مطلوب"). Measured in run 50734306747: the system page showed ChessVision AI as "Not allowed", so the app's overlay cannot be drawn in a default install. Without the permission the button now says "الإذن مطلوب: اسمح بالعرض فوق التطبيقات" and opens the grant screen (commit after a816ca0). | No screenshot of the panel actually drawn over another app, because the emulator has no other app to draw over and the permission is not granted by default. Needs real-device verification. |
| 10 | Honest degradation when capture delivers nothing | **yes** (by test) | The rule lives in CaptureHealth (blank below mean luma 6; warning after six blank frames while capture is active) and tools/CaptureHealthTest asserts it, 10 of 10, including "the measured real frame mean 88.2 is not blank" and "capture off never warns". The Live screen shows "الشاشة مش بتبعت صورة" with the reason and a button to the import route when the rule fires. | No screenshot of the panel: the emulator could not be photographed in the capturing state (four attempts, each failing on a different step of the automation, never on the app). Proven by test, not by still. |

| 11 | First-run instruction on the Live tab (Arabic, numbered) | **yes** (by test) | The rule lives in FirstRunGuide (shown while capture is off, hidden once capture runs) and tools/FirstRunGuideTest asserts it, 27 of 27: four numbered steps, each present in both res/values/strings_ui.xml and res/values-ar/strings_ui.xml, the Arabic ones in Arabic script, the order (1 install, 2 teach from the start position, 3 open the chess app with the whole board visible, 4 start capture), and that the two files declare the same keys (no silent English fallback in an Arabic screen). The screen builds: `./gradlew :app:assembleDebug -Pabis=arm64-v8a` succeeds at the commit below. | No screenshot of the panel: the emulator jobs do not start at all (run 50789794742, all three jobs: "The job was not started because recent account payments have failed or your spending limit needs to be increased"). Proven by test and by compile, not by still. |

Rows 2, 3 and 8 are the ones that depend on live capture, and they are the only reason the app cannot be
called finished. Row 2's answer is the API 33 attempt; if that fails, the honest statement is "needs
real-device verification", not "works" and not "broken".

## The emulator matrix that is queued, and what each configuration would prove

Run 50789794742 (commit 1812664) was the bounded matrix: three configurations, one run each, then stop. None
of the three jobs started, because of the account's Actions billing block, not because of the workflow — the
matrix expanded correctly (the three job names appear on the run page) and each job died before its first
step. When Actions can run again this is one `workflow_dispatch` of `.github/workflows/emulator.yml`, with
nothing left to rediscover:

| Configuration | Emulator | What it would prove | What a blank result would mean |
|---|---|---|---|
| `gpu-swiftshader` | x86_64, API 34, google_apis, pixel_6, `-gpu swiftshader_indirect` | Whether CaptureReadTest can read a board when the GPU is emulated in software — the mode the app has never been measured under. | The blank frames are not a host-GPU artefact. |
| `gpu-host` | x86_64, API 34, google_apis, pixel_6, `-gpu host` | Whether the default host GPU path is what hands over empty frames. This is the renderer the earlier all-black runs used implicitly. | The host renderer is not the wall either, which points at MediaProjection itself on this emulator. |
| `gpu-swiftshader-arm64` | arm64-v8a, API 34, google_apis, pixel_6, `-gpu swiftshader_indirect` | Whether the wall is the x86_64 image rather than the GPU mode, and whether the arm64 APK behaves the same. | The ABI is not the wall; live capture then needs a real device, not another image. |

Each configuration reports three numbers and nothing else: whether the frames are blank, the mean luma of the
frames that arrived, and whether a board was read (correct squares out of 64). CaptureReadTest and
EngineRunTest are the tests that decide it; ImportReadTest and RealAppReadTest pass in every run so far and
are the control.

