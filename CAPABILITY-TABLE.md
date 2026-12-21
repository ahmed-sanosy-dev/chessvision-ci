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

Rows 2, 3 and 8 are the ones that depend on live capture, and they are the only reason the app cannot be
called finished. Row 2's answer is the API 33 attempt; if that fails, the honest statement is "needs
real-device verification", not "works" and not "broken".
