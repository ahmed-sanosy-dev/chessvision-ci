# Ground truth for the user's own frames

Hand-labelled square by square from the images themselves (the board crop at 2x, read visually), before
any code was written against them. Every number reported for these frames is compared to this file.

| frame | file | quad (x, y, side) | FEN | squares |
|---|---|---|---|---|
| v2_40 | `v2_40-7aee9432.png` | 51, 426, 472 | `rnbqkbnr/pppp1ppp/4p3/8/8/3P4/PPP1PPPP/RNBQKBNR` | 32 |
| v2_100 | `v2_100-29234384.png` | 1, 382, 574 | `rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR` | 30 |
| v2_130 | `v2_130-baabe6c5.png` | 1, 382, 574 | `r1b1k1nr/ppppqppp/2n1p3/8/1P2P2P/3P2P1/PP3P2/RNBQKBNR` | 32 |

Notes on how each was read:

- **v2_40** grey board, White's side at the bottom. Rank 8 complete (`rnbqkbnr`), rank 7 has a hole on e7,
  a **black** pawn on e6, a white pawn on d3, and d2 empty. 32 pieces on the board.
- **v2_100** grey board. a8 rook, b8 **knight**, c8 bishop, d8 empty, e8 king, f8 empty (green
  highlight), g8 knight, h8 rook.
  Rank 7 full but for e7. Black bishop b4, black rook h4, black queen on... none: the piece on h4 is a
  **rook**, which is the cell the reader gets wrong. White bishop c1, white queen d1 (the cell the reader
  reports as empty), white rook h1 (read as a queen). 30 pieces.
- **v2_130** wooden board. Black queen on e7, black knight c6, black pawn e6, black c8 bishop, no b8 or d8
  or f8 piece. White pawns b4, e4 (green highlight), h4 (green highlight), d3, g3, a2, b2, f2. 32 pieces.

Side to move is not visible in any of the three screenshots, so every FEN above says `w`. Anything that
depends on side to move must not be scored against these frames.

These three frames are the **report set**. Tuning happens on other material: the emulator fixtures
(`app/src/androidTest/assets/real_app_start.png`, `real_app_e4.png`), the perturbed copies of them
(shift 2/4/6 px, scale +2/+4 %), and synthetic boards. A change is only reported here after it was
picked on the tuning material.
