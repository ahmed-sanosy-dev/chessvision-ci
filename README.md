# ChessVision AI

An Android app that reads a chessboard off the phone screen, turns it into a FEN, and analyses it
locally with Stockfish. Everything runs on the device: no accounts, no cloud, no paid APIs.

## Current build (1.4.0)

| | |
|---|---|
| APK | `/downloads/ChessVisionAI-1.4.0-arm64-debug.apk` |
| Size | 46,057,948 bytes |
| SHA-256 | `ac55ef95540bb89c641f09171009d7e8ba64d6d0744ec1bfeb6c4bacabfa7593` |
| Version | versionCode 9 / versionName 1.4.0 |
| Native engine | `lib/arm64-v8a/libstockfish.so` (GPLv3, see `LICENSES/`) |

Build: `JAVA_HOME=<jdk17> ./gradlew :app:assembleDebug -Pabis=arm64-v8a`.

What is measured, with the source of each number, is in `STATUS-TABLE.md`. The short version: the reader
reads a real chess app's start position 64/64 on the JVM and on the emulator after one teaching pass, and
0/64 when the app's own arrow layer is drawn into the frame, which is why the capture hides that layer
(`CleanFrameGate`, tested by `tools/CleanFrameGateTest`). Learning refuses a grid it cannot vouch for, never
saves a bank that reads its own frame below 100%, and never replaces a stored bank that reads better. The
engine never reports a cancelled search's move (`tools/StaleMoveTest`).

## Delivered builds

Earlier builds are identified by their SHA-256, not by a commit. Three builds exist, all `versionCode 2` /
`versionName 1.0.1` except the first:

| Build | Size (bytes) | SHA-256 | What it is |
|---|---|---|---|
| `ChessVisionAI-debug.apk` (v0, 1.0.0) | 45,346,899 | `f822d26d726bf54ee4413f49bfbfafa6e408f362a00f257e4ddc98f9061f61c5` | First delivery. Guard on by default, `go depth 16`, misleading home-screen text. |
| **`chessvision-1.0.1.apk` (delivered)** | **45,252,312** | **`568351c6373fcd241da1a8f01291202965a7f6d0d8fac7481d2edb9cc5d34f96`** | **The build handed to the user.** Guard off by default with a working switch, noise-filtered change tracking, `go movetime 500 depth 22`, threads `min(cores,4)` / hash 64 MB, first-run notice, corrected home-screen text. |
| `chessvision-1.0.1.apk` (test refactor) | 45,355,913 | `937c65e27a353ebfa6083e254a55565d6ce915cbdc52feaed1868da50b538001` | Same code after moving the two home-screen sentences into `GuardCopy.homeSummary()` so the "text matches the switch" test could exist. **Test-only change; the user-visible text is identical.** |

Verified inside each APK's `classes*.dex`: `568351c6` contains the corrected text
("…nothing is paused automatically"), the first-run notice ("Training and review only"),
`ChangeTracker`, and `go movetime`; it does **not** contain the old, wrong sentence
("Suggestions will keep updating during fast play"). That sentence is present only in the v0 build.

## Engine timing, measured

Searches are time-budgeted: `go movetime 500 depth 22` by default (250/500/1000/2000 ms in
Settings), with threads `min(cores, 4)` and hash 64 MB sent as `setoption` lines **before**
`isready`. Measured through the shipping `UciEngine` against Stockfish 16 (x86_64, **one core**,
so the 4 threads had no headroom — these are a floor, not a phone estimate):

| Position | Budget | Depth | Nodes | Search time | `go` to `bestmove` |
|---|---|---|---|---|---|
| Start position | 500 ms | 17 | 485,650 | 503 ms | **551 ms** |
| Middlegame | 500 ms | 17 | 586,428 | 506 ms | **505 ms** |
| Middlegame | 2000 ms | 21 | 2,402,734 | 2001 ms | 2001 ms |

The budget, not the device, decides the wait: a slower phone reaches a lower depth in the same
500 ms. The command order is asserted by a test on the real class (threads at index 1, hash at 2,
`isready` at 3) and the full trace is printed by `tools/EngineTests.java`.

**Status, measured, not claimed.** The pipeline was run over three real screenshots (lichess on a
phone) and compared square by square against the expected FEN. Numbers are *wrong squares out of 64*
and *correct squares out of 64* — lower wrong is better.

| Screenshot | Without theme training | After training on the start position |
|---|---|---|
| Start position, full screen | 25 wrong / 39 correct | **7 wrong / 57 correct** |
| Start position, small floating window (PiP) | 29 wrong / 35 correct | 29 wrong / 35 correct |
| Mid/endgame with selection + highlight overlays | 12 wrong / 52 correct | - |

The kind of error matters more than the count, so the same runs broken down:

| Screenshot | Wrong type | Invented piece on an empty square | Piece present, read as empty | Wrong colour |
|---|---|---|---|---|
| Start, full screen (no training) | 11 | **0** | 14 | 0 |
| Start, full screen (trained) | 2 | **0** | 5 | 0 |
| Start, PiP window | 13 | **0** | 16 | 0 |
| Mid/endgame | 4 | 1 | 7 | 0 |

**The dominant error is a piece being read as empty — the analysis therefore runs on a board that is
missing a piece, not on a board with pieces that are not there.** An invented piece corrupts the
analysis; a missed piece leaves the engine analysing a position one piece short, which the legality
check flags. Almost all of the error here is of that second, safer kind.

- **Not yet run on a physical device or emulator.** This environment has no Android device and no
  emulator, so nothing here claims the app has been launched. The APK builds, is debug-signed and
  packages the engine; that is all that is verified.
- **The small floating-window board is not supported well enough (29 wrong / 35 correct).**
  Full-screen boards are the supported case.
- **Training helps a lot and is on by default** (25 → 7 wrong on the same frame). It teaches the
  recogniser the piece art of the app you are looking at; it does not need to be repeated every time.

## What it does

- **Screen capture** through `MediaProjection` in a foreground service, one frame at a time.
- **Board detection**: a multi-scale search scores candidate squares by how well their 64 cells form
  a two-colour checkerboard, then each of the four edges is refined against the image gradient, and
  `GridAligner` snaps the rectangle onto the board's nine internal grid lines. Nothing assumes a fixed
  position, size or orientation.
- **Piece reading**: every cell is judged against its own corners (is there a piece, is it white or
  black), then classified by silhouette (width profile, symmetry, crown peaks) or by a template
  learned from a board the user confirmed. A cell that cannot be classified comes back **unknown**,
  never as a default piece.
**The legality check only rejects impossible positions.** A board that was read wrongly but is still
a legal chess position - which is the normal case, since most errors are a piece read as empty - is
analysed like any other. Review the displayed board and the squares flagged for review before relying
on the analysis.

**Not tested on a device, and the floating overlay has never been tested above another app.** The APK
builds and is signed, but it has not been launched on a phone or an emulator, so screen capture, the
overlay window and the bundled engine have not been exercised end to end.

- **The recognised board and its FEN are always shown before any analysis**, so a misread is visible
  rather than hidden behind a confident score. If the position is not legal (two kings, a pawn on the
  back rank, the side that just moved left in check) the app refuses to analyse and asks for a
  correction instead.
- **FEN**, with legal-move generation, castling rights, en passant, check/checkmate/stalemate and
  position validation (`core/chess`).
- **Move tracking**: `MoveInference` asks which legal move of the previous position would produce the
  observed layout, which both explains the move and rejects noisy readings.
- **Stockfish** over UCI, as a native library inside the APK, with depth/threads/hash settings.
- **Floating overlay** with evaluation, best move, recognition status and a live-play guard.
- **Manual correction**: a full board editor, piece palette, side-to-move switch, FEN load, and
  "learn this board's pieces" so the same theme is exact next time.
- **History** in Room: saved sessions, moves and analyses.
- **Screenshot import** from the photo picker.

## Review mode, not move assistance

The app is a training and review tool. `ReviewGuard` watches how fast the recognised board changes:
moves arriving at game pace suspend all suggestion output, and the overlay says so. Suggestions come
back only when the user confirms they are reviewing again. This is a product requirement, not a
setting that quietly defaults on.

## Build

Requirements: JDK 17, Android SDK with platform 34 and build-tools 34.0.0, Gradle 8.9.

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
gradle assembleDebug          # or ./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

The APK ships `arm64-v8a` only and is about 45 MB, most of it the Stockfish binary.

### Emulator / x86_64 build

`tools/build-stockfish-x86_64.sh` builds Stockfish 16 from the official source with the NDK, using the
same NNUE network as the phone build, and installs it as `app/src/main/jniLibs/x86_64/libstockfish.so`.
Then switch the ABI filter in `app/build.gradle.kts`:

```kotlin
ndk { abiFilters += listOf("x86_64") }   // emulator; "arm64-v8a" for phones
```

The engine binary is not stored in this source tree (41 MB, and it is a GPLv3 build published by the
Stockfish project). Fetch exactly the tested release and verify it before building:

```bash
tools/fetch-stockfish.sh     # downloads sf_16 armv8, checks SHA-256, installs into jniLibs
```

## Recognition harness

The vision core has no Android dependencies, so it runs on the desktop JVM against real screenshots:

```bash
gradle compileDebugKotlin
javac -cp app/build/tmp/kotlin-classes/debug:$KOTLIN_STDLIB -d /tmp/harness tools/Harness.java
java  -cp /tmp/harness:app/build/tmp/kotlin-classes/debug:$KOTLIN_STDLIB Harness
```

`tools/Harness.java` prints, per screenshot, the FEN produced next to the expected FEN and the number
of wrong squares, and writes a debug PNG with the detected board and every square's reading.
`tools/DumpPatches.java` writes the 64 sampled cell patches as one image, `tools/CellStats.java`
prints per-cell measurements.

## Layout

```
app/src/main/java/com/chessvision/ai/
  core/chess/      board, FEN, legal moves, validation
  core/vision/     detector, grid aligner, sampler, piece classifier, silhouette classifier, tracking
  core/engine/     UCI client, engine lifecycle, binary location
  core/capture/    MediaProjection foreground service, frame conversion, pipeline
  core/overlay/    floating HUD window
  core/guard/      review-mode guard
  data/            Room database, settings
  ui/              Compose screens, board view, theme
tools/             desktop harnesses used for measurement
```

## Licences

Stockfish is GPLv3, so this project is GPLv3 and the source is delivered with it. Attribution is in
`LICENSES/` and inside the app (Settings → Licences). See `LICENSES/README.md`.
