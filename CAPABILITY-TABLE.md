# Capability evidence table

One row per capability. "How proven" names the run id or commit and the artifact. No capability is called
working unless the row says proven yes.

| # | Capability | Proven | How proven | What is missing |
|---|---|---|---|---|
| 1 | Imported board read (screenshot → FEN) | **yes** | Emulator: run 50703943445, ImportReadTest — cold read refused ("Black has 0 kings"), then taught 32 templates at agreement 1.000, then `import read=rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR correct=64/64 legal=true`. App UI: run 50725235083, screen-3c-review.png — the Review screen shows that FEN with the matching board. JVM: tools/ThemeTransfer, flat and grey start screens 64/64. | Nothing on this path. |
| 2 | Live capture (MediaProjection) → board | **no** | Emulator: every run, every scenario — "frame too dark (mean=0)" on all frames; CaptureReadTest "no board was read at all". API 33 attempt: run 50728190928 — CaptureReadTest `expected=rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR got=null correct=0/64`, "no board was read at all"; EngineRunTest fails for the same reason. | Needs real-device verification. Two emulator images (API 34 and API 33) both deliver nothing; the wall is not the image level. Emulator matrix, run 50816370893 (three configurations, one run): swiftshader_indirect on x86_64 booted and every projection frame was mean=0 (92 frames, 14:04:10 to 14:07:31), CaptureReadTest `got=null correct=0/64`; `-gpu host` never booted ("Timeout waiting for emulator to boot", 900 s); the arm64 image was refused ("Avd's CPU Architecture 'arm64' is not supported by the QEMU2 emulator on x86_64 host"). |
| 3 | Engine analysis of a captured position | **no** (device) / **yes** (protocol) | Protocol on the JVM: tools/StaleMoveTest — start, cancel, start delivers `[e2e4]` only, control delivers `[a2a3]`; tools/EngineTests timings (500 ms budget → 505–551 ms to bestmove). Device: EngineRunTest fails because there is no captured position to analyse. | A captured frame on a device to feed the engine. |
| 4 | Arabic / RTL screens | **yes** | Runs 50722930900 and 50725235083: screen-3b-live.png (Live, "القطع مش متعلمة — دوس علّم"), screen-3c-review.png (Review, FEN + board), screen-1-home.png (first-run card + training dialog). Board mirroring in RTL found here and fixed (a9db6fc), verified by the same stills. | Nothing observed. |
| 5 | Teaching once per theme | **yes** | Run 50703943445 ImportReadTest: taught=32, agreement=1.000, then 64/64. JVM tools/ThemeTransfer: each of flat, grey and brown learns 32 at 1.000 and reads 64/64 after being taught. On the target app's own boards (commit 414d352) teaching then reading gives 64/64 at both cell sizes on both themes — see row 12; before that fix, teaching a board the reader had just read 64/64 cold turned it into "WHITE has 26 pawns". | Nothing on this path. |
| 6 | Per-theme banks | **yes** | Bank key measured per frame: flat and grey `L22-D16-C15-H0`, brown `L27-D18-C33-H3` (tools/ThemeTransfer + ThemeSignature). A bank taught on one theme reads its own theme 64/64 and another theme 0/64, which is why banks are keyed. | The key separates themes by brightness and hue; two themes identical in both still share a key, and the save guard is what protects them. |
| 7 | Guard on learn save | **yes** | Save refuses below 100% read-back of the confirmed board, and refuses to replace a stored bank that reads the frame better (MainViewModel.refuseToSave, CVLEARN log lines). Grid: tools/ShiftLearn — a 25% cell shift and a 50% shift are refused at learn time; a correct grid learns 32 at 1.000 and reads 64/64. | Nothing measured against a real user's mistake yet. |
| 8 | Live-play guard, kept separate from accuracy | **partly** | Code: guard off by default in the declaration and in load(); live analysis only in training/review mode; U-1..U-4 text checks. tools/CalibrationFramesTest 6/6 including "foreground screen is not read". | No end-to-end device run of a real game with the guard active, because live capture itself is not proven (row 2). |
| 9 | Floating panel / arrow over the game (needs "Display over other apps") | **partly** | The permission is requested when capture starts (MainActivity.startCapture → ACTION_MANAGE_OVERLAY_PERMISSION) and the result is reported ("إذن الكارت العايم ممنوح" / "مطلوب"). Measured in run 50734306747: the system page showed ChessVision AI as "Not allowed", so the app's overlay cannot be drawn in a default install. Without the permission the button now says "الإذن مطلوب: اسمح بالعرض فوق التطبيقات" and opens the grant screen (commit after a816ca0). | No screenshot of the panel actually drawn over another app, because the emulator has no other app to draw over and the permission is not granted by default. Needs real-device verification. |
| 10 | Honest degradation when capture delivers nothing | **yes** (by test) | The rule lives in CaptureHealth (blank below mean luma 6; warning after six blank frames while capture is active) and tools/CaptureHealthTest asserts it, 10 of 10, including "the measured real frame mean 88.2 is not blank" and "capture off never warns". The Live screen shows "الشاشة مش بتبعت صورة" with the reason and a button to the import route when the rule fires. | Screenshot: run 50816370893, artifacts/screen-3a-capturing.png — the Live screen with the "بيصوّر" badge and the warning "مفيش رقعة ظاهرة. افتح تطبيق شطرنج، خلّي الرقعة كاملة في الشاشة، وتأكد إن الشاشة مش في طبقة غامقة." on screen. Earlier attempts (four, each failing on a different step of the automation, never on the app) produced no still; this one did. |

| 11 | First-run instruction on the Live tab (Arabic, numbered) | **yes** (by test) | The rule lives in FirstRunGuide (shown while capture is off, hidden once capture runs) and tools/FirstRunGuideTest asserts it: six numbered steps, each present in both res/values/strings_ui.xml and res/values-ar/strings_ui.xml, the Arabic ones in Arabic script, the order (1 install, 2 start capture, 3 open the chess app at its start position, 4 teach, 5 set the corners by hand if the reading is wrong, 6 where the analysis appears) plus the caution line "teach while the game is at its start". The first version of the list put teaching before capture, which asked for a button that is not on the screen (the teach card only exists while capture runs); that order was corrected before any build shipped with it., and that the two files declare the same keys (no silent English fallback in an Arabic screen). The screen builds: `./gradlew :app:assembleDebug -Pabis=arm64-v8a` succeeds at the commit below. | No screenshot of the panel: the emulator jobs do not start at all (run 50789794742, all three jobs: "The job was not started because recent account payments have failed or your spending limit needs to be increased"). Proven by test and by compile, not by still. |

| 12 | Reading the target app's own board (com.shenmareparas.chess) | **yes** (server, JVM) | Two board images from the app's official store listing, read through the shipping reader with the board corners given (its manual-calibration path). Green theme, start position: cold **64/64**, FEN identical to the picture, 441 ms; after teaching **64/64**, 249 ms. Brown theme, mid-game after 23...axb6: cold refuses ("White has 0 kings"); after teaching **64/64** at both cell sizes, FEN `r3r1k1/1p3pbp/1pp3p1/8/2b5/Q1n2N2/P4PPP/3R2KR`, 273 ms. At half size: cold refuses, taught 64/64 on both themes. Every refusal is explicit; no square count between 0 and 64 is produced. Stockfish 19 depth 20: start `e2e4` (+0.30), the brown position `a3b4` (-7.39). Harnesses: tools/TargetAppRead, tools/RawRead. | Not measured on a device, and only two of the listing's five images contain a full board. Auto-detection picks the wrong quad on those collage images, so the corners have to be given. |

Rows 2, 3 and 8 are the ones that depend on live capture, and they are the only reason the app cannot be
called finished. Row 2's answer is the API 33 attempt; if that fails, the honest statement is "needs
real-device verification", not "works" and not "broken".

## The emulator matrix: what was tried and what it measured

Run 50816370893 (commit 1812664, three jobs, one run each, dispatched after the repository was made public so
Actions would start again). The first matrix attempt, run 50789794742, never ran a step at all: the account's
Actions were blocked ("The job was not started because recent account payments have failed or your spending
limit needs to be increased").

| Configuration | Did the emulator boot? | Blank? | Mean luma | Squares read |
|---|---|---|---|---|
| `gpu-swiftshader`, x86_64, API 34 | yes | **yes** — 92 frames, every one | **0.0** | **0/64** (`got=null`) |
| `gpu-host`, x86_64, API 34 | **no** — "Timeout waiting for emulator to boot" after 900 s; the log says `Your GPU cannot be used for hardware rendering` and `Failed to create vulkan instance … VK_ERROR_INCOMPATIBLE_DRIVER` | not measured | not measured | not measured |
| `gpu-swiftshader`, arm64-v8a, API 34 | **no** — `FATAL | Avd's CPU Architecture 'arm64' is not supported by the QEMU2 emulator on x86_64 host. System image must match the host architecture.` | not measured | not measured | not measured |

Controls in the same run: 5 of 7 instrumented tests passed — `ImportReadTest` (the imported real frame, mean
88.2), `RealAppReadTest`, `SmokeTest`, and the two guard tests. The two failures were `CaptureReadTest`
(`got=null correct=0/64`) and `EngineRunTest` (no position to analyse).

What this settles: the renderer is not the wall. The only configuration that boots on a stock GitHub runner is
software rendering, and under it MediaProjection hands over mean=0 frames for the whole capture window. An arm64
image would need an ARM runner (macOS ARM or self-hosted). Live capture still needs a real device, which is what
row 2 says.

Two defects in this workflow's own script are known and are not the app's: the multi-line `{ … }` block is
executed one line at a time by the emulator action, so `/usr/bin/sh -c {` fails with "Syntax error: end of file
unexpected" after the tests and screenshots have already run; and all three matrix jobs upload an artifact named
`verification`, which `upload-artifact@v4` refuses to duplicate, so only the first job's evidence survives.
