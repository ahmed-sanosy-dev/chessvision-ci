P0-1 (NCC sensitive to grid offset and scale) — ✅ measured.
  Hand corners are snapped to the board's grid, and both the read and the learn path go through one check
  (BoardReader.settleQuad): a snap that moves a corner half a cell or more is refused, a learn refuses at an
  eighth of a cell, and the lattice fit confirms only when it agrees within a quarter cell.
  Measured with tools/ShiftLearn on v2_100: shift 0 learns 32 templates at agreement 1.000 and reads 64/64;
  a 25% shift (18 px) and a 50% shift (36 px) are both refused at learn time. The 25% case used to learn 32 at
  1.000 and then read 57/64.
  The lattice fit cannot be the judge: its phase locked a whole cell away (0.99 cell on real_app_start.png,
  which reads correctly). The phase is now tied to the quad, so that slip cannot happen.

P0-2 (manual corners, no correction or verification) — ✅ measured.
  "manual corners means gridOk=true with no check" is gone from the code: a forced quad is snapped and
  checked, and a quad the lattice cannot confirm is published as an unconfirmed read, flagged to the user
  ("الأركان مش متأكدة — راجعها لو الأرقام غلط") instead of being presented as checked.
  Corrected conclusion: the grey start screen's corners are fine (it reads the start position 64/64). My
  earlier claim that they were a whole cell off was wrong: it came from the lattice fit, whose phase was a
  cell out.

P0-3 (learning from the start position is fragile) — ✅ measured.
  Grid checked before learning (numbers in P0-1). A bank is saved only when it reads back 100% of the
  confirmed board. A stored bank that reads the frame better is never overwritten. Banks are per theme key
  L-D-C-H (hue added after a measured collision: flat and grey both keyed L22-D16-C15 before). A refused learn
  says why: "the corners do not sit on the board's grid" or "this theme already has templates that read this
  board better (N% against M%)".
  Measured: real_app_start.png reads rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR, legal, grid confirmed; the
  flat, grey and brown start screens each learn 32 at agreement 1.000 and read 64/64 after being taught.

P0-4 (two TemplateBank instances) — ✅ by code: one `val` bank, replaceWith() for loads, the processor reads
  the same object. Not re-measured on a device today.

P0-5 (squares the classifier cannot name vanish) — ✅.
  A refused read now carries the squares it was unsure about (measured: 1 square, g8, on the refused read
  "Black has 2 kings") and the import screen says how many are unclear instead of only "not readable".

P0-6 (the overlay is captured with the screen) — ✅ measured on the emulator.
  Run 50703943445, ImportReadTest: clean frame reads rnb1k1nr/... 64/64 legal; the same frame with the arrow
  and highlight layer drawn reads null, 0/64. Hiding the layer is a condition of the reader working at all.

R-1 (captureFps 1, arrow 3 s late) — ✅ by code: captureFps defaults to 4, so a frame every 250 ms. The
  end-to-end arrow latency on a device is not measured.

R-2 (frames ignored while the app is in front) — ✅ measured on the JVM: tools/CalibrationFramesTest 6 of 6,
  including "foreground screen is not read", "app transition frames are rejected", "in-flight result cannot
  publish across onStart".

R-3 (toLuma integer division) — ✅ by code: the step is a ceiling now, so a 1080 px frame steps by 2.

R-4 (arrow coordinates not mapped to the screen) — ✅ measured: 0/64 wrong cell centres at 1080 (cell
  110.0x110.0) and at 1440 (cell 146.7x146.7); e2 centre 793.3,1353.3, e4 centre 793.3,1060.0.

R-5 (no search id, stale bestmove) — ✅ measured: start, cancel, start delivers [e2e4] only; the control
  (one search, no cancel) delivers [a2a3], so the harness sees engine moves.

R-6 (ChangeTracker accepts any read after confirmation) — ✅ measured: legal e4 twice settles on e2e4; an
  impossible board is flagged unexplained and the previous move stands.

U-1..U-4 (training and guard defaults and texts) — ✅ by code and grep: training off by default and per
  session, guard off by default in the declaration and in load(), no "Analysis is on by default" text.

U-5 (HUD too large, covers the game's buttons) — 🟡 applied (smaller, collapsible HUD); not verified by a
  screenshot of the HUD over a real game today.

U-6 (Reset/Save letter-wrapping, cut labels, RTL punctuation) — 🟡 applied in the Arabic pass; the last
  screenshot I have of the app is the home screen, not those buttons.

U-7 (Learn needs only an import, no confirmation that it happened) — ✅ the learn path reports the templates
  learned and the read-back percentage, and refuses loudly when it saves nothing.

U-8 (English UI on an Arabic device) — ✅ the app runs in Arabic RTL (screenshot from run 50707133267).

## Fixed after the emulator screenshots (21 Dec, 06:25)

The board was drawn mirrored in Arabic: measured in run 50719974253, the files ran h..a from the left and
rank 1 came out rook-knight-bishop-king-queen while the FEN was correct. Cause: Compose lays a Row right to
left under RTL, and the board's mapping was right. Fixed by pinning the board's layout direction to LTR
(a9db6fc) and verified by screenshot in run 50725235083: bottom-left label "a", files a..h left to right,
rank 1 rook-knight-bishop-queen-king-bishop-knight-rook, matching rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR.

The Live tab now has a captured status line: "القطع مش متعلمة — دوس علّم" (run 50722930900, screen-3b-live.png),
which is the permanent "pieces learned for this theme" line the parent asked for.

DoD-1 (start position 64/64 with the HUD and arrow on screen) — 🟡, and now I know exactly what is missing.
  The reader reads 64/64 on the clean frame and 0/64 with the layer drawn (P0-6, emulator). The app hides the
  drawing layer for the captured frame (CaptureService.acquireCleanFrame: alpha 0, the queued frame discarded,
  a bounded wait for a fresh one, then restore), but that path has no test and cannot be captured end to end
  here because every MediaProjection frame on this emulator is black (mean=0). So the hide is implemented and
  unverified, and that is the last thing between us and DoD-1.

DoD-2 (another theme reaches the same result after one learn) — 🟡.
  Taught themes read 64/64: flat, grey and brown each learn 32 templates at agreement 1.000 and read 64/64.
  Cold, flat and grey already read 64/64 and brown does not (White has 0 kings). What is missing is the same
  thing as DoD-1: one run through the app itself, on the emulator, with the layer hidden.

DoD-3 (no board visible, no FEN) — ✅ the cold read refuses with a reason ("not a readable position: Black
  has 0 kings") and publishes nothing.

DoD-4 (arrow on the right squares at two sizes, no stale move) — ✅ both halves, numbers above.

DoD-5 (training and guard defaults and texts agree) — ✅ same evidence as U-1..U-4.

DoD-6 (the final report separates JVM, emulator, device and unverified) — this table.

Not verified at all: any physical phone; a live online game; the app's own read path with the overlay hidden
end to end; HUD-over-game screenshots.
