package com.chessvision.ai.core.vision

import com.chessvision.ai.core.chess.Board
import com.chessvision.ai.core.chess.MoveGen
import com.chessvision.ai.core.chess.Color
import com.chessvision.ai.core.chess.Piece
import com.chessvision.ai.core.chess.PositionValidator
import com.chessvision.ai.core.chess.Squares
import kotlin.math.abs

/** One full read of a frame. */
data class RecognitionResult(
    val board: Board,
    val quad: BoardQuad,
    val readings: List<SquareReading>,
    val rotation: Int,
    val confidence: Float,
    val squaresNeedingReview: List<Int>,
    val detectionScore: Float,
    val lightMean: Float,
    val darkMean: Float,
    val legal: Boolean,
    val legalProblems: List<String>,
    /** False when the grid could not be trusted and the read must not be used. */
    val gridOk: Boolean = true,
    val gridReason: String = "ok",
    /**
     * False when the corners were used but the board's own lattice could not confirm them. The read is still
     * published, because refusing it was measured to break a real app's board, but it must not be presented as
     * confirmed: the user has to be told the corners are unverified.
     */
    val gridConfirmed: Boolean = true,
    val gridGapCv: Float = 0f,
    val gridSquareness: Float = 0f,
)

/**
 * Turns a frame into a position.
 *
 * Orientation is not assumed: all four board rotations are tried and scored on legality and
 * recognition confidence, because a phone can capture a board from either side and the capture
 * region has no inherent "up". Side to move is inferred from the position itself, since it is
 * not visible in the picture.
 */
object BoardReader {

    /** The reason a read carries when the corners were used but no lattice could confirm them. */
    const val UNCONFIRMED_GRID = "snapped; the board's lattice could not confirm it"

    fun samplePatches(
        image: LumaImage,
        quad: BoardQuad,
        lightMean: Float = 0f,
        darkMean: Float = 0f,
    ): List<CellPatch> {
        val sampler = QuadSampler(quad)
        val patches = ArrayList<CellPatch>(64)
        // A 4% inset clears the grid lines while still covering the whole piece, base included.
        // Cutting the base off would flatten every silhouette into the same shape.
        val inset = 0.04f
        // One cell is 1/8 of the board; the inset is 10% of a cell, so each cell's sample window
        // runs from its own 10% mark to its 90% mark.
        val span = 1f / 8f
        val usable = span * (1f - 2f * inset)
        // One patch pixel covers this many image pixels. When that is more than one, each patch
        // pixel is the mean of its whole footprint instead of a single bilinear tap: on a big board
        // (130 px cells, ~4 px per patch pixel) point sampling steps over the piece outline and the
        // patch ends up as aliased noise, which made large captures read worse than small ones.
        val sat = IntegralImage.of(image)
        val footprint = usable * quad.sideEstimate / PieceClassifier.PATCH
        val box = footprint.toInt()
        for (row in 0..7) {
            for (col in 0..7) {
                val luma = FloatArray(PieceClassifier.PATCH * PieceClassifier.PATCH)
                for (py in 0 until PieceClassifier.PATCH) {
                    for (px in 0 until PieceClassifier.PATCH) {
                        val u = col * span + span * inset + usable * (px + 0.5f) / PieceClassifier.PATCH
                        val v = row * span + span * inset + usable * (py + 0.5f) / PieceClassifier.PATCH
                        val (ix, iy) = sampler.point(u, v)
                        luma[py * PieceClassifier.PATCH + px] = if (box >= 2) {
                            // Keep the whole footprint inside the image; the box mean has no edge padding.
                            val x0 = (ix.toInt() - box / 2).coerceIn(0, image.width - box)
                            val y0 = (iy.toInt() - box / 2).coerceIn(0, image.height - box)
                            sat.mean(x0, y0, x0 + box, y0 + box)
                        } else {
                            image.atFloat(ix, iy)
                        }
                    }
                }
                // Grid (col,row) with White at the bottom maps to board square (col, 7-row).
                val isLight = (col + 7 - row) % 2 == 1
                patches.add(
                    CellPatch(
                        square = row * 8 + col,
                        size = PieceClassifier.PATCH,
                        luma = luma,
                        isLightSquare = isLight,
                        cellSizePx = quad.sideEstimate / 8f,
                    )
                )
            }
        }
        return patches
    }

    /**
     * Works out what an empty square looks like for each of the board's two square colours.
     *
     * Squares alternate, so all cells of one parity share a colour. The reading used for each cell is
     * the brightness of its *corners*: a piece is drawn in the middle of the square, so the corners
     * still show the empty square even when a piece fills most of the cell. The median over a parity
     * is then stable even if some squares carry a highlight.
     */
    fun assignBackgrounds(patches: List<CellPatch>): Pair<Float, Float> {
        // An empty square is flat; a piece always adds edges. So each parity's square colour is the
        // brightness of its *flattest* cells. Counting the most common value does not work: on a
        // full board half of each parity carries a piece, and the pieces outvote the squares.
        val flatPerParity = arrayOf(ArrayList<Float>(32), ArrayList<Float>(32))
        val meansPerParity = arrayOf(ArrayList<Float>(32), ArrayList<Float>(32))
        for (patch in patches) {
            flatPerParity[parityOf(patch)].add(roughness(patch))
            meansPerParity[parityOf(patch)].add(cellMean(patch))
        }
        val colours = FloatArray(2)
        for (p in 0..1) {
            val order = flatPerParity[p].indices.sortedBy { flatPerParity[p][it] }
            val take = kotlin.math.max(4, order.size / 3)
            var sum = 0f
            for (i in 0 until take) sum += meansPerParity[p][order[i]]
            colours[p] = if (take > 0) sum / take else 0f
        }
        for (patch in patches) {
            patch.backgroundMean = colours[parityOf(patch)]
        }
        return kotlin.math.max(colours[0], colours[1]) to kotlin.math.min(colours[0], colours[1])
    }

    private fun parityOf(patch: CellPatch): Int = (patch.square / 8 + patch.square % 8) and 1

    private fun cellMean(patch: CellPatch): Float {
        var sum = 0f
        var count = 0
        for (y in 2 until patch.size - 2) {
            for (x in 2 until patch.size - 2) {
                sum += patch.at(x, y)
                count++
            }
        }
        return if (count > 0) sum / count else 0f
    }

    /** How much edge energy a cell has; flat cells are empty squares. */
    private fun roughness(patch: CellPatch): Float {
        var total = 0f
        var count = 0
        for (y in 2 until patch.size - 3) {
            for (x in 2 until patch.size - 3) {
                val dx = patch.at(x + 1, y) - patch.at(x - 1, y)
                val dy = patch.at(x, y + 1) - patch.at(x, y - 1)
                total += abs(dx) + abs(dy)
                count++
            }
        }
        return if (count > 0) total / count else 0f
    }

    /** The empty colour of every cell, taken from the parity model built above. */
    fun squareColours(patches: List<CellPatch>): FloatArray =
        FloatArray(patches.size) { patches[it].backgroundMean }

    private fun cornerMean(patch: CellPatch): Float {
        val n = patch.size
        val box = (n * 0.20f).toInt().coerceAtLeast(2)
        var sum = 0f
        var count = 0
        for (y in 0 until box) {
            for (x in 0 until box) {
                sum += patch.at(x, y); count++
                sum += patch.at(n - 1 - x, y); count++
                sum += patch.at(x, n - 1 - y); count++
                sum += patch.at(n - 1 - x, n - 1 - y); count++
            }
        }
        return if (count > 0) sum / count else 0f
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    /** Grid index (row * 8 + col, col = left to right) to board square for a given rotation. */
    fun squareFor(gridIndex: Int, rotation: Int): Int {
        val col = gridIndex % 8
        val row = gridIndex / 8
        val file: Int
        val rank: Int
        when (rotation and 3) {
            0 -> { file = col; rank = 7 - row }
            1 -> { file = row; rank = col }
            2 -> { file = 7 - col; rank = row }
            else -> { file = 7 - row; rank = 7 - col }
        }
        return Squares.of(file, rank)
    }

    /** One read, with the reason kept even when the grid was rejected. */
    /**
     * Learns this screen's pieces from a board the user has confirmed, and reports whether the templates
     * can read that same frame back.
     *
     * Returns the number of pieces learned and the agreement the verification measured; the caller saves the
     * bank only when the agreement is high enough.
     */
    fun learnFromConfirmed(
        image: LumaImage,
        classifier: PieceClassifier,
        quad: BoardQuad,
        board: Board,
    ): Pair<Int, Float> {
        // Templates learned from an unsnapped quad do not match the snapped patches the reader samples, which
        // made a bank fail to read the very frame it was learned from (measured: 0.742 agreement, and a black
        // king on e1 of its own frame). settleQuad does that snapping and then checks the result; it is given
        // the corners as placed, because snapping an already snapped quad makes the shift look like zero and
        // the check would pass anything (measured: a 25% shift learned 32 templates that read 57/64).
        val snapped = settleQuad(image, quad).first ?: return 0 to 0f
        val patches = samplePatches(image, snapped)
        val (lightMean, darkMean) = assignBackgrounds(patches)
        val learned = classifier.learnFromConfirmedBoard(patches, board, lightMean, darkMean)
        val agreement = classifier.verifyBank(patches, board, lightMean, darkMean)
        return learned to agreement
    }

    /**
     * The grid a read or a learn may actually use: the placed quad snapped to the board's own lines, and then
     * checked. Null when the grid cannot be vouched for, with the reason in the second element.
     *
     * The rule, measured: the snap may not move a corner by half a cell or more; when the board's lattice can
     * be fitted at all, its gaps have to be even and it has to agree with the snapped quad; and when no
     * lattice fits, the corners have to have been within an eighth of a cell already, because then there is
     * nothing else to check them against (measured: a 25% shift with no lattice fit learned 32 templates at
     * agreement 1.000 and read 57/64 afterwards).
     */
    fun settleQuad(
        image: LumaImage,
        quad: BoardQuad,
        strictWhenNoFit: Boolean = true,
    ): Pair<BoardQuad?, String> {
        val snapped = if (Tuning.float("cv.snapCorners", 2f) <= 0f) quad else QuadSnapper.snapPhase(image, quad).quad
        val cell = snapped.sideEstimate / 8f
        val moved = maxOf(
            kotlin.math.abs(snapped.centerX() - quad.centerX()),
            kotlin.math.abs(snapped.centerY() - quad.centerY()),
        )
        if (moved >= cell / 2f) {
            return null to "the corners are more than half a cell off the board's grid"
        }
        // A learn needs the tighter limit: a bank built on a grid a quarter cell off verifies against itself
        // and then reads 57/64 on the correct grid (measured with tools/ShiftLearn).
        if (strictWhenNoFit && moved > cell / 8f) {
            return null to "the corners are not on the board's grid"
        }
        // The lattice fit is used only to confirm, never to judge. Its phase is wrong by a whole cell on real
        // boards: measured on real_app_start.png, a frame the detector reads correctly, the fit sits 0.99 cell
        // from the detector's quad, and on the grey start screen it sits 1.02 cell from corners that read
        // 64/64. So a disagreement means "unconfirmed", not "wrong corners".
        val fit = GridLines.find(image, snapped, strict = false).fit
        // The lattice is periodic by one cell, so a free search can lock onto a lattice a whole cell away and
        // report a one-cell shift (measured: 0.99 cell on real_app_start.png, 1.02 cell on the grey start
        // screen whose corners read 64/64). The phase is therefore tied to the quad: the fitted lattice is
        // moved by whole cells until it sits nearest the placed corners, which is the same grid the board has.
        val alignedFit = fit?.let {
            val dx = Math.round((it.quad.centerX() - snapped.centerX()) / cell).toFloat()
            val dy = Math.round((it.quad.centerY() - snapped.centerY()) / cell).toFloat()
            it.quad.translated(-dx * cell, -dy * cell)
        }
        val confirmed = fit != null && alignedFit != null &&
            fit.gapCvX <= GridLines.MAX_GAP_CV && fit.gapCvY <= GridLines.MAX_GAP_CV &&
            kotlin.math.abs(alignedFit.centerX() - snapped.centerX()) < cell / 4f &&
            kotlin.math.abs(alignedFit.centerY() - snapped.centerY()) < cell / 4f
        return snapped to if (confirmed) "snapped onto the board's grid" else UNCONFIRMED_GRID
    }

    fun readOutcome(
        image: LumaImage,
        classifier: PieceClassifier,
        previous: Board? = null,
        forcedQuad: BoardQuad? = null,
        forcedRotation: Int? = null,
        requireGrid: Boolean = true,
        unsureOut: MutableList<Int>? = null,
    ): Pair<RecognitionResult?, String> =
        readInternal(image, classifier, previous, forcedQuad, forcedRotation, requireGrid)

    fun read(
        image: LumaImage,
        classifier: PieceClassifier,
        previous: Board? = null,
        forcedQuad: BoardQuad? = null,
        forcedRotation: Int? = null,
        requireGrid: Boolean = true,
    ): RecognitionResult? = readInternal(image, classifier, previous, forcedQuad, forcedRotation, requireGrid).first

    /**
     * The same read as [readOutcome], and when the position is refused it also hands back the squares the
     * classifier was not sure about, so the caller can point at them instead of saying only "not readable".
     */
    fun readOutcomeWithUnsure(
        image: LumaImage,
        classifier: PieceClassifier,
        previous: Board? = null,
        forcedQuad: BoardQuad? = null,
        forcedRotation: Int? = null,
        requireGrid: Boolean = true,
        unsure: MutableList<Int>,
    ): Pair<RecognitionResult?, String> =
        readInternal(image, classifier, previous, forcedQuad, forcedRotation, requireGrid, unsure)

    private fun readInternal(
        image: LumaImage,
        classifier: PieceClassifier,
        previous: Board?,
        forcedQuad: BoardQuad?,
        forcedRotation: Int?,
        requireGrid: Boolean,
        unsureOut: MutableList<Int>? = null,
    ): Pair<RecognitionResult?, String> {
        val detection = if (forcedQuad != null) {
            // Order matters: snap first, then verify, then read. Verifying the raw tap first is what
            // rejected an offset quad before a snap could rescue it.
            val snapMode = Tuning.float("cv.snapCorners", 2f)
            val snapped = if (snapMode <= 0f) forcedQuad
            else if (snapMode >= 2f) {
                val phase = QuadSnapper.snapPhase(image, forcedQuad)
                if (System.getProperty("cv.debug") != null) {
                    println("DBG snapPhase du=%.1f dv=%.1f zU=%.2f zV=%.2f ok=%s".format(
                        phase.du, phase.dv, phase.zU, phase.zV, phase.ok))
                }
                phase.quad
            } else {
                val snap = QuadSnapper.snap(image, forcedQuad)
                if (System.getProperty("cv.debug") != null) {
                    println("DBG snap dx=%.1f dy=%.1f scale=%.3f score=%.3f was=%.3f".format(
                        snap.dx, snap.dy, snap.scale, snap.score, QuadSnapper.score(image, forcedQuad)))
                }
                snap.quad
            }
            // Saved corners are a rectangle, not proof of a board. Verified before use, so a moved
            // board or a different screen says "board not visible" instead of publishing a FEN for
            // whatever happens to be inside the rectangle.
            val check = BoardDetector.checkBoard(image, snapped)
            if (!check.ok) return null to "board not visible: " + check.reason
            val (light, dark) = BoardDetector.cellColours(image, snapped)
            BoardDetection(snapped, check.consistency, light, dark)
        } else {
            BoardDetector.detect(image) ?: return null to "no board found"
        }
        // The detector's rectangle is only a starting guess. The grid is built from the board's own
        // lines; when they do not form an even square grid the read is refused rather than guessed.
        val aligned = if (forcedQuad != null) {
            // Hand-placed corners are a tap on a thumbnail, and the report's video shows them landing on
            // the board's white frame rather than on the squares. They are snapped to the grid the board
            // actually has and then checked, exactly as the learn path does: a forced quad used to be marked
            // "manual corners" with gridOk=true and no check at all, which let a grid a quarter cell off read
            // and publish a board that was 57/64 right (P0-1, P0-2).
            val settled = settleQuad(image, forcedQuad, strictWhenNoFit = false)
            val quad = settled.first ?: return null to settled.second
            GridAligner.AlignResult(quad, true, settled.second)
        } else {
            // The detector now resolves the grid's cell phase itself, on the flat strip outside the
            // board. Re-fitting the grid lines here threw that away: measured over 214 detected
            // frames, the aligner moved a correct quad onto a one-cell-shifted one every time
            // (phase correct 0/214). So the detector's quad is used as-is, and the aligner is only
            // consulted when the detector's own border support is weak.
            if (detection.score >= 0.45f) {
                GridAligner.AlignResult(detection.quad, true, "detector")
            } else {
                val strictFit = GridAligner.alignDetailed(image, detection.quad)
                if (strictFit.ok) strictFit else {
                    val relaxed = GridAligner.alignDetailed(image, detection.quad, strict = false)
                    if (relaxed.ok) relaxed else strictFit
                }
            }
        }
        if (!aligned.ok && requireGrid) return null to aligned.reason
        val quad = aligned.quad
        val patches = samplePatches(image, quad)
        val (lightMean, darkMean) = assignBackgrounds(patches)
        val colours = squareColours(patches)
        classifier.calibrateAccept(patches)
        val rawReadings = classifier.classifyAll(patches, lightMean, darkMean, colours)
        // The two piece colours come from the pieces on this board, not from how bright each one is
        // against its square: a grey piece set reads black otherwise.
        // With a learned bank the template itself knows the piece's colour, and overriding it with the
        // frame's ink clustering is what turned a correctly learned board into "White has 0 kings": on this
        // flat piece set the clustering inverts. The clustering is only needed when there are no learned
        // templates to say which side a piece is on.
        val readings = if (classifier.bankSize() > 0) rawReadings
        else classifier.assignPieceColours(patches, rawReadings, colours)

        // A board that shows the initial position teaches the classifier this screen's own pieces:
        // the layout is known without recognising anything, so the patches become the templates.
        // This is what makes the first frame work on an app whose artwork nobody has taught.
        if (classifier.bankSize() == 0) {
            val learned = classifier.learnFromInitialPosition(patches, readings)
            if (learned > 0) {
                // The layout on screen is the initial position, so the answer is known exactly.
                val start = Board.fromFen(Board.START_FEN)
                if (start != null) {
                    return RecognitionResult(
                        board = start,
                        quad = quad,
                        readings = classifier.classifyAll(patches, lightMean, darkMean, colours),
                        rotation = 0,
                        confidence = 0.99f,
                        squaresNeedingReview = emptyList(),
                        detectionScore = detection.score,
                        lightMean = lightMean,
                        darkMean = darkMean,
                        legal = true,
                        legalProblems = emptyList(),
                    ) to "learned $learned templates from the initial position"
                }
            }
        }

        val rotations = forcedRotation?.let { listOf(it) } ?: listOf(0, 1, 2, 3)
        var bestRotation = 0
        var bestScore = -Float.MAX_VALUE
        var bestBoard = Board.EMPTY
        var bestLegal = false
        var bestProblems = emptyList<String>()

        for (rotation in rotations) {
            val board = buildBoard(readings, rotation)
            val validation = PositionValidator.validate(board)
            val confidence = meanConfidence(readings)
            val kings = board.count(com.chessvision.ai.core.chess.PieceType.KING, Color.WHITE) +
                board.count(com.chessvision.ai.core.chess.PieceType.KING, Color.BLACK)
            var score = confidence
            if (validation.isLegal) score += 1.2f
            score += kings * 0.35f
            score -= validation.problems.size * 0.30f
            // Orientation is decided by chess, not by pixel confidence: a pawn on the first or last
            // rank, or a side with no king, means the board is being read upside down or sideways.
            score -= backRankPawns(board) * 0.9f
            if (rotation == 0) score += 0.08f
            if (previous != null) {
                val similarity = placementSimilarity(previous, board)
                score += similarity * 0.8f
            }
            if (score > bestScore) {
                bestScore = score
                bestRotation = rotation
                bestBoard = board
                bestLegal = validation.isLegal
                bestProblems = validation.problems
            }
        }

        // A board nobody can play is not a reading, it is a guess dressed as one. If no rotation
        // produced a position that could exist on a chessboard, the caller gets nothing and a reason
        // instead of a FEN: a wrong FEN is worse than no FEN, because it looks like an answer.
        // The squares the classifier could not name or was unsure about, known before the legality gate so a
        // refused board can still point at them.
        val unsureSquares = readings
            .filter { it.occupied && (it.type == null || it.needsReview) }
            .map { squareFor(it.square, bestRotation) }
            .distinct()
            .sorted()
        if (!bestLegal) {
            unsureOut?.addAll(unsureSquares)
            // A refused board is still the measurement that matters when tuning the classifier: the
            // refusal reason alone does not say which squares were wrong. Printed only on request.
            if (System.getProperty("cv.debugBoard") != null) {
                println("DBG board ${bestBoard.placementFen()} problems=${bestProblems.joinToString("; ")}")
            }
            return null to "not a readable position: ${bestProblems.firstOrNull() ?: "illegal"}"
        }
        // Continuity: a frame the reader is about to publish has to be reachable from the position it
        // already showed by one legal move. Without this a single misread square (a rook read as a
        // queen) is published as a new position; with it, the previous position stands and the frame is
        // reported as unexplained instead.
        // Continuity, in the order that keeps real moves intact:
        //  1. a board reachable from the previous position by one legal move is published as it is;
        //  2. otherwise the cells the reader was not sure about inherit the previous position's pieces,
        //     and the repaired board is checked again;
        //  3. if that still is not reachable the read is published and flagged as unconfirmed. Refusing
        //     was measured on the user's 163-frame match: it turned 93 readable frames into 3, because one
        //     wrong square makes a position unreachable and the previous position then stays stale for
        //     every frame after it. The report asks for an unexplained board to be flagged (R-6), not
        //     dropped.
        var continued = bestBoard
        var continuityOk = true
        if (previous != null) {
            fun reachable(board: Board): Boolean =
                board.placementFen() == previous.placementFen() ||
                    MoveGen.legalMoves(previous).any {
                        MoveGen.applyMove(previous, it).placementFen() == board.placementFen()
                    }
            // Repair only a board that cannot exist. Two frames two seconds apart can contain several
            // moves, so "not reachable in one move" is normal, not a defect: repairing on that overwrote
            // correct cells with the previous position (measured: the last frame of the user's match read
            // 57/64 in the chain and 64/64 on its own).
            // Flag, never repair, a legal board that is not one move from the previous position: frames are
            // seconds apart and can contain several moves, so this is information for the caller, not a
            // defect to fix. Repairing on it overwrote correct cells (measured: the last frame read 57/64 in
            // the chain and 64/64 on its own).
            if (bestLegal && !reachable(bestBoard)) continuityOk = false
            if (!bestLegal) {
                var repaired = bestBoard
                for (reading in readings) {
                    if (reading.confidence >= 0.90f) continue
                    val square = squareFor(reading.square, bestRotation)
                    val before = previous.pieceAt(square)
                    if (repaired.pieceAt(square) == before) continue
                    repaired = repaired.withPiece(square, before)
                }
                if (reachable(repaired)) {
                    continued = repaired
                } else {
                    continuityOk = false
                }
            }
        }
        val withTurn = continued.copy(sideToMove = PositionValidator.inferSideToMove(continued))
        // A square the classifier could not name is dropped from the board by buildBoard (a Board has no
        // "unknown" piece), so it must at least be reported: silently dropping it turned an unreadable
        // piece into an empty square and the app then said "White has 0 kings" with no hint why (P0-5).
        val unnamed = readings.filter { it.occupied && it.type == null }.map { squareFor(it.square, bestRotation) }
        val review = (readings.filter { it.occupied && it.needsReview }.map { squareFor(it.square, bestRotation) } + unnamed)
            .distinct()
        unsureOut?.addAll(unsureSquares)
        return RecognitionResult(
            board = withTurn,
            quad = quad,
            readings = readings,
            rotation = bestRotation,
            confidence = meanConfidence(readings),
            squaresNeedingReview = review.sorted(),
            detectionScore = detection.score,
            lightMean = lightMean,
            darkMean = darkMean,
            legal = bestLegal,
            legalProblems = bestProblems,
            gridOk = aligned.ok,
            gridReason = aligned.reason,
            gridConfirmed = aligned.reason != UNCONFIRMED_GRID,
            gridGapCv = aligned.gapCv,
            gridSquareness = aligned.squareness,
        ) to if (continuityOk) aligned.reason
             else "unconfirmed: not one legal move from the previous position"
    }

    private fun backRankPawns(board: Board): Int {
        var count = 0
        for (square in 0..63) {
            val piece = board.pieceAt(square) ?: continue
            if (piece.type != com.chessvision.ai.core.chess.PieceType.PAWN) continue
            val rank = Squares.rank(square)
            if (rank == 0 || rank == 7) count++
        }
        return count
    }

    fun buildBoard(readings: List<SquareReading>, rotation: Int): Board {
        val squares = MutableList<Piece?>(Squares.COUNT) { null }
        for (reading in readings) {
            if (!reading.occupied) continue
            val type = reading.type ?: continue
            val color = reading.color ?: continue
            squares[squareFor(reading.square, rotation)] = Piece(type, color)
        }
        return Board(squares)
    }

    fun meanConfidence(readings: List<SquareReading>): Float {
        if (readings.isEmpty()) return 0f
        var total = 0f
        for (r in readings) total += if (r.occupied) r.confidence else 1f
        return total / readings.size
    }

    private fun placementSimilarity(a: Board, b: Board): Float {
        var same = 0
        for (i in 0..63) if (a.squares[i] == b.squares[i]) same++
        return same / 64f
    }

    /**
     * Learns one template per occupied square from a board the user has confirmed, so later
     * captures of the same theme classify exactly instead of by shape heuristics.
     */
    fun learnTemplates(
        image: LumaImage,
        quad: BoardQuad,
        board: Board,
        rotation: Int,
        classifier: PieceClassifier,
        bank: TemplateBank,
    ): Pair<Int, Float> {
        // Same snap and same patch size as the read path, or the templates learned here will not match the
        // patches the reader samples.
        val snapped = if (Tuning.float("cv.snapCorners", 2f) <= 0f) quad else QuadSnapper.snapPhase(image, quad).quad
        val patches = samplePatches(image, snapped)
        // Learn every confirmed square, then read the same frame back under small shifts and scales.
        // Catches: a broken square mapping, snap or patch size (measured: a mismatched patch grid scored
        // 0.774 and could not read its own frame). Cannot catch: a wrong label, because a patch always
        // matches the template learned from itself (measured: a board with a8 confirmed as a knight still
        // scored 1.000). The gate is a consistency check, and the message to the user says so.
        var learned = 0
        for (patch in patches) {
            val square = squareFor(patch.square, rotation)
            val piece = board.pieceAt(square) ?: continue
            bank.learn(piece.type, piece.color, classifier.patchVector(patch), patch.cellSizePx)
            learned++
        }
        var agree = 0
        var total = 0
        for (patch in patches) {
            val square = squareFor(patch.square, rotation)
            val piece = board.pieceAt(square) ?: continue
            total++
            var matched = false
            for (dx in floatArrayOf(-1f, 0f, 1f)) {
                for (dy in floatArrayOf(-1f, 0f, 1f)) {
                    for (scale in floatArrayOf(1.0f, 0.97f, 1.03f)) {
                        val m = bank.classifyAny(classifier.patchVectorAt(patch, dx, dy, scale), patch.cellSizePx) ?: continue
                        if (m.first == piece.type && m.second == piece.color && m.third >= 0.55f) { matched = true; break }
                    }
                    if (matched) break
                }
                if (matched) break
            }
            if (matched) agree++
        }
        return learned to (if (total > 0) agree.toFloat() / total else 0f)
    }
}
