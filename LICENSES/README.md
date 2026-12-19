# Third-party licences

| Component | Licence | How it is used |
|---|---|---|
| Stockfish 16 (`app/src/main/jniLibs/arm64-v8a/libstockfish.so`) | GPLv3 (`Stockfish-GPLv3.txt`) | Shipped inside the APK and driven over UCI. Full source: https://github.com/official-stockfish/Stockfish tag `sf_16`. |
| OpenCV | Apache 2.0 (`OpenCV-Apache-2.0.txt`) | No OpenCV code is linked. The detector and recogniser implement techniques OpenCV is known for (integral images, thresholding, normalised cross-correlation). |
| chess.js | BSD-2-Clause (`chess.js-BSD.txt`) | Reference for move-generation and FEN semantics. The Kotlin implementation in `core/chess` is original code. |
| AndroidX / Compose / Room | Apache 2.0 | Standard Android libraries. |

Because Stockfish is GPLv3 and is distributed inside this APK, the project as a whole is
distributed under the GPLv3 (`../LICENSE`). Corresponding source for Stockfish is available from the
upstream repository at the tag above, and this repository's own source is included in the delivery.
