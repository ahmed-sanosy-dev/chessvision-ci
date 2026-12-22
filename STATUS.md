# ChessVision AI — working notes

## State (18 Dec, 09:46) — NCC on raw patches WORKS; 1.2.0 built
**The parent's tip was right.** Matching **raw mean-subtracted unit-norm cell patches by NCC**,
used as a 1-NN over templates learned from a confirmed board, beats every mask-based attempt:

| path | f008 | f020 |
|---|---|---|
| teach f008 -> read f020 (shipping code) | - | **64/64**, legal |
| teach f020 -> read f008 (shipping code) | **61/64** | - |
| teach image-809e18e1 -> read f008 / f020 | **61/64** | **64/64** |
| cold (no templates) | 28 | ~30 |

Key change: when the bank has templates, **the NCC match decides occupancy as well as the piece**
(`PieceClassifier.classify` returns early on a strong match). Before that, the ink gate marked 27-28
cells empty and the templates never got a chance - that was the whole gap between 35 and 64.
Templates are per-scale (30% buckets), so a new screen size needs one more teaching pass.

Also in 1.2.0: `GridLines.find(..., strict=false)` for measurement tools only; the app still refuses
a grid it cannot vouch for.

## State (18 Dec, 07:29) — v1.1.0 built: manual corners + correction + learning
**The breakthrough:** on the target app's theme, with corners set by hand, the read goes
**36/64 cold -> 63/64 after one "learn from this board" pass, FEN legal** (command:
`java -cp ... ProbeFrame`). That is the "works now, improves over time" path he asked for.

**Shipped in 1.1.0 (versionCode 3):**
- **Calibrate screen** (nav: "Corners"): shows the newest frame, user taps four corners, saves them;
  `AppContainer.parseQuad` + `FrameProcessor.manualQuadProvider` make every later read use them.
- **Review screen** now shows the exact FEN used, side to move, castling rights and en passant.
- **Learning** from a confirmed board (`learnFromTemplates`) already existed; the corner path feeds it
  a correct grid, which is what turns 36 into 63.
- **Live capture makes no engine calls at all**: `CaptureService` no longer calls `engine.analyze`
  (grep count 0), and the overlay's analyse button only reports that analysis is off while capturing.
- Background estimation now comes from the **flattest cells of each parity** (an empty square is
  flat, a piece always adds edges), which fixed the all-ones masks.

**Generalisation test (18 Dec, 07:30) - the 63/64 does NOT generalise.** Trained on
`image-809e18e1` only, then read other frames of the same app/theme with their own hand-measured
corners (f008/f020 corners: 32,138 -> 325,430):
- f008: cold **29/64**, after learning **34/64**
- f020: cold **35/64**, after learning **39/64**
So 63/64 was fit to the teaching frame. Learning from one frame transfers only ~5 squares. The
dominant error is still `missedPiece` (23-28 of 64): the piece-type stage, not the grid, is what
holds the reader back. Do not quote 63/64 to the user.

**Gate status for v1:** (1) manual corners: grid correct, cold 36/64, **after teaching 63/64** - the
50/64 cold target is NOT met; (2) one correction changes the FEN and the corrected position is
legal so analysis runs - PASS (`tools/CorrectionTest.java`); (3) teaching improves the next read
36 -> 63 - PASS; (4) zero engine calls in live capture - PASS (grep 0).

**Classifier study (18 Dec, 09:40) - leave-one-frame-out over 10 frames / 640 cells**
(`tools/DumpFeatures.java` -> /downloads/features.csv, 32x32 ink masks; evaluated in Python):

| Classifier / features | total | f008 | f020 |
|---|---|---|---|
| nearest class centroid, raw 32x32 mask | **333/640** | **40** | **48** |
| nearest centroid, mask + ink + row/col profiles | 333/640 | 40 | 47 |
| 3-NN Jaccard, raw | 277/640 | 46 | 41 |
| 5-NN Jaccard, aligned | 298/640 | 43 | 37 |
| nearest centroid, bbox-normalised 16x16 | 75/640 | 14 | 15 |
| occupancy-split (ink threshold + type) | 258/640 | 40 | 48 |
| cosine on L2-normalised mask | 28/640 | 4 | 6 |

**Conclusion: this route does not reach 50/64 on both of the target-app frames.** Best is 40 and 48 (the
shipping code does 34 and 39, so the mask-centroid would be a real ~+6..9 gain, but still short).
The reason is measurable: the ink mask depends on piece position and size inside the cell, which
change with theme, screen scale and piece style; bbox normalisation destroys the size cue that
separates pawn from rook (75/640), and nothing else recovers it. Getting past this needs a learned
model (TFLite CNN) trained on a much larger labelled set - a different project scale, not more
threshold tuning.

**Next:** raise the cold read (per-parity square colour still mis-assigns some cells; the a1 mask is
shifted ~2px right, suggesting a half-cell sampling offset), then the overlay corner picker so the
user can calibrate over another app instead of inside ours.

## State (17 Dec, 22:47) — vision rework in progress, GATE NOT MET
A 1.0.1 device install and the reader failed on the board. Root causes measured, work started:

**Done in code (compiles, not yet shipped):**
- `core/vision/GridLines.kt` (new): the grid is now built from the board's own lines, not from
  dividing the detector's rectangle by eight. Median brightness step per column/row ignores pieces,
  a lattice sweep (spacing 0.7x..1.4x the coarse guess, full phase sweep) finds the nine lines,
  each line is pulled to a sub-pixel centroid, and a straight line is fitted. Evenness is reported as
  the median absolute residual over the square size.
- The best few lattices of each axis are combined and scored by **checkerboard contrast** of the
  resulting 8x8 grid (`GridLines.checkerContrast`), which is what rejects clock bars, chat bubbles
  and toolbars that also have edges.
- `GridAligner.alignDetailed` returns `ok/reason`; `BoardReader.read` refuses to read a grid that
  fails the evenness/squareness check and says why (`RecognitionResult.gridOk/gridReason`).

**Measured now (command: `java -cp ... Gate`):** 4 of 9 images find a grid. Correct squares out of 64:
frame-576 30 (was 17), grey "Your turn" - , PiP 32, video f008 29, lichess fullscreen/endgame still
rejected by the grid check. **None passes the 60/64 gate.**

**The next blocker is the classifier, not the grid.** With a grid accepted, the error breakdown is
almost entirely `missedPiece` (30-32 of 64) with 0-3 invented: on these themes the piece covers the
cell corners, so the corner-based background estimate swallows the piece and the cell reads empty.
That needs a colour-independent replacement: square colour by checkerboard parity from the board's
two dominant luma modes, piece mask by distance from that square colour, occupancy by mask area,
colour by mask-vs-square brightness, type by silhouette shape.

**Cell-level probe (tools/CellProbe.java, correct corners on image-809e18e1):** pieces ARE now
detected — a1/a8/h8 read as rooks, e1/e8/a2/e4/h2 read as occupied with ink 0.28-0.52 — but
`type = null` with confidence 0.33-0.43, and `BoardReader.buildBoard` drops a null type, so those
squares come out of the FEN as empty. That is the whole of the remaining "missed piece" error.

Two concrete bugs found by the probe, to fix next:
1. **Square colour is picked by the cell's corners**, so a piece that covers the corners makes the
   cell's own square colour wrong; then the square itself becomes "ink" and the >0.90 wash guard
   turns the cell into empty (e5 reads empty although it holds a black pawn).
   Fix: assign the square colour by **grid parity** from the two fitted modes, and resolve the
   global parity ambiguity once per board by picking the assignment with the lower total ink.
2. **Type must not be null.** `SilhouetteClassifier` cannot type this theme (thin/solid shapes at
   this size); the fallback must return a best guess plus `needsReview`, and the board build should
   keep a best guess rather than silently emptying the square.

**Hypotheses tested and REJECTED (numbers from Gate, don't retry these):**
- *Square colour by grid parity with a global "least total ink" flip test*: frame 29 -> 23,
  video 29 -> 23, invented pieces 3 -> 11. The flip test picks the wrong assignment because pieces
  are not a minority on a full board (32 of 64 squares hold one).
- *Silhouette always returns its best guess instead of null*: type errors 0 -> 7..12 and the total
  got worse; a confident wrong piece is worse than an admitted gap, as the original comment said.

**Root cause found for the typing failure (23:12): the ink masks are all-ones.** Dumped 16x16 masks
(`tools/DumpMasks.java` -> /downloads/masks.csv) for known squares: a2 (white pawn), a1 (rook),
d4 (empty), e1 (king) all come out completely filled. The cause is the board background estimate:
`BoardReader.assignBackgrounds` returns light=178.2 / dark=128.0 on image-809e18e1, while the real
square colours are ~141 and ~120, so every cell differs from its assumed square colour by more than
the threshold and becomes solid ink. That also explains why a mask-centroid classifier scored 9.4%
(leave-one-image-out) - it was classifying noise.

**Next fix, concrete:** estimate the two square colours from a **histogram of the board area** (two
dominant luma peaks separated by >8), not from per-cell corner medians. Then re-dump the masks and
only then judge any shape classifier. Nothing about the piece model can be evaluated until the
masks are real silhouettes.

**Still the blocker:** typing. The mask is right (CellProbe shows ink 0.28-0.52 on the right
squares), but `SilhouetteClassifier` cannot name the piece on these themes: band widths and peak
counts are tuned for the lichess set, and a solid chess.com-style silhouette with a wide base does
not match them. Reaching 60/64 on five different themes needs a real piece-shape model
(normalised mask, per-theme scaling, and either a much better feature set or a small learned
classifier trained from the boards themselves), not more threshold tuning.

**Product decision recorded (17 Dec, 23:06):** no arrow, no evaluation and no engine call in live
capture mode - diagnosis only (grid, uncertain squares, "analysis is off during live play"). Full
drawing (arrow, start/end squares, uncertain squares, evaluation) belongs to review mode on the
app's own board. A negative test must prove zero `go` commands from the overlay and auto-analyse
paths in live mode.

**Not started:** overlay drawing on the board (arrow + start/end squares + uncertain squares),
manual 4-corner correction UI, legality gate before every analyse call, engine-death handling.

**Orientation, as it works today:** `BoardReader.read` tries all four rotations and scores each by
confidence + legality + kings found - validation problems - back-rank pawns + a small (+0.08) bonus
for rotation 0 + similarity to the previous board. `sideToMove` is `PositionValidator.inferSideToMove`,
which keeps the position's side only when both sides validate. So it is not hard-coded to `w`, but the
previous-board similarity term can hold a wrong rotation while tracking.

## State (17 Dec, 18:5x) — 1.0.1 delivered
- Delivered build: **45,252,312 bytes, sha256 `568351c6…4f96`, versionCode 2, versionName 1.0.1,
  arm64-v8a only**. Parts and hashes are in README ("Delivered builds").
- A later build (`937c65e2…`, 45,355,913) differs only by moving the home-screen sentences into
  `GuardCopy.homeSummary()` for a test; user-visible text identical. Not delivered.
- No git repository here, so builds are identified by SHA-256.
- Guard: off by default, switch wired, noise-filtered by `ChangeTracker` (unique legal move + two
  consecutive frames). First-run notice uses `reviewModeAcknowledged`.
- Engine: `go movetime 500 depth 22`, threads `min(cores,4)`, hash 64 MB, options sent before
  `isready`. Measured: 500 ms -> depth 17, ~485k nodes, 551 ms from `go` to `bestmove`.
- Still not run on a device or emulator; overlay above another app untested.

## State (17 Dec, 13:52)
- Project builds: `assembleDebug` -> `app/build/outputs/apk/debug/app-debug.apk` (97 MB with Stockfish 18 arm64).
- APK is debug-signed, minSdk 26, targetSdk 34, contains `lib/arm64-v8a/libstockfish.so` (SF 18, 109 MB).
- **Not run on any device**: this environment has no Android device or emulator. Nothing claims otherwise.
- Engine binary plan: ship **Stockfish 16** (41.7 MB -> APK ~33 MB, fits Telegram's 50 MB). SF18 stays optional.

## Recognition accuracy on the user's three real screenshots
Harness: `tools/Harness.java` (+ `DumpPatches`, `CellStats`, `Probe2`), compiled against
`app/build/tmp/kotlin-classes/debug` and the Kotlin stdlib.

| screenshot | start | now (cold) | now (calibrated) |
|---|---|---|---|
| start fullscreen | 49/64 | 25/64 | **7/64** |
| start PiP window | 48/64 | 29/64 | 29/64 |
| endgame + highlights | 43/64 | 12/64 | - |

Fixed:
1. `GridAligner` snaps the rectangle onto the board's nine grid lines.
2. Cell sample span was 0.10 instead of 1/8 (grid compressed into 80% of the board).
3. Parity/background model rebuilt: each cell now judges itself against its own corners
   (`PieceClassifier.ringMeanOf`), so no board-wide colour model is needed.
4. Orientation is chosen with chess rules (back-rank pawns are penalised), not pixel confidence.
5. Silhouette classifier replaces the pixel-NCC default; unknown squares come back UNKNOWN, never ROOK.

Round 3 (multi-scale matching) result:
- Edge-map template vector: no change on its own (7/64 start, 29/64 PiP).
- Area-averaged sampling: **regressed the PiP from 29 to 39** -> reverted to point sampling.
- Per-scale templates (`TemplateBank.Entry.cellSizePx`, 30% scale buckets): in place, no regression,
  but it only helps once templates exist at the PiP's scale, which needs a calibration frame per size.
- Conclusion: the PiP gap is a resolution/antialiasing problem, not a matching-metric problem.
  Recorded as a known limitation rather than chased further.

Delivery state:
- `app/src/main/jniLibs/arm64-v8a/libstockfish.so` is now **Stockfish 16** (41.7 MB) so the APK
  lands near 33 MB and can be sent over Telegram.
- `assembleDebug` was running at the end of this session; the APK on disk is still the 97 MB SF18 one.

Open:
- Calibrated read of the same frame is 7/64, not 0. The wrong cells are those where the piece art
  covers the cell corners, so the "empty colour" estimate drifts (rank 1-2 of the start position).
- PiP board (cell ~43 px vs ~69 px) does not benefit from templates learned at full size: the
  normalised template does not transfer across that scale. This is the main remaining blocker.
- Legality not yet used as a filter on the reading.
- Robolectric tests for MainActivity + navigation not started.
- README, LICENSES/, zip, Stockfish 16 swap for the 33 MB APK.

## 18 Dec: training-switch regression and release hold
A test of isolated state does not prove the button works. Start the test from the action the user taps. 1.3.0 flips training in both the Activity and the Service. The staged fix sends the requested value to the service and applies it idempotently. The desktop preview is not evidence of Android rendering, touch handling, screen capture, or engine calls from the switch.

1.3.1 (versionCode 6) builds locally: 45,293,868 bytes, SHA-256 `f8b522b400da93539e947b6202142223a9f2acacba952115f2636fdf5a5d5069`. Held: adb reports no device, no emulator installed. Isolated TrainingGateTest passes but none of the Android click-to-engine regression tests, including mutation checks, have run. No APK transferred. A live training toggle does not establish what app or opponent is on screen.

Superseding 1.3.1 candidate: single `TrainingController` owns the setting, shown in Compose via its read-only flow. Switch confirmation sends an explicit Boolean; CaptureService is the only writer and resets on service creation and capture stop. The pure controller test passed five cases; the same scenario checks failed four cases against the reduced double-toggle fixture. `tools/check-training-wiring.py` passed the source wiring check. No Android UI click, MediaProjection, or end-to-end engine test. Final build is 45,419,617 bytes, SHA-256 `9004bc620cc6f73e560f5fa9dfcd86b13495b909aab4ecfff9acb4919b4924a9`. Training must be used only where engine help is allowed; opponent type is not detected.

## State (19 Dec, 19:58) — MEASURED BASELINE ON A REAL CORPUS; ROOT CAUSE FOUND
First honest end-to-end measurement of the shipping pipeline over a labelled corpus
(`tools/make_corpus.py` -> 300 boards: 10 open piece sets x 5 themes x 6 positions x 4 cell sizes,
ground-truth FEN per image; `tools/CorpusEval.java` runs the shipping `BoardReader`).

| metric | value |
|---|---|
| board detected | 249/300 (83.0%) |
| mean correct squares | 33.3 of 64 (30.7 wrong) |
| frames at >=60 of 64 correct | 0/300 |
| FENs that are legal | 2/249 |

**Root cause of the read failures: the grid's cell PHASE is wrong.** A checkerboard score is
periodic with the cell size: shifting the candidate by exactly one cell swaps every colour and the
pattern still alternates perfectly, so the coarse search cannot tell the board from the same board
shifted by whole cells. Measured examples (cell px -> detected x0 vs true x0):
34 -> 369 vs 404 (exactly one cell), 44 -> 272 vs 364, 58 -> 365 vs 308 with the wrong side (231 vs
463), 76 -> 82 vs 236. `refine()` only searches +/-0.45 cell, so it cannot repair a one-cell slip.
A border-score disambiguation was written and measured: detection dropped 83% -> 69%, so it is NOT
wired in (see the note in `BoardDetector.detect`). The next attempt must score phase candidates on
the board's outer frame/border geometry, not on luma steps that also exist between two squares.

Fixed this round and measured: coarse size ramp now starts at 12% of the short edge instead of 30%
(a 272 px board was never a candidate), and a relaxed grid fit is tried before a frame is refused
(detection 60% -> 83% together).

New: `tools/make_templates.py` builds `app/src/main/assets/synthetic_templates.bin` (144 templates,
113 KB: 6 open piece sets x 12 pieces x 2 square colours, rendered at the app's own 28x28 framing).
`SyntheticTemplates` loads it and `PieceClassifier` matches against it when no board has been
taught. Neutral so far (33.3 vs 35.8 mean correct) because the grid is still shifted; it can only
pay off after the phase fix.

CI: private repo `frame-sanosy-dev/chessvision-ci`, workflow `.github/workflows/emulator.yml`
(x86_64 API 34 emulator with KVM, BoardLab test app + instrumented tests). Run 50519917566: build
step green, emulator step running. `ci/emulator.yml.template` is the editable copy (the access token
used for CI has no `workflow` scope, so workflow edits go through the GitHub web UI).

### Cell-phase: two attempts, both measured worse, both reverted
1. Border-luma score over phase candidates: detection 83% -> 69%. Reverted.
2. `refine()` widened to +/-1.25 cell, "outermost strong edge wins": detection 83% -> 56.7% (the
   outermost strong line is often the page edge outside the board, so the quad grows). Reverted.
The tree is back at the measured best (83% detection, 33.3 of 64 correct). Next idea that has not
been tried: fit the 8 outer cell colours to the board's own border ring, or resolve phase with the
four board corners (a shifted grid puts the board's corner arcs/coordinates inside cells).

## 19 Dec 20:44 — CELL PHASE CRACKED (measured), accuracy now moving
Diagnosis, measured over 214 detected frames: **phase correct 0/214**, mean offset dx=-65 px,
dy=-76 px. The coarse checker score ties across whole cells, so the search always returned the
top-left-most tied candidate, and `GridAligner` then re-introduced the same shift.
`tools/CorpusEval.java` now reports SIZE and PHASE separately, which is what made this visible.

Fix that works: score phase candidates on **inside-vs-outside edge roughness** — the board's own
cells alternate just inside the border, page background is flat just outside, so
`inside - outside` is maximised at the true phase (search window +/-4 cells, then refine sub-cell).
Also: the aligner is skipped when the detector's score is >= 0.45, because re-fitting grid lines
threw the resolved phase away.

| measurement (60-image slice) | before | after |
|---|---|---|
| phase correct | 0/46 (0%) | **25/40 (62.5%)**, mean dx=-4.7 px |
| frames >=60 of 64 correct | 0/60 | **10/60** |
| mean correct | 33.5 | 34.0 |
| detection | 85.0% | 80.0% |

Still short of shippable (needs >=95% detection and >=90% of frames at >=60/64). Next: the
detector is now phase-correct but geometrically loose (SIZE 83%), so the edge refinement and the
grid-line fit need to work *inside* the settled phase instead of replacing it.

## 19 Dec 21:29 — ORACLE MEASUREMENT: the classifier is fine, geometry is everything
`CorpusEval <dir> 60 oracle` feeds the reader the **exact** board box (from the image itself) instead
of the detector's quad. Same shipping code otherwise.

| path | detection | mean correct | frames >=60/64 | illegal FEN |
|---|---|---|---|---|
| full detector | 80.0% | 34.0 of 64 (30.0 wrong) | 10/60 | 38/48 |
| **oracle grid** | 100% | **57.4 of 64 (6.6 wrong)** | **40/60** | 10/60 |

So the classifier plus the synthetic template bank already read **57.4 of 64** when the grid is
right. **Every remaining error is grid geometry**: detection rate, cell size, and sub-cell edge
placement. Three geometry attempts were measured and reverted this round (all worse than the
baseline above):
1. coordinate search on grid-line energy at 0.1-cell steps (5 px): detection 93.3%, but 0/60 frames
   at >=60 because 5 px on a 50 px cell already straddles square boundaries;
2. same at 0.02-cell steps: detection 96.7%, mean 36.7, still 0/60 at >=60;
3. sub-pixel peak snap per edge: detection fell to 71.7%, 10/60.
Next: fit the nine line positions as a whole (peak positions with parabolic interpolation, then a
least-squares fit of offset+spacing with outlier rejection), and keep the border/colour sanity check
that is currently rejecting frames when the edges move.

## 19 Dec 21:32 — fitGrid: nine-line least-squares fit. Measured gain.
`fitGrid` locates each of the nine lines per axis (parabolic peak within +/-0.45 cell of the
expected position), then fits `offset + k*spacing` by least squares with one outlier dropped, and
rebuilds the quad from the fit. Measured on the same 60-image slice:

| metric | before | after |
|---|---|---|
| detection | 80.0% | **91.7%** |
| mean correct | 34.0 of 64 | **41.5 of 64** (22.5 wrong) |
| phase correct | 62.5% | 73.2% |
| frames >=60/64 | 10/60 | 10/60 |

Still short of shippable. Size is right on 74.5% of detected frames; the next lever is the spacing
fit (pieces on the outer lines still drag it) and then the classification gap that the oracle run
showed (57.4 of 64 with a perfect grid).

## 19 Dec 23:28 — phase tie-break on outer-border contrast: +4 points of detection
Added `borderContrast` to the phase score (`(inside - outside) + 0.6 * border`), measured on 150:

| metric | before | after |
|---|---|---|
| detection | 85.3% | **89.3%** |
| mean correct | 38.1 of 64 | **39.1 of 64** |
| phase correct | 71.4% | 71.9% |
| frames >=60/64 | 25/150 | 25/150 |

Two frames out of four are now pixel-exact (quad 403.5/1064.6 vs true 404/1067; 235.5/1499.5 vs
236/1500). The remaining failures are one-cell phase slips (dy=+38 on a 44 px cell) and one
half-size hit (231 px vs a 463 px board).

**Next (not tried yet):** let the reader choose between the top phase candidates by the chess
legality score it already computes for rotation. Geometry that produces an illegal position loses,
which is a much stronger signal than any luma statistic. Cost: ~4x per frame (~400 ms at 1 fps).

### Phase-by-legality: tried, measured, reverted
Letting the reader pick the grid's phase by the chess legality score it already uses for rotation
raised detection to 95.0% but dropped frames at >=60/64 to 0/60: shifting a board by one whole
square produces another *legal-looking* position (pawns stay off the back rank), so legality cannot
tell a one-cell shift from the truth. Reverted; tree back at 89.3% / 39.1 / 25-of-150.

### Widening the outside window to 1.2 cells: measured worse, reverted
The idea was that a one-cell-shifted candidate still has board squares just outside it. Measured:
detection 89.3% -> 78.0%, mean 39.1 -> 35.4. Reverted. Best measured state stays:
**89.3% detection · 39.1 of 64 correct (24.9 wrong) · 25 of 150 frames at >=60/64**, commit 679e30e.

Geometry attempts so far, all measured, only two kept (ramp start + relaxed grid fallback; nine-line
least-squares fit; inside/outside phase score; border-contrast tie-break). The phase still slips a
whole cell on ~28% of frames. What has NOT been tried: locating the board's outer boundary as a
rectangle first (strong straight edges) and deriving the grid from it, instead of scoring candidate
squares by their interior pattern at all.

### Profile-based grid fit: measured worse, reverted
Fitting nine evenly spaced profile peaks with a penalty for peaks just outside the board gave
detection 74.7% (vs 89.3%) and 35.5 of 64 (vs 39.1) on the 150-image slice. Reverted.

### What the emulator proved (run 50547739190)
The whole chain works on a real Android 14 emulator: MediaProjection consent -> CaptureService ->
`visionState.capture.active` -> a FEN was produced (`8/8/8/1pppppp1/8/8/8/8`, 26 of 64 correct).
So capture is not the problem; grid geometry is. The test now also sets the app's manual corners to
BoardLab's exact board rectangle, which isolates the reader from auto-detection.

## 2026-12-20 06:25 - the emulator read is a one-cell shift, and the numbers say so

Runs 50574692564 (2f49a5c) and 50577714772 (67a5525) both read the start position as
`1rnbqkbn` (56/64) against `rnbqkbnr`, and the mid position as 46/64. `analysis image` is
1080x2400 and BoardLab is on screen, so neither the display-metrics fix nor the helper app is in
question any more.

Run 50579169060 (efb15a2) logged the per-cell evidence. Quad 21,264,1059,1302, light=219,
dark=145, rotation=0, gridOk=true. Cell means for the start position:

    cells  0-7   145,0,26,23,6,107,23,26     read: . BR BK BB BQ BK BB BK
    cells  8-15  0 x8                        read: BP x8
    cells 16-47 145,219 alternating          read: . (empty)
    cells 48-55  255 x8                      read: WP x8
    cells 56-63  255,137,228,130,139,228,137,255  read: WR WK WB WQ WK WB WK WR

Three separate facts fall out of that table:

1. The top rank holds seven black pieces with an empty dark square at cell 0, while the bottom rank
   holds eight white pieces. The two back ranks cannot both be the board's back ranks at this grid.
2. The middle ranks alternate cleanly between exactly 145 and 219, so the cell size and the square
   boundaries are right; the parity is what is off. a6 is a light square, but cell 16 (rank 6, file a)
   reads 145, the dark colour.
3. Knights are read as kings on both back ranks (b1, g1, b8, g8), which is a classifier confusion
   and is independent of the geometry.

So the grid is aligned in scale and off in phase, and the classifier has a knight/king confusion on
top of it. The next run carries a downscaled copy of the analysis image out through logcat
(`FRAME <tag> part=N b64=...`), because the geometry cannot be settled from cell means alone.

## 2026-12-20 06:52 - the test was reading stale and half-drawn frames

Run 50580688440 (8874e10) carried a downscaled copy of the analysis frame out through logcat. The
picture (`/tmp/frame-mid.png` at the time) is labelled `mid` but shows the START position: the back
rank reads empty, rook, knight, bishop, queen, king, bishop, knight with the white rank intact below.
Measured on the pixels: the first dark pixel of the top rank sits at x~180 in a 1080 px frame (cell 1,
board left edge 21, cell 129.75) while the pawn rank below starts at x~70 (cell 0). The top rank is
one cell to the right of the rank under it.

Two harness faults, both proven by that frame:

1. `visionState.recognition` is the service's last result, not a result for the position BoardLab is
   showing now. Both scenarios in run 50579169060 logged byte-identical CELLGRID lines, which is only
   possible if the second scenario was scored against the first scenario's frame. The 46/64 for the
   mid position is therefore not a measurement of the mid position at all.
2. A frame can be captured while the screen is still being drawn, so one read can contain rows from
   two different renders. That is the one-cell offset in the top rank.

The test now waits for two new frames after BoardLab is shown, and accepts a read only when two
consecutive frames agree, logging `frames N -> M` and `settled stable=K got=...`. No vision code was
changed for this: the classifier numbers stand, the geometry claims do not until they are re-measured
on settled frames.

## 2026-12-20 07:29 - the shift survives a settled frame, so it is the drawn board

Run 50583056813 (d01aa6d) is the first with the settled-frame gate. The start scenario logged
`frames 0 -> 2`, `settled stable=2 got=1rnbqkbn/...` and 56/64: two fresh frames, two agreeing reads,
same one-cell shift. So the shift is not a stale read.

The mid scenario logged `frames 3 -> 3`, the frame counter never advanced, and it read the start FEN
again (46/64). The capture service stops producing frames between scenarios, so every mid-position
number reported so far is the start position scored against a mid FEN and means nothing.

The frame carried out of run 50580688440 shows why a settled frame can still be shifted: the top rank
sits one cell right of the rank under it (first dark pixel x~180 in the 1080 px frame for the back
rank, x~70 for the pawn rank). Both ranks come from one drawing loop, so that can only be a view
that was only partly repainted - the rows drawn before the layout settled kept the old position.

Two harness fixes, no vision change:

1. BoardLab repaints the whole board eight times over the first 1.2 s after launch, so a grab cannot
   catch a half-redrawn board.
2. The test detects a stalled capture between scenarios (counter not advancing) and restarts the
   capture session through the app's own UI before reading, instead of scoring the old frame.

If the next run reads the start position correctly, the one-cell shift was the helper app all along
and the classifier numbers from the corpus are the only real reader measurement we have.

## 2026-12-20 07:56 - the drawn screen itself has squares and pieces in different places

Run 50586200963 (6b199f7) gave both scenarios fresh frames (`frames 1 -> 3`, `3 -> 5`, both
`settled stable=2`) and both still read the start FEN, so the mid scenario is showing the start
position: BoardLabActivity has no onNewIntent, so the second `am start` with a different FEN lands on
the running instance and the first FEN stays. The mid-position read is still not a measurement.

The start frame, with the full-repaint fix in place, still reads 56/64, and its pixels say why:

    y=300  (top rank)     x 24..144 dark, then white all the way across except the pieces
    y=456  (pawn rank)    white background, only the pieces
    y=600  (rank 6)       145/219 alternating, board edge at x=24, cell 129.75
    y=660  (rank 5)       219/145 alternating

So the squares are drawn from about y=524 down, while the pieces of the back ranks sit at y~276 and
y~400 and are shifted one cell right. Squares and pieces are in different places in the same frame:
the mirror buffer holds a screen that was never actually painted that way.

Next step is a screenshot taken through UiAutomator (`SCREEN <tag> part=N b64=...`), so the app's
capture path and the real screen can be compared. If the screen is correct and the app's frame is
not, the capture path is the bug. If both are broken, BoardLab is.

## 2026-12-20 08:39 - the helper app, not the reader: white boxes and a stale FEN

Run 50588470778 (90c8255) logged a UiAutomator screenshot beside the app's own frame. Both show the
same thing, so the capture path is faithful and the reader was reading what was really on screen:

    rank 8   [brown square][rook][knight][bishop][queen][king][bishop][knight]   <- white background
    rank 7   eight pawns on white background
    ranks 3-6  a clean 145/219 checkerboard, board edge x=24, cell 129.75

Two faults in BoardLab, both proven by that picture:

1. Its piece assets (`boardlab/src/main/res/drawable-nodpi/*.png`) are 256x256 RGBA with an OPAQUE
   WHITE background - corner pixel (255,255,255,255). Every piece cell is a white box painted over
   the square, so the square colours a reader needs are gone wherever a piece stands. They came from
   the same `magick <svg> -background none` mistake that was fixed in the corpus generators.
2. `BoardLabActivity` had no `onNewIntent`, so the mid-game `am start` landed on the running instance
   and the start position stayed on screen. Every mid-position number reported so far (46/64) was the
   start position scored against a mid FEN.

Both are fixed here: the 108 assets are regenerated from the alpha-correct artwork (lowercase names,
which is what `bitmapFor` asks for) and the activity recreates itself on a new intent.

What this means for the reader: the app read `1rnbqkbn` off a screen that really showed the back rank
shifted one cell, so that read was correct. The only reader errors visible in the cell grid are the
four knights read as kings (b1, g1, b8, g8), which is a classifier confusion, not geometry. The
one-cell-shift hunt was chasing a helper-app rendering fault.

## 2026-12-20 09:24 - the back rank really is drawn with seven pieces

Run 50592307324 (63e792c) is the first with alpha-correct piece assets. The squares are visible behind
the pieces now, and the pixels of the UiAutomator screenshot are unambiguous (180 px wide grab, cell
21.6 px, board x 4..177):

    rank 8   piece ink at x 31-39, 51-61, 75-83, 93-108, 120-124, 139-148, 159-169  -> cells 1..7
    rank 7   piece ink at x 12-15, 34-37, 55-59, 77-80, 99-102, 120-124, 142-145, 163-167 -> cells 0..7

So rank 8 holds seven pieces starting one cell in, exactly what a FEN row of `1rnbqkbn` renders. The
app's read of `1rnbqkbn` is therefore a correct read of that screen, and 56/64 is the score the helper
app's board deserves. Squares themselves are a correct checkerboard on every rank.

The mid scenario still shows the start position even after onNewIntent, so the helper app is not
reliably switching positions. The test now force-stops BoardLab before every scenario and logs its
status line (`boardlab status: FEN=... SET=... TAPS=... RECT=...`), which says exactly which FEN the
helper app believes it is showing. That is the next thing to read before touching the reader again.

## 2026-12-20 09:50 - found it: a stray quote in the FEN the helper app was given

Run 50596246881 (d3f54b8) logged BoardLab's own status line, and it settles the whole one-cell-shift
hunt:

    boardlab status: FEN='rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR SET=cb TAPS=0 RECT=21,264,1059,1302
    boardlab status: FEN='r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R SET=cb ...

The FEN starts with a single quote. `UiAutomation.executeShellCommand` does not run the command through
a shell, so the `'$fen'` quoting in the launch command reached BoardLab with the quote attached. Its
first rank is therefore `'rnbqkbn`: seven pieces, the first one at file 1 - exactly the board every
screenshot showed, and exactly what the app then read back as `1rnbqkbn`.

So the reader was right every single time. Every "one-cell shift" measured since run 50574692564 was a
quote in the helper app's launch command. With the quote removed the start position should read
`rnbqkbnr` and the mid position should finally be the mid position (`r1bqkb1r`), which the app read as
`1r1bqkb1` under the quote - the same one-cell shift, on a position that really was mid-game.

Fixed by passing the placement alone, with no spaces and no quotes.

## 2026-12-20 10:34 - 64/64 on both positions, and the engine proof added

Run 50598575650 (f06f0df) finished **success**. BoardLab's status line confirmed the fix
(`FEN=rnbqkbnr/...`, no stray quote) and both scenarios read the board exactly:

    boardlab status: FEN=rnbqkbnr/...   got=rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR   correct=64/64
    boardlab status: FEN=r1bqkb1r/...   got=r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R   correct=64/64

Both scenarios ran twice in that run and all four reads were 64/64, through the real
MediaProjection path, on the shipped reader, with the real cburnett artwork. The knights that had
been reading as kings were an artefact of the same one-cell shift, not a classifier fault.

`EngineRunTest` is added for the remaining required proof: it puts a real board on screen, reads it
through the capture path, then runs the bundled Stockfish binary on the FEN the reader produced and
checks that the returned move is legal in that position, with a real depth and score. It also asserts
the guard suspends suggestions at live-game pace and stays quiet when stepping through a review.

## 2026-12-20 11:02 - both proofs are in on the emulator

Run 50602597006 (91bd82e) finished **success** with three instrumented tests:

    CaptureReadTest  start rnbqkbnr/...  64/64
    CaptureReadTest  mid   r1bqkb1r/...  64/64
    EngineRunTest    screen read = r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R
                     binary = <apk>/lib/x86_64/libstockfish.so executable=true size=41630104
                     bestmove=f3g5  depth=16  score=+0.08  (Ng5, legal in that position)
    EngineRunTest    guard: suspended=true at live pace, suspended=false at review pace

So the reader and the engine are both exercised for real: a real board drawn by another app, captured
through MediaProjection, read by the shipping reader, and analysed by the bundled Stockfish binary on
the position the reader produced. The move Stockfish returned was checked against the legal moves of
that position.

What this does NOT prove: a physical phone, a real chess app's board, or a live-game session. Those
still need the user's device.

## 2026-12-20 11:25 - reading a real app's board: learn the pieces from the initial position

The user ran the APK on the device against a real chess app. Live showed an empty FEN and "analysis off
during capture"; review showed `r4p2/1rp5/7N/NR6/...` with zero kings.

Reproduced without the phone by cropping the board out of his screenshot, scaling it to a 1080-wide
screen and feeding it to the shipping reader: same garbage. Measured causes:

1. Best template score per cell on that screen was 0.56-0.80 against a 0.72 accept, so most cells fell
   through to the silhouette fallback. On BoardLab the scores are 0.9+ because BoardLab draws the very
   artwork the bank was built from - the emulator proof never tested unknown artwork.
2. The app draws its coordinates (a-h, 1-8) inside the edge squares. Those cells read as white rooks
   on empty squares: half of the garbage.
3. `training` started false, so live capture never analysed at all.

Fixes, in this commit:

- `TrainingController` starts on and resets on: live capture analyses from the first frame, and the
  guard - not a hidden switch - is what suspends suggestions at a competitive pace.
- `PieceClassifier.learnFromInitialPosition`: when the screen shows the initial position (eight pieces
  on the first and last ranks, eight pawns on the second and seventh, at most two stray cells per
  middle rank for coordinates), each occupied cell's own patch becomes a template for that piece. The
  first frame teaches the app whatever artwork the other app draws, and the read of that frame is the
  initial position by construction.
- Once a board's pieces are learned, a cell that matches none of them is empty. The ink fallback is
  gone for learned boards, which is what turned coordinate glyphs into pieces.

Measured on the user's own screenshot, one classifier, two frames:

    frame 1  rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR  legal  learned 32 templates
    frame 2  rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR  legal   (e2-e4 played on that screen)

Both exact. Frame 2 is the same screenshot with a pawn moved by hand, which is the closest thing to a
mid-game frame available without the phone.

## 2026-12-20 12:12 - a real app's screenshot is now an instrumented test

`RealAppReadTest` runs the shipping detector and reader on a screenshot of a real chess app on a
phone (bundled in `app/src/androidTest/assets`, 576x1280, its own artwork, its own colours, its own
coordinates drawn inside the edge squares). Nothing in that image was drawn by this project.

    detector:  quad 92.7,97.3 side 391.8 score 0.72   (found by the shipping detector)
    frame 1:   rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR   legal   learned 32 templates
    frame 2:   rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR  legal   (e2-e4 played on that screen)

The initial-position rule is exact on the back ranks (all eight, not seven) and only tolerates
occupied cells in the edge columns of the middle ranks, where apps draw coordinates. A looser rule
read a position with one pawn moved as the initial position, which the second frame caught.

## 2026-12-20 12:50 - the 32/64 was a black frame, not a bad read

Run 50612018169 (55a3217) failed: start 64/64, mid 32/64. The mid scenario's CELLGRID shows every
cell at luma 22 - a black frame. The emulator had dimmed its screen between scenarios, so the reader
correctly reported an empty board against a mid-game FEN.

The test now keeps the screen awake (`svc power stayon true` plus a wake keyevent) and refuses to
score a frame whose mean brightness is below 40, waiting for a real frame instead.

## 2026-12-20 13:41 - three scenarios at 64/64; the real-app test looked in the wrong assets

Run 50616189462 (ad5a56b): the capture test read all three positions exactly - initial, mid-game and
1.e4 e5 2.Nf3 Nc6, 64/64 each - and the engine returned Ng5 at depth 16. The run still failed, on
`RealAppReadTest`: `FileNotFoundException: app_start_01.png`. Assets bundled with the androidTest APK
belong to the instrumentation's context, not the app under test's, so the test now reads them from
`InstrumentationRegistry.getInstrumentation().context`.

## 2026-12-20 14:27 - green: 5 tests, 0 failures

Run 50622190372 (5be51bb) finished **success**:

    CaptureReadTest    initial position   64/64
    CaptureReadTest    mid-game           64/64
    CaptureReadTest    1.e4 e5 2.Nf3 Nc6  64/64
    RealAppReadTest    detected quad 92.7,97.3 side 391.8 score 0.72
                       first read rnbqkbnr/... legal, learned 32 templates
                       e2-e4 frame read with the learned bank
    EngineRunTest      Ng5 depth 16 (+0.08), move legal in the position the reader produced
    EngineRunTest      guard suspended at live pace, not at review pace
    SmokeTest          home screen

APK built from 5be51bb: /downloads/ChessVisionAI-1.3.4-arm64-debug.apk, 45,659,424 bytes,
sha256 046aa8019b0cc1de3135790d3328454ca9b09ee2d69718afaf7f1c4089843382 (arm64, contains
lib/arm64-v8a/libstockfish.so and assets/synthetic_templates.bin).

## 2026-12-20 14:43 - fail closed on suggestions

The user's spec keeps engine output inside training and review, never as move assistance in a game
being played. The previous default (analysis on, guard infers live play from pace) was an inference,
not a guarantee.

- `TrainingController` starts off and resets off: no suggestions until the user asks for review.
- `TrainingController.suggestionsAllowed(isLiveCapture, guard, captureActive)` is now the single
  predicate for showing engine output, used by the overlay and asserted by the tests.
- The overlay no longer dead-ends: with review off the button reads "review" and turns review on; with
  review on it reads "analyze" and asks for analysis. The status line says "tap analyze to review this
  board" instead of "analysis off during capture".
- `EngineRunTest.suggestionsAreOffUntilTheUserAsksForReview` proves all four cases: fresh session =>
  no suggestions; explicit review at a review pace => suggestions; explicit review at live pace =>
  still none; no capture => none.

Known limit, to be stated in any report: a board image shows where the pieces are, not castling
rights, the move counters, or whether a game is in progress. The FEN the app produces carries the
placement; castling and counters are inferred, not read.

## 2026-12-20 14:45 - what the user has, and what the next version is based on

- **Delivered to the user (via the parent): v1.3.4, built from `5be51bb`.** Reader 64/64 on three
  positions, a real app's screenshot read without teaching, Stockfish Ng5 at depth 16.
- **Next version base: `0dc2a6f`** (the fail-closed change). Difference from what he has: analysis
  starts off, the overlay's button reads "review" and turns review on, then "analyze". No other
  behaviour changes.
- No further builds or runs until the user says what is still wrong. `0dc2a6f` stays ready.

## 2026-12-20 14:51 - the user's mid-game frames: what actually goes wrong

His frames from a real chess app, cropped to the board's real rectangle and read with the shipping
reader. `bank=0` on every frame: the initial-position learning never fired (the boards are mid-game),
so wrong learned templates are NOT the cause.

Best template score per piece on his screen: 0.86-0.99 (rook 0.987, queen 0.967, king 0.965). The
piece set is in the bank. The failures were:

1. Colour, not shape. The pieces are grey/stone: a white piece on a light square is darker than the
   square, so "brighter than its square" called it black. `RnBkKpN1` - white knight read black, white
   queen read as a black king.
2. The 0.72 accept rejected correct matches: knight at 0.567, queen at 0.720, both with the right type.
3. `f1_8` is the app's own screen. The detector says `no board` there, but the app forced the saved
   corners and produced `8/6p1/R7/8/8/8/8/8` - a FEN for a rectangle that is not a board.

Fixes in this commit:

- `assignPieceColours`: the two piece colours are settled by clustering the occupied cells' own ink and
  calling the lighter cluster white, instead of comparing each piece to its square.
- Synthetic accept 0.72 -> 0.55: the type is usually right well below 0.72; confidence is reported
  through needsReview instead of throwing the match away.
- Any illegal position is refused outright (`not a readable position: ...`). A wrong FEN is worse than
  no FEN. `FrameProcessor` keeps the reason so the UI can say what to do.

Measured after: `v2_40` -> `rnbqkbnr/pppp1ppp/4P3/8/8/3P4/PPP1PPPP/RNBQKBNR` (back ranks now perfect,
one pawn colour still wrong) and then refused as 9 white pawns; `f1_8` with stale corners -> no read;
the real-app fixtures still read exactly. Accuracy on his piece set is close but not exact yet: `v2_100`
comes back legal with a few wrong cells (h4 rook read as a queen, c1/d1 shifted).

## 20 December - P0-1: matching tolerant of a few pixels of grid error

The user's report measures raw-patch NCC collapsing to 0/32 pieces at a 4 px grid error on a 73 px
cell. Re-measured here on the code, not by simulation, with the learned-bank path (learn 32 templates
from the clean start frame, then read a perturbed copy of it). Held-out perturbation, separate from the
frames used to pick the search window:

| condition            | before            | after             |
|----------------------|-------------------|-------------------|
| clean                | exact 64/64       | exact 64/64       |
| shift 2 px           | no board found    | no board found (detector, not the matcher) |
| shift 4 px           | exact 64/64       | exact 64/64       |
| shift 6 px           | 0 kings, refused  | **exact 64/64**   |
| scale +2 %           | exact 64/64       | exact 64/64       |
| scale +4 %           | 0 kings, refused  | 0 kings, refused  |

What changed: `PieceClassifier.patchVectorAt` re-samples a patch at a fractional offset and scale, and
`bestOverPerturbations` searches offsets of -2/0/+2 patch pixels (about +/-5 px on a 73 px cell) and
scales of 0.96/1.0/1.04, keeping the best score. It runs only when the unshifted match is below the
accept, so an aligned frame costs nothing. Toggle: `cv.shiftSearch=0`.

Still open in this item: shift 2 px is rejected by the *detector* before the matcher runs (P0-2), and a
+4 % scale error still loses the pieces. Both are P0-2/P0-1 follow-ups, not regressions: the same
conditions failed before the change too.

Also in the working tree, not yet used for any decision: `TemplateBank.correlation` weights the top 45 %
of the patch 2x. Measured on the user's `v2_100` frame it did not fix the rook/queen confusion, and a
top-band silhouette ratio was measured at 0.40-0.80 for two identical white rooks, so no shape rule is
applied from it. Rook/queen on this artwork stays an open, measured defect.

## 20 December - fail-closed run verified (run 50626780984, commit 0dc2a6f)

GitHub Actions run 50626780984 on `0dc2a6f67df87abfa3d30d74902f64ee3794aae6`: **success**.
Instrumented test result file: `tests="6" failures="0" errors="0" skipped="0"` (emulator-5554).
Tests: readsTheBoardItIsPointedAt, stockfishAnalysesThePositionTheReaderRead,
guardStopsSuggestionsWhenMovesArriveFast, suggestionsAreOffUntilTheUserAsksForReview,
readsARealChessAppsBoardWithoutTeaching, homeScreenShowsItsControls.

Fail-closed behaviour, from the test's own log lines:
- `CVENGINE: default training=false suggestions=false`
- `CVENGINE: after review request suggestions=true`
- `CVENGINE: review mode under live pace suggestions=false suspended=true`

So the base for the next version is sound on this evidence: suggestions start off, open only on an
explicit review request, and are suspended again when moves arrive at live pace. Emulator evidence, not
a physical device. No new build and no new run were started for this.

## 20 December - P0-2 (part): a saved quad is verified before it is read

`BoardDetector.checkBoard` samples each cell near its four corners (median of four 3x3 patches, so a
piece over one corner does not move it), fits the two square colours by cell parity, and requires both
a real contrast between them and cells that agree with their own parity more than with the other. It
runs on the forced-quad path in `BoardReader.readInternal`, which previously passed
`detectionScore = 1f` and `gridOk = true` for any rectangle at all.

Measured, JVM harness (`ReadOne`, forced quad, same code path the app uses for saved corners):

| frame | region | before | after |
|---|---|---|---|
| `f1_8` | the app's own screen, stale quad | `8/6p1/R7/8/8/8/8/8` (a FEN for a non-board) | `board not visible: not a board: square contrast 0.1, alternating cells 50%` |
| `v1_30` | the app's own screen, stale quad | `8/8/8/8/8/8/8/8` then refused | `board not visible: not a board: square contrast 1.5, alternating cells 52%` |
| `v2_40` | real board | read, then refused (9 white pawns) | unchanged: still read, still refused by the legality gate |
| `v2_100` | real board | legal FEN, 3 wrong cells | unchanged: `rnb1k1nr/pppp1ppp/4p3/8/1b2P2q/3P2P1/PPP2P1P/RNB1KBNQ` |
| `v2_130` | real board | refused (5 black kings) | unchanged: still refused |

So the check rejects the two non-board regions and does not disturb the three real ones. Still open in
P0-2: snapping hand-placed corners to the real grid, and storing the quad relative to the frame size.

## 20 December - P0-2 corner snapping: the existing aligner does nothing (measured)

Wired `GridAligner.alignDetailed` into the hand-placed-corner path (strict, then relaxed, falling back
to the user's quad), behind `cv.snapCorners`. A/B on `v2_100` with the exact quad and with quads offset
by 6 and 12 px:

| quad | snapping off | snapping on |
|---|---|---|
| 1,382,574 (exact) | legal FEN, 3 wrong cells | identical |
| 7,388,574 (+6 px) | refused, White has 0 kings | identical (no snap) |
| 13,394,574 (+12 px) | refused, not a board | identical (no snap) |
| 51,426,472 (wrong board's quad) | refused, not a board | identical (no snap) |

So `alignDetailed` does not move a hand-placed quad onto the grid: the same conclusion the detector
path already reached (phase correct 0/214). Corner snapping needs a different mechanism - a search over
the quad's position and scale that scores the *whole grid's* checkerboard contrast and line energy, not
a per-edge fit. Not implemented.

Ordering bug found while measuring: `checkBoard` runs before any snapping, so an offset quad is rejected
before a snap could rescue it. When snapping is implemented it must run first and be re-verified after.

## 20 December - piece accuracy on the user's own set: what was tried and what the numbers say

Target (parent's gate): `v2_40`, `v2_100`, `v2_130` all 64/64 on his grey stone pieces. Current state:
`v2_100` legal with 3 wrong cells, `v2_40` and `v2_130` refused.

Three per-cell features were measured in Python on the known cells of `v2_100` (a1 R, h1 R, h4 r, a8 r,
h8 r, d1 Q, e1 K, c1 B, b1 N, g1 N), each trying to separate rook from queen:

1. **Raw patch NCC** (what ships): the black rook at h4 scores 0.861 against the *queen* template.
2. **Binary ink mask** against the cell's square colour, then top-band width ratio: two white rooks on
   dark squares measured 0.78 and 0.46. No threshold separates them from the queen at 0.36.
3. **Edge (gradient) row profile**: rooks gave top profiles 0.00/0.38/0.07, 0.31/0.26/0.02,
   0.19/0.17/0.26, 0.56/0.40/0.09, 0.14/0.23/0.51; the queen gave 0.08/0.11/0.24. Overlapping.

Conclusion, with evidence: on this artwork none of these three per-cell features separates rook from
queen, so a threshold or a weighting tweak on the same features is not the fix. The next step is a
different classifier - segment the piece by its outline (the pieces are grey stone with a dark outline,
so a single-colour mask is unstable), normalise to the silhouette's bounding box, and match a shape
descriptor; learn the descriptors from the verified start position the same way the patch bank is
learned today. That is a build-and-measure cycle of its own and is not started.

## 20 December - P0-2 corner snapping, second attempt: whole-grid scoring

New `QuadSnapper` searches position (±3 % of the board's width, coarse 7x7 then fine) and scale
(0.94-1.06) and scores each candidate on the grid as a whole, not edge-to-edge: cell corner patches give
the two square colours and how well cells alternate, and a brightness step measured across every internal
grid line gives the phase. Measured, JVM harness, `ReadOne` on `v2_100`, `cv.snapCorners=0` vs `1`:

| quad | snapping off | snapping on |
|---|---|---|
| 1,382,574 (exact) | legal FEN, 3 wrong cells | identical (snap keeps it) |
| 7,388,574 (+6 px) | refused, White has 0 kings | refused, White has 0 kings (no rescue) |
| 13,394,574 (+12 px) | refused, not a board | snaps (-11.5,-11.5) and reads a legal FEN, but 4 wrong cells on rank 1 |
| 51,426,472 (wrong board) | refused, not a board | refused, not a board (contrast 6.7, alternating 61 %) |

So: the wrong quad stays refused (required), the exact quad is untouched (no regression), and a 12 px
error is now recoverable at the board check - but the recovered read is not correct yet, and a 6 px error
is not recovered at all.

Three scoring variants were tried and measured; the two rejected ones are recorded here so they are not
retried:
1. Corner-sample contrast x consistency only: saturated at 0.984 for a quad 6 px out (16 % inset keeps
   the sample inside its own square), so it could not see the error at all.
2. Unclamped line-energy ratio: maximised by drifting onto a flat region where the divisor was tiny
   (scores 16-22 with square contrast 0.1-0.7).
3. Bounded contrast x bounded ratio x consistency: the exact quad was snapped off its own grid
   (dy -11.5) and stopped reading. Reverted.

The shipping default is `cv.snapCorners=0`: the snapper is in the tree, measured, and off, because it is
not yet better than using the saved quad as it is. Next step for this item is a scoring term that pins
the phase (for example scoring all 8 candidate phases and requiring a single clear maximum), not another
threshold change.

## 20 December - baseline against hand-labelled ground truth

`testdata/user_frames.md` holds the FEN for each of the user's three frames, labelled square by square
from the images before any classifier work. `tools/compare_fen.py` diffs a read FEN against it.

Baseline, JVM harness (`ReadOne`, quad as recorded in the ground-truth file), default settings:

| frame | result | squares correct | wrong squares |
|---|---|---|---|
| `v2_40` | refused: WHITE has 9 pawns | not scored (no FEN published) | e6 pawn read as white |
| `v2_100` | legal FEN published | **61/64** | h4 rook read as queen, d1 queen read as empty, h1 rook read as queen |
| `v2_130` | refused: Black has 5 kings | not scored (no FEN published) | several black pieces read as kings |

Legal-FEN rate on the three frames: 1 of 3. This is the number every later change is measured against.

## 20 December - P0-2 corner snapping, third attempt: phase-only snap (measured gain, now default)

`QuadSnapper.snapPhase`: eight phase candidates per axis over half a cell, then a 1 px refinement around
the winner. Position only - the scale is left exactly as the user placed it, because a variant that also
moved the scale slid a correctly placed quad off its own grid. The winner is chosen by z-score over the
eight candidates, and among near-equal maxima the smallest move wins.

Two bugs were found by measuring, not by reading the code:
1. The search spanned a whole cell, so the periodic checkerboard gave a maximum one cell away: it
   reported a 63 px move on a quad that was 6 px out.
2. The chosen translation was applied negated, which pushed a quad 6 px out further out by 9 px.

Measured, JVM harness, `ReadOne` on `v2_100` (`cv.snapCorners=2`):

| quad | before (no snap) | after (phase snap) |
|---|---|---|
| 1,382,574 (exact) | 61/64 | **62/64** (d1 queen now read) |
| 7,388,574 (+6 px) | refused, White has 0 kings | **62/64**, same read as the exact quad |
| 13,394,574 (+12 px) | refused, not a board | **62/64**, same read as the exact quad |
| 51,426,472 (wrong board's quad) | refused, not a board | refused, not a board |

No regression on the other material: `app_start_01` and `app_e4_01` read exactly as before, `v2_40`
still refused (e6 pawn colour), `v2_130` refused but closer (Black has 2 kings, was 5). The held-out
P0-1 perturbations are unchanged, and scale +4 % is now refused by the board check instead of producing
0 kings.

Default is now `cv.snapCorners=2`. A 6 px and a 12 px corner error now read exactly as well as a
correctly placed quad, which is the tolerance the report asked for (±8 % of a cell in position).
Remaining: `v2_100` is 62/64 (rook/queen on h4 and h1), and the two refused frames are the classifier
item, not the corners.

## 20 December - classifier: move-indicator dots are not pieces (measured gain)

Found by printing the refused board instead of only its reason (`-Dcv.debugBoard=1`, now in the tree).
`v2_130`'s refusal was not a shape problem: six **empty** squares - h6, g5, f4, a3, e3, d2 - were read as
five queens and a king. The wooden board draws a move-indicator dot on those squares.

What the measurements said: the dots' patches have a standard deviation of **6.6**, while real pieces on
the same board measure **27 to 58**. Normalised correlation throws amplitude away, so a dot matched a
queen template at 0.76-0.78 and passed the accept. A blob-size test was tried first and changed nothing -
the dots are not small enough to separate by geometry. The fix is an amplitude gate before matching:
a cell whose patch std is below 18 % of the board's square-to-square contrast is empty.

| frame | before | after |
|---|---|---|
| `v2_130` | 57/64, refused (Black has 2 kings) | **63/64**, legal FEN published |
| `v2_100` | 62/64, legal | 62/64, legal (unchanged) |
| `v2_40` | 63/64 pre-gate, refused (9 white pawns) | 63/64 pre-gate, refused (unchanged) |
| `app_start_01` / `app_e4_01` | exact | exact (unchanged) |

Legal-FEN rate on the user's three frames: **1 of 3 -> 2 of 3**. Squares correct across the three:
188 of 192.

What is left, and it is now only two error classes:
- **rook read as queen**: h4 and h1 on `v2_100`, h1 on `v2_130`. This is the one that needs a different
  classifier, not a threshold.
- **pawn colour**: e6 on `v2_40`, a black pawn read as white. That single square is what keeps `v2_40`
  refused.

## 20 December - pawn colour on v2_40: median tried, rejected (negative result)

`v2_40` is refused because of one square: the black pawn on e6 reads white. Instrumented
(`DBG ink`), the piece-colour signature for that cell is **155.9** against a white/black split at
**140.9**, while every other black piece on the frame measures 86-107 and every white one 182-192. The
anti-aliased rim of a black piece on a light square counts as ink and drags the mean up.

Switching the signature from the mean of the ink pixels to their median was measured on all three
frames and **rejected**: `v2_100` 62 -> 61 (white king on e1 read as black), `v2_130` 63 -> 62 (bishop
colour on c1), and `v2_40` unchanged at 63/64. Reverted; the mean ships. The measurement is kept in the
code comment so it is not retried.

A per-cell colour rule will not settle this by itself: on `v2_40` the darkest pixel of a piece separates
the two sides cleanly (black 41-52, white 72-103) but that is an absolute brightness, and the dark
outline of a white piece makes any bg-relative rule ambiguous. The colour decision belongs to the same
new classifier as the rook/queen problem.

## Next run: the classifier, with its acceptance criteria fixed in advance

Everything left on the user's three frames is two confusions, and neither yields to a threshold on the
current features (measured: patch NCC, binary ink mask, edge-row profile, median colour signature - all
recorded above as tried and rejected).

1. **Rook read as queen**: `v2_100` h4 and h1, `v2_130` h1. The black rook at h4 scores 0.861 against
   the queen template.
2. **Black pawn on a light square read as white**: `v2_40` e6 (ink signature 155.9, split at 140.9).

Planned approach, to be measured against `testdata/user_frames.md`:

- Isolate the piece by its **outline** rather than by one square colour: the pieces are grey stone with a
  dark outline, which is why a single-colour mask was unstable. Fill the outline to get a silhouette.
- Normalise the silhouette to its bounding box and describe it with a shape descriptor (row-width
  profile, run counts in the top band, symmetry, and the ball-on-top that separates a queen from a rook).
- **Learn descriptors from the verified start position**, the same gate the patch bank uses today; never
  from an unknown frame.
- Keep patch NCC as a second opinion and decide by agreement/confidence, not by one matcher.
- Colour is decided on the piece's own body after isolation, not from a mean over all ink pixels.

Acceptance, before anything is reported as improved:
- `v2_40`, `v2_100`, `v2_130` at 64/64 (today 63, 62, 63) and 3 of 3 legal FENs (today 2 of 3).
- No regression on `app_start_01` / `app_e4_01` (exact today) and on the held-out perturbations
  (shift 2/4/6 px, scale +2/+4 %).
- At least two further piece sets/themes read correctly, which do not exist in the tree yet and must be
  produced before the claim is made.

## 20 December - piece colour measured on the eroded core (v2_40 now 64/64, 3 of 3 frames legal)

The piece-colour signature is now the mean of the mask's **eroded core** (one pixel), not of all ink
pixels. That removes the anti-aliased rim, which was counting as ink and pulling a black piece on a light
square over the white threshold.

| frame | before | after |
|---|---|---|
| `v2_40` | 63/64, refused (9 white pawns) | **64/64, legal FEN published** |
| `v2_100` | 62/64, legal | 62/64, legal (unchanged) |
| `v2_130` | 63/64, legal | 62/64, legal (c1 bishop colour flips) |
| `app_start_01` / `app_e4_01` | exact | exact (unchanged) |

**Legal-FEN rate on the user's three frames: 2 of 3 -> 3 of 3.** Squares: 188 of 192 (unchanged total;
the frame that was refused now scores perfectly and one square moved from v2_130 to v2_40).

A proportional fallback (use the full ink mean when the eroded core is under a quarter of the ink) was
also measured: it restored c1 on `v2_130` but put e6 on `v2_40` back to white and cost that frame its
legal read, so it is not in. Recorded in the code comment.

Left: 4 squares across the three frames, all rook-vs-queen (h4 and h1 on `v2_100`, h1 on `v2_130`) plus
the c1 bishop colour on `v2_130`.

## 20 December - two more attempts at rook vs queen, both measured, both negative

**1) Templates on the other square colour (report item P0-3).** Already in place: `make_templates.py`
renders every piece on both square colours and the asset holds **1008 templates** = 6 piece sets x 12
pieces x 2 square colours x 7 scales. What was missing is that the parity byte was dropped when the asset
was decoded, so a cell was matched against templates of both backgrounds. Keeping the parity and matching
the cell's own square colour first was implemented and measured:

| frame | before | after |
|---|---|---|
| `v2_40` | 64/64 | 64/64 |
| `v2_100` | 62/64 | 62/64 |
| `v2_130` | 62/64 | 62/64 |

Not one square changed across 192. The debug line confirmed the parity was applied (1008 entries carry a
parity, same-parity best scores 0.876-0.984). So the wrong-background template was not what confused the
rook and the queen. Reverted.

**2) Deciding rook vs queen on the crown band.** The top-2 candidates are usually the same piece from
different artwork sets, so the comparison was made between the best rook and the best queen of the same
colour, using a correlation over the top 35 % of the piece only, with a 0.02 margin. Measured: identical
results on all three frames and both fixtures. Reverted.

Together with the earlier negatives (binary ink mask, edge-row profile, silhouette top-band ratio, median
colour signature) this is now **two rounds** of feature work on the same patch space, and the parent's
rule applies: if two rounds do not separate the rook from the queen, the decision goes to the owner. The
evidence to put in front of him: the black rook on `v2_100`'s h4 scores 0.861 against the *queen* template
of the synthetic bank, and every feature measured so far ranks the queen higher.

## 20 December - learning from the start-position frame: the theme does not match (measured)

Frame `s_6` (start position, from a captured frame, corners on the board frame as he placed them) was
measured: the white frame runs x 49-53 to 522-526 and y 218-222 to 692-696, so the squares are the
rectangle **x 54, y 223, side 467** - i.e. the frame is 8-9 px outside the grid, which is the corner
error the report describes.

Learning from it works when the theme matches: learn from `s_6` with that quad and read a copy of `s_6`
-> `rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR`, legal, 12 templates (32 cells merged into the 12 piece
types), and `DBG learn ... self=1.000` for every cell.

Reading the three measurement frames with that bank fails completely:

| read | result |
|---|---|
| `v2_40` | refused, White has 0 kings; board reads as knights and bishops |
| `v2_100` | refused, White has 0 kings |
| `v2_130` | refused, White has 0 kings |

The cause is visible when the cells are put side by side (`cmp_s6_vs_v240.png`): `s_6` draws **flat white
silhouettes** with no outline, while `v2_40`, `v2_100` and `v2_130` draw **grey stone pieces with a dark
outline and shading**, a different queen (crown with a ball), a different knight and a different king.
They are not the same piece set, so a template learned from one cannot match the other - and the same
holds for the two wooden frames.

So the parent's premise for this experiment does not hold on the evidence: the start-position frame is a
different theme from the three frames being measured. Learning is the right mechanism (it is exact when
the theme matches), but it needs a start-position frame **in the same app and theme** as the boards that
have to be read.

## 20 December - learning from three start-position screenshots: the 3x3 table

Three start-position screenshots from the user (one per theme), each learned with its own corners, then
each bank read the three measurement frames. JVM harness (`LearnRead`), default accept (0.80).

| bank | learned | v2_40 | v2_100 | v2_130 |
|---|---|---|---|---|
| 1 grey board, flat white silhouettes (`image-279a0b40`, corners 54,223,467) | start FEN exact, 23 templates | refused, 0 kings | refused, 0 kings | refused, 0 kings |
| 2 brown board, stone pieces (`image-15676af0`, detector corners) | start FEN exact, 24 templates | 58/64, legal | 59/64, legal | 60/64, legal |
| 3 wood board, stone pieces (`image-d990b5b6`, detector corners) | start FEN exact, 32 templates | refused, 0 kings | refused, 0 kings | refused, 0 kings |
| **no bank (shipping default)** | - | **64/64** | **62/64** | **62/64** |

At `cv.templateAccept=0.65`: bank 2 gives 62/64, 60/64, refused; banks 1 and 3 unchanged (all refused).

So:
- **Learning works**: every bank reads its own start frame exactly.
- **Learning does not beat the synthetic bank** on these three frames, at either accept. The best learned
  result is 60/64 against 64/62/62 for the built-in templates.
- **Theme 2 (brown board, stone pieces) is the one that matches the measurement frames** - it is the only
  bank that transfers at all, and it is the same piece set drawn on `v2_100`. Themes 1 and 3 transfer
  nothing.

Two attempts to make the learned templates transfer better were measured and reverted:
- subtracting the square colour from the patch (background-free templates): no change in the table;
- cropping the piece to its bounding box before matching (scale-free templates): the match scores for
  white pieces rose from 0.17-0.44 to 0.36-0.84, but the table did not improve and it **broke
  `app_e4_01`**, which had read exactly before. Reverted; the fixtures read exactly again.

The detector finds the board on themes 2 and 3 and reports `no board` on theme 1 (and on the video's own
start frame), which is why theme 1 needs hand-placed corners.

## 20 December - temporal continuity (P0-5 / R-6), measured

`BoardReader.readInternal` now uses the previous position in three steps:
1. a board reachable from the previous position by one legal move is published as it is;
2. otherwise the cells read with less than 0.90 confidence inherit the previous position's pieces, and the
   repaired board is checked again;
3. if that is still not reachable, the previous position stands and the frame is reported as
   `no legal move from the previous position explains this frame` instead of being published.

Measured, JVM harness (`ChainRead`):

| case | result |
|---|---|
| fixtures: `app_start_01` -> `app_e4_01` (a real e2e4) | accepted, both exact |
| `v2_40` with its own true position as previous | **64/64** |
| `v2_130` with its own true position as previous | **64/64** (h1 rook fixed by inheritance) |
| `v2_100` with its own true position as previous | still refused (repair does not reach a legal move) |
| `v2_40` -> `v2_100` as a chain | refused: not one legal move apart |

Two versions were measured before this one: inheriting on every uncertain cell unconditionally broke
`app_e4_01` (a real move has a low-confidence cell), so the repair only runs when the frame is not
already reachable.

**The three measurement frames are not a sequence.** `v2_40` is a grey board, `v2_100` a brown board and
`v2_130` a wood board, and the positions are many moves apart, so a `v2_40 -> v2_100 -> v2_130` chain
cannot be a legal game and the parent's requested chain measurement cannot be run on them. A sequential
capture from one game is needed: several frames a few seconds apart, same theme, same board.

## 20 December - U-1..U-4, P0-4, R-3, R-5 (code changes, checked in the source)

Owner decisions applied: training off by default and per session, live-play guard off by default, one
source of truth for each setting.

| item | change | check |
|---|---|---|
| U-1/U-2 | Home text: training is off by default, on for one session only, and the state line reads the real state ("Training mode is off") instead of "ON for this session" while the switch is disabled | build passes; text no longer contradicts the switch |
| U-3 | `SettingsRepository.load()` read the guard's default as `true` while `AppSettings` declares `false`; both are `false` now | `grep liveGuardEnabled` shows `false` in the declaration and in `load()` |
| U-4 | Settings text no longer says "Analysis is on by default"; it describes the training and guard defaults that are actually shipped | `grep "Analysis is on by default"` -> 0 hits |
| P0-4 | `AppContainer.templateBank` is a single `val`; a stored bank is loaded with the new `TemplateBank.replaceWith()` so the reader, the UI and persistence act on one object. `reloadTemplatesIntoProcessor()` is implemented instead of being an empty stub | one declaration; `frameProcessor`, `MainViewModel` and persistence all reference the same instance |
| R-3 | `toLuma`'s integer `width / maxWidth` became a ceiling: a 1080 px frame with a 640 px target now steps by 2 instead of 1 | code check; the downscale now happens |
| R-5 | A `go` sent while the previous search has not yet produced its `bestmove` is queued and sent afterwards, and the superseded search's `bestmove` is not reported. `stop` is sent once, and only while a search is in flight | code check; the queue is cleared on every `bestmove` |

Reader regression check after all of the above (JVM harness): `app_start_01` and `app_e4_01` exact,
`v2_40` 64/64, `v2_100` 62/64, `v2_130` 62/64 - unchanged.

Not done in this pass: Arabic localisation (U-8) and the RTL/layout fixes (U-5, U-6), the overlay capture
exclusion (P0-6), and the HUD resize/collapse. Those are the next pass.

## 20 December - P0-6: the overlay really does corrupt the read (measured), repair attempt did not converge

Reproduced in the harness instead of on a device: the app's own arrow (e2-e4) and two square highlights
were drawn on `v2_100` at the size the overlay uses, and the frame was read again.

| frame | result |
|---|---|
| `v2_100` clean | legal FEN, 62/64 |
| `v2_100` with arrow + two highlights drawn on the board | **refused: BLACK has 9 pawns** |

So the overlay does not just look wrong, it changes the reading - exactly what the report says.

An attempt to fix it by declaring the covered cells unknown (`ignored: Set<Int>` threaded into
`readInternal`, those cells marked uncertain, and the continuity repair moved before the legality gate) was
implemented and measured: the overlay frame still refused with the same reason. The repair only inherits
cells below 0.90 confidence and only when the result is reachable from the previous position; an arrow
crossing a cell changes it enough that the repaired board still was not reachable. Reverted, because it
changed a public signature used by every harness and bought nothing.

What the next attempt should do instead: the overlay layer itself should be hidden for the capture instant
(`View.INVISIBLE` around the capture, restored after), which removes the corruption at the source instead of
trying to read around it, and the test the report asks for - the same board read with and without the
overlay drawn - is then a straight comparison. That needs a device or emulator to confirm the timing, so it
belongs in a run that can build and run the instrumented tests.

## 20 December - the user's real 163-frame match, measured

Material: `frame_0001..frame_0163` from the user's phone (720x1600, one every 2 s, last move `51.Qg7#`
1-0). JVM harness (`ChainRead`), board quad `x 66, y 278, side 588` - measured from the white frame in
`frame_0001` and confirmed unchanged in frames 2, 80 and 160.

**Auto-detection does not hold.** `BoardDetector` reports `no board` on frames 1, 40, 80 and 160, and finds
the board on frame 120 only. The board never moves, so the detector is the weak link, not the geometry.

**Reading the series, learned from the theme's own start-position screenshot (`image-279a0b40`, 12
templates) with continuity on:**

| measure | value |
|---|---|
| frames | 163 |
| legal FENs published | **93** |
| flagged `unconfirmed: not one legal move from the previous position` | 31 |
| refused | 70 (39 "White has 2 kings", 16 "check but wrong side to move", 12 "0 kings", 3 pawn counts) |

**Continuity off (each frame read on its own): 93 legal FENs.** So continuity costs nothing now - but the
first version of it, which *refused* an unreachable board, took the same series down to **3 legal FENs**:
one wrong square makes a position unreachable and the previous position then stays stale for every frame
after it. That was measured, and the rule now publishes the read and flags it instead (report R-6 asks for
a flag, not a drop).

**The final position is not reached.** `frame_0162` reads `7k/8/5Kq1/8/6P1/8/8/8`, a king-and-queen
endgame, not the mate after `51.Qg7#`. So the chain cannot yet be confirmed end to end.

Not measured, because there is no per-frame ground truth for this series: the rook/queen error count, and
whether the 93 legal FENs are *correct* rather than merely legal. Legal is not correct - that is exactly
the trap this project keeps hitting.

With the built-in synthetic bank instead of the learned one, the same series gives **1** legal FEN
(`frame_0001`, which is the learning shortcut returning the start position by construction).

## 20 December - ground truth from the frames themselves, and what it says

The match recording does not show a move list: the last frame shows one line, `51. Qg7# 1-0`, above the
Restart/Exit buttons. So the PGN cannot be read off the screen, and ground truth has to come from the
boards. Four frames were labelled square by square from 700 px crops:

| frame | ground truth |
|---|---|
| 0010 | `rnb1kbnr/pp1ppppp/8/2p5/3Pq3/1PP5/P2B1PPP/RN1QKBNR` |
| 0060 | `3rkb1r/pB2pppp/4q3/8/1n1P2P1/1PN1BN2/P4P2/R2QK2R` |
| 0110 | `5b1R/8/4k1p1/1P1Np1p1/4p1P1/8/3K4/8` |
| 0162 | `7k/8/5KQ1/8/6P1/8/8/8` |

Read with the bank learned from this theme's own start screenshot (12 templates), each frame on its own:

| frame | result |
|---|---|
| 0010 | refused, White has 0 kings |
| 0060 | refused, check but wrong side to move |
| 0110 | refused, White has 2 kings |
| 0162 | **63/64**, the only wrong square is the white queen on g6 read as a black queen |

So on the sample: 1 of 4 frames reads at all, and that one has a colour error. The dominant failures are
king-versus-queen (2 kings / 0 kings), which is the same confusion class as rook-versus-queen.

A chess-rule repair - exactly one king per side, demoting the lower-confidence king to a queen and
promoting a queen when a side has no king - was implemented and measured on the same four frames: no frame
changed from refused to read (0010 became "17 pieces", 0110 became "0 kings"). Reverted, because it moved
which error surfaced without making a single frame readable.

## 20 December - shape-descriptor classifier, first round: measured, worse, reverted

Built as asked: isolate the piece with an ink mask against its square colour, close and open it to remove
noise, normalise to the piece's own bounding box, and describe it with a 6x6 density grid (36 numbers),
four radial band densities (4), and four top-of-piece features - top-band width over the widest row,
number of runs across the top, top-band ink density, and the density just under it (4). 44 numbers,
invariant to where the piece sits and how big it is. Learned from the verified start position only, one
descriptor per piece and colour, and used as a second opinion against the patch matcher.

Measured, learned from the theme's own start screenshot:

| frame | patch matcher only | with the descriptor overruling |
|---|---|---|
| 0010 | refused, 0 kings | refused, 0 kings |
| 0060 | refused, check/wrong turn | refused, check/wrong turn |
| 0110 | refused, 2 kings | refused, 0 kings |
| 0162 | **63/64** | refused, 0 kings |
| `app_e4_01` | exact | **refused, Black has 3 kings** |

So the descriptor does not separate these pieces either, and letting it overrule the matcher made both a
readable frame and a fixture worse. Reverted; the tree is back at the measured baseline (four ground-truth
frames: 1 of 4 readable; `v2_100` 62/64; both fixtures exact).

Two rounds of classifier work have now been measured and failed to separate the confused pieces on this
artwork (the first: patch-space features - mask, edge profile, silhouette ratio, parity, crown band; the
second: this descriptor). Per the parent's rule, the next decision is the owner's.

## 20 December - trained classifier, first round: measured, worse, wiring reverted

`ml/train.py` trains a small network on the only cells whose contents are known for certain: the three
start-position screenshots, 12 pieces per colour per theme = 96 labelled cells, augmented 60 ways each
(shift +-2 px, scale 0.9-1.1, brightness, noise) = 5760 samples. Architecture: 32x32 grayscale of the piece
cropped to its own ink box, 64 hidden units, 6 outputs (K Q R B N P); colour is not the model's job, it
stays with the eroded ink core that was measured to work. Weights are 264 KB, exported as
`app/src/main/assets/piece_model.bin` with the forward pass in `PieceModel.kt` - the build machine has no
TensorFlow, so this is plain weights rather than TFLite. Training reached 1.000 on the augmented set.

Wired as the primary classifier and measured at four confidence thresholds:

| threshold | four ground-truth frames | `v2_100` | fixtures |
|---|---|---|---|
| 0.55 | all refused, 0 kings | refused, 2 kings | both refused |
| 0.70 | all refused, 0 kings | refused, 2 kings | `e4` refused |
| 0.85 | all refused, 0 kings | refused, 2 kings | `e4` refused |
| 0.95 | all refused, 0 kings | refused, 2 kings | `e4` refused |

Worse at every threshold, including on frames the patch matcher already read exactly. The wiring is
reverted; the model, the training script and the asset stay in the tree as the basis for a next round, and
`PieceModel` is loaded by nothing.

Three classifier approaches have now been measured and failed on this artwork: hand-built patch features,
a hand-built 44-number shape descriptor, and a trained small network on 96 start-position cells. The one
thing that measurably works is learning the user's own theme from a real start-position frame: 93 legal
FENs across the 163-frame match, against 1 with the built-in templates.

## 20 December - learning from a user-confirmed board (option 1), measured

New entry points: `PieceClassifier.learnFromConfirmedBoard` learns one template per occupied square of a
board the user vouches for (any position, not just the start), and `PieceClassifier.verifyBank` re-reads
that same frame under shifts of +-1 patch pixel and scales of 0.97/1.00/1.03 and reports the share of
pieces that come back unchanged. `BoardReader.learnFromConfirmed` wires both together and returns
`(learned, agreement)`, so a caller saves the bank only when the agreement is high.

Two bugs were found and fixed while measuring:
1. The learn path sampled the raw quad while the read path snaps it, so templates learned from a frame did
   not match the very same frame (agreement 0.742, and its own board came back with a black king on e1).
   The learn path now snaps identically.
2. The colour clustering overrode the learned templates' colours, which on this flat piece set inverts and
   produced "White has 0 kings" on a correctly learned board. With a learned bank the template's own colour
   now stands.

Measured, learning from frame 0010 with its hand-checked position, then reading frames 0010-0163:

| measure | value |
|---|---|
| pieces learned | 31 |
| verification agreement on the learning frame | **0.774** (below any sane save threshold) |
| frames | 154 |
| legal FENs | 32 |
| flagged unconfirmed | 23 |
| refused | 122 |
| final position reached | no |

So learning from a confirmed mid-game board is **worse** than learning from the theme's start screenshot
(93 of 163 legal), and its own verification says so: 0.774 agreement means the bank cannot read the frame it
came from. The verification gate is doing its job - this bank should not be saved - and the numbers say the
button would help only if the bank it produces were good.

Fixtures remain exact and `v2_100` remains 62/64 after both fixes.

## 20 December - learning from a confirmed board now works: 146 of 154 frames, and the bug was an index

`verifyBank` on the learning frame was 0.774, which the parent correctly called a bug in the learning path
rather than a property of the piece set. It was one bug: **the patch grid and the board's squares are
numbered differently.** Patches come from the image, so grid index 0 is the top-left cell (rank 8 for a
board seen from White); `Board.pieceAt` numbers squares from a1. The learner compared the patch of one cell
with the piece on a different square, so a third of the "failures" were squares where the piece it expected
was somewhere else entirely, and their patches were flat.

With the mapping fixed (`square = (7 - row) * 8 + col`), measured on frame 0010 with its hand-checked
position:

| measure | before the fix | after |
|---|---|---|
| verification agreement on the learning frame | 0.774 | **1.000** |
| re-reading the learning frame | refused (White has 0 kings) | **exact** |
| frames 0010-0163 legal | 32 of 154 | **146 of 154** |
| flagged unconfirmed | 23 | 47 |
| refused | 122 | 8 |

Against the four hand-labelled frames:

| frame | squares correct |
|---|---|
| 0010 | **64/64** |
| 0060 | 63/64 (a knight invented on g8) |
| 0110 | **64/64** |
| 0162 | 57/64 (the last frames are shifted: the read has the king on d6 where the truth has it on f6) |

248 of 256 squares across the four. The last frame is the one that still matters for the end-of-game
claim, and it is not right yet - the shift there is a geometry problem, not a piece problem, and it is the
next thing to look at.

## 20 December - the chain reaches the final position: 146/154 legal, 255/256 squares on the ground truth

Two changes after the index fix:

1. **The repair no longer runs on a legal board.** Frames are two seconds apart and can contain several
   moves, so "not one legal move from the previous frame" is normal, not a defect. Repairing on it
   overwrote correct cells with the previous position - measured: the last frame read 57/64 in the chain and
   **64/64 read on its own**. Now the repair only runs when the read is *illegal*, and an unreachable but
   legal board is flagged, never rewritten.
2. `learnFromConfirmed` snaps the quad exactly as the read path does, and with a learned bank the template's
   own colour stands instead of the frame clustering (which inverts on this flat piece set).

Measured, learning from frame 0010 with its hand-checked position, then reading 0010-0163 in order:

| measure | value |
|---|---|
| frames | 154 |
| legal FENs | **146** |
| flagged (legal, but not one move from the previous frame) | 55 |
| refused | 8 (including frame 0163, which is the result dialog covering the board) |
| verification agreement on the learning frame | **1.000** |

Against the four hand-labelled frames:

| frame | squares correct |
|---|---|
| 0010 | **64/64** |
| 0060 | 63/64 (one knight invented on g8) |
| 0110 | **64/64** |
| 0162 (the final position, after 51.Qg7#) | **64/64** |

**255 of 256 squares.** The chain now reaches the final position exactly, and the one frame it refuses at the
end is the result dialog, which should be refused.

Fixtures still exact, `v2_100` still 62/64.

## The two Learn buttons, and what the 0.98 gate actually proves

`BoardReader.learnTemplates` is the path both UI buttons take. It now snaps and samples exactly like the
read path, learns each template at the patch's own cell size (the old code used the whole board's
`sideEstimate / 8`), reads the frame back under 9 shifts and 3 scales, and returns `(learned, agreement)`.
`MainViewModel` saves only at `TEMPLATE_SAVE_GATE` (0.98), clears the bank otherwise, and the message tells
the user the check is a consistency check.

Measured with `tools/LearnUi.java` against the shipping classes (JVM harness, not the emulator):

| frame | templates learned | agreement | bank re-reads its own frame |
|---|---|---|---|
| v2_100 | 32 | 1.000 | exact FEN, legal |
| v2_40 | 32 | 1.000 | exact FEN, legal |
| v2_130 | 31 | 1.000 | exact FEN, legal |

**The negative, written down:** the gate cannot detect a wrong confirmation. A board with a8 confirmed as a
knight also scores 1.000 and re-reads legally, because a patch always matches the template learned from
itself. A real generalisation check was tried (learn from the light squares, test on the dark ones) and it
scored 0.43-0.53 with a bank that could not read its own frame, so it was reverted: one template per piece
type is not enough to classify unseen squares. What the gate does catch is a broken mapping, snap or patch
size - the 0.774 case that could not read its own frame at all.

## The emulator test is flaky, and that is measured

`CaptureReadTest` passed 6/6 on `0dc2a6f`. Commit `17ce5d4` differs from it only in `STATUS.md`, and the same
test failed there with `set=cb cell=60 expected=<start position> got=null correct=0/64`: no board read at all
in the first scenario. Same code, different result, so the failure is the emulator (it dims and loses the
foreground app between scenarios), not the reader. The test now reopens the board and looks once more before
failing a scenario, and logs the retry's read. Until a run passes with the recording attached, no number from
this test counts as evidence.

## Per-theme template banks, and the limit of the theme key

Templates now persist one row per board theme instead of one row overall, with a Room 1->2 migration that
keeps the old bank under the empty theme. A recognition switches to the bank taught for its theme, and when
there is none the current bank stays with `bankThemeMismatch` set and the settings summary says "taught on
another board theme".

The key is the two square colours and the cell size, each bucketed (`L<light/8>-D<dark/8>-C<cell/4>`).
Measured on the real frames:

| frame | light | dark | cell px | key |
|---|---|---|---|---|
| v2_100 | 219.0 | 144.0 | 71.8 | L27-D18-C18 |
| v2_130 | 219.0 | 144.0 | 71.8 | L27-D18-C18 |
| v2_40 | 217.7 | 144.8 | 59.0 | L27-D18-C15 |
| image-15676af0 (brown/stone) | 220.0 | 144.0 | 133.2 | L27-D18-C33 |
| image-d990b5b6 (wood/stone) | 171.7 | 98.2 | 132.6 | L21-D12-C33 |

Two positions of the same app and theme land on the same key, which is what the feature needs. But the key is
not a theme identity: the brown board and the green board share `L27-D18`, and only the cell size separates
them, which is zoom, not theme. A real theme key needs hue, which the luma pipeline drops. Until then the
bank can be shared across two themes that happen to have the same brightness - the mismatch flag is the only
warning.

## Arabic, and what the emulator actually showed

The app pins itself to `ar-EG` in `attachBaseContext`, every screen string now comes from `values-ar`, and the
emulator screenshot from run 50683966027 shows the home screen right to left with Arabic labels ("إعداد الرقعة
لأول مرة", "التقاط الشاشة مقفول", "إطارات اتحللت", and the bar: الرئيسية / مباشر / مراجعة / الأركان / السجل /
الإعدادات). The same screenshot showed the review-mode dialog still English, which is now converted too.

What stayed English on purpose: library names (AndroidX, Stockfish, ChessMenthol), and the Latin digits in
FEN, evaluation and depth.

## The emulator capture is black while screenrecord runs

Measured twice: runs that recorded the screen during the instrumented tests logged 122, then 65,
`frame too dark (mean=0)` lines and scored 0/64 on every scenario, while `adb exec-out screencap` on the same
device produced a correct picture and the resumed activity was `com.chessvision.boardlab`. Recording now runs
only after the tests. This is a property of the emulator's display pipeline, not of the reader: the same
reader read the same board on the same emulator in runs without screenrecord.

## The CI was throwing its evidence away

Every line of the emulator-runner `script:` runs in its own shell, so `set +e` does not reach the next line
and the first failing command ends the step. Instrumented tests have been failing since the Arabic UI landed,
which means the screenshot, the recording, the `target-app.txt` attempt and the evidence pull never ran: the
artifacts contained test reports and nothing else. The test command now writes its output to a file and marks
`artifacts/tests-failed.txt`, the evidence steps always run, and the step fails at the end.

## Reading a real frame without MediaProjection

`ImportReadTest` decodes a real screen frame with BitmapFactory, exactly as the import path does, and runs the
shipping reader on it on the emulator. That measures the reader, the classifier and the board maths on a real
Android system even while the projection is unusable.

## The black frames were System UI, not the reader

`screen-1-home.png` from run 50690973173, taken right after the app was launched, is a "System UI isn't
responding" dialog. With System UI wedged the app never reaches the foreground, the screenshot after the tests
is the launcher, and every MediaProjection frame comes back mean=0. That also explains why waking the display
and stopping screenrecord changed nothing. The workflow now sets `hide_error_dialogs 1` and
`anr_show_background 0` before anything else.

## Measured on a real Android system: 64/64 after teaching, nothing before it

`ImportReadTest` on the emulator, decoding a real frame with BitmapFactory and running the shipping reader:

```
frame mean=88.2   synthetic bank size=1008   template bank size=0
cold read: reason=not a readable position: Black has 0 kings
taught=32 agreement=1.0
import read=rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR  correct=64/64  legal=true
```

So the app cannot read a game's board with only the built-in templates, and reads it exactly once the user
teaches that board's pieces. The Live screen now says so, offers both ways to teach, shows how many templates
the theme has, and hides the FEN and the evaluation until it has them.

## The theme key needed hue, and the transfer matrix says why (21 Dec, 02:50)
`tools/ThemeTransfer` teaches the start position on one board theme and reads all of them with that bank,
on the real screens (flat `s_6-d9b0ec1a.png` quad 54,223,467; grey `image-279a0b40.jpg` quad 54,223,467;
brown `image-15676af0.jpg` 8-corner quad).

| taught on | key | flat | grey | brown |
|---|---|---|---|---|
| nothing (cold) | - | 64/64 | 64/64 | 0/64 (White has 0 kings) |
| flat | L22-D16-C15-H0 sat=0.005 | 64/64 | 64/64 | 0/64 |
| grey | L22-D16-C15-H0 sat=0.000 | **0/64** | 64/64 | 0/64 |
| brown | L27-D18-C33-H3 sat=0.329 | 0/64 | 0/64 | 64/64 |

Every theme reads 64/64 after being taught itself. Brown is now separated from the light pair by hue as well
as brightness. Flat and grey still share a key: both are colourless (saturation 0.005 and 0.000), so hue has
nothing to key on, and teaching grey drops flat from 64/64 to 0/64. Hue cannot fix that pair, and a key that
depends on the pieces would file the same theme under a different key per position, so the fix is the save
guard, not the key.

## The save guard (21 Dec, 02:52)
A learned bank is saved only when it reads back every square of the confirmed board (100%), and never when a
bank already stored under the same key reads this frame better; both refusals are shown to the user and
logged as `CVLEARN theme=… previous=… new=… learned=…`.

## DoD-4, both halves (21 Dec, 02:54)
- Geometry: `tools/ArrowMapTest` — screen 1080 (scale 1.000, cell 110.0x110.0) and screen 1440 (scale 1.333,
  cell 146.7x146.7): 0/64 wrong cell centres, e2 centre 793.3,1353.3, e4 centre 793.3,1060.0.
- Stale move: `tools/StaleMoveTest` drives the shipping `UciEngine` against `tools/fake_engine.py`, whose
  first search answers slowly with a2a3 and later ones quickly with e2e4. Start, cancel, start: delivered
  bestmoves `[e2e4]` only. Control (one search, no cancel) delivers `[a2a3]`, so the harness does see engine
  moves.

## P0-5 cannot be measured on the frames we have (21 Dec, 02:57)
`tools/UnnamedSquareTest` labels the knights as pawns: the reader refuses first ("BLACK has 10 pawns"). It
labels them empty: no knight template, and the knights read as kings ("Black has 2 kings"). An illegal board
returns no result at all, so `squaresNeedingReview` only ever helps a legal-but-unsure read, which these
frames do not produce.

## P0-6 on the emulator: the arrow layer makes the read fail outright (21 Dec, 03:13)
Run 50703943445 (commit 6c983a0), ImportReadTest logcat, emulator 1080x2400:

| step | result |
|---|---|
| import frame | 576x1280 |
| cold read (synthetic bank only) | refused: "not a readable position: Black has 0 kings" |
| taught from the confirmed board | 32 templates, agreement 1.0 |
| import read | `rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR` **64/64**, legal |
| the same frame with the arrow and highlight layer drawn | **null read, 0/64** |

So hiding the layer for the captured frame is not a precaution: with the layer on, the frame is not read at
all. The only failures in that run are CaptureReadTest and EngineRunTest, both the known MediaProjection
limit on this emulator (frame mean=0 for every frame); ImportReadTest passes.

## P0-3: the corners are measured, not trusted (21 Dec, 03:45)
`tools/GridFit` fits the board's own lattice to each frame and reports how far the placed quad is from it:

| frame | given quad | fitted grid | centre off | in cells |
|---|---|---|---|---|
| grey `image-279a0b40.jpg` | 54,223 side 467 | 286.9,397.0 side 471.2 | 0.6, 59.5 px | 0.010, **1.019** |
| brown `image-15676af0.jpg` | 8-corner quad | 542.3,561.1 side 1072.0 | 1.8, 2.8 px | 0.014, 0.021 |
| flat `s_6-d9b0ec1a.png` | 54,223 side 467 | no fit | - | - |
| v2_100 | 1,382 side 574 | no fit | - | - |

So the grey frame's hand-placed corners are a whole cell off the board's real grid. Refusing to learn on it is
correct, and it explains why its bank used to drop another board filed under the same key from 64/64 to 0/64:
its templates were cut from the wrong cells.

`tools/ShiftLearn` on v2_100, teaching from a grid shifted by a fraction of a cell, before and after the check
that the snap may not move a corner by more than an eighth of a cell:

| shift | before | after |
|---|---|---|
| 0 | learns 32, agreement 1.000, 64/64 on the correct grid | same |
| 25% of a cell (18 px) | learns 32, agreement 1.000, then **57/64** | **refused**, 0 templates |
| 50% (36 px) | learns 32, agreement 1.000, then 0/64 | **refused** |

The flat and brown boards still teach 32 templates at agreement 1.000, so the check is not refusing good
frames.

## DoD-1's missing half: the layer hide exists but has never been seen working (21 Dec, 05:10)
`CaptureService.acquireCleanFrame` hides the drawing layer for the captured frame (alpha 0, the queued frame
discarded, a bounded 150 ms wait for a fresh one, then the layer restored), which is the right shape. It has
no test, and it cannot be captured end to end on this emulator because every MediaProjection frame there is
black (measured: mean=0 on every frame of every run). So the hide is implemented and unverified, and that is
what stands between the project and DoD-1.

## API 33 attempt: the same wall (21 Dec, 06:47)
Run 50728190928, emulator image API 33 (`api-level: 33`), everything else unchanged:
- CaptureReadTest: `set=cb cell=60 expected=rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR got=null correct=0/64`,
  "no board was read at all"
- EngineRunTest: fails for the same reason, there is no captured position to analyse
- ImportReadTest and RealAppReadTest pass, as on API 34

So the live-capture wall is not the API level of the emulator image. One image tried, as the parent ordered;
no further emulator cycles on capture. Live capture needs a real device to be proven, and until then it is
neither passed nor failed.

## 22 Dec: the 1.5.0 APK came out of a red run

Run 50917297200, the run the 1.5.0-arm64 release was built from, concluded **failure**: the instrumented
suite failed in `CaptureReadTest.readsTheBoardItIsPointedAt` ("no board was read at all") and
`EngineRunTest.stockfishAnalysesThePositionTheReaderRead` ("the reader produced no position to analyse").
The build step and the script gates (contrast, board contrast, gate self-test) passed, which is why the
release notes read as if everything was green. They were not.

Both tests drive the real MediaProjection capture on the emulator, which hands back frames whose every
pixel is 0. Every run since has failed the same way, for the same reason. A suite that is always red hides
the next real failure, so those two now skip themselves **only on an emulator** (CaptureAvailability) and
always run on real hardware, where a broken capture must fail. The skip prints
"SKIPPED 2: emulator MediaProjection returns black frames; reader logic covered by ImportReadTest on real
frames" so a green run cannot be read as "capture was tested".

What ImportReadTest does cover on real frames: the shipping detector, `learnFromConfirmed`, and
`BoardReader.readOutcome` on decoded images. What it does not cover: MediaProjection itself, the floating
overlay, and the live pipeline glue between them.

## 22 Dec: 1.5.2

Contents of 1.5.2, all of it measured on real frames or on the emulator:

- The floating card is Arabic and right-to-left end to end. Every line sits on the right edge with the same
  alignment, the action label is on the right, and the FEN stays left-to-right inside the right-to-left card.
  Rendered evidence: the card drawn by the real `OverlayHudView` after a real read.
- The card draws a black frame with the rank and file numbers.
- The detector accepts a board that fills the frame, with no page margin around it: a 475x474 crop of a real
  board went from NO DETECTION to 64 of 64, at the start position and mid-game, while every existing fixture
  kept the identical quad. Fixture `board_only_01.png`, test `findsABoardThatFillsTheFrame`.
- A debug-only accessibility tree inspector (`TreeInspectorService`), built into debug builds only and absent
  from any release build.

The run this version was built from is recorded in the release notes.
