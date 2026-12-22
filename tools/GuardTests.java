import com.chessvision.ai.core.capture.FrameProcessor;
import com.chessvision.ai.core.capture.VisionState;
import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Color;
import com.chessvision.ai.core.chess.Move;
import com.chessvision.ai.core.chess.MoveGen;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.chess.PieceType;
import com.chessvision.ai.core.guard.ChangeTracker;
import com.chessvision.ai.core.guard.ReviewGuard;
import com.chessvision.ai.core.vision.MoveInference;
import com.chessvision.ai.core.vision.TemplateBank;
import kotlin.jvm.functions.Function0;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Drives the shipping guard logic (FrameProcessor.processBoard -> ChangeTracker -> ReviewGuard)
 * with plain boards, no screen needed.
 *
 * Cases:
 *  A  guard switched OFF, five moves at game pace  -> suggestions must keep coming
 *  B  guard switched ON,  three moves at game pace -> guard must suspend suggestions
 *  C  guard ON, seven squares misread for one frame and reverted, five times -> no suspension
 *  D  guard ON, a wrong reading that persists      -> shown, but never counted as a move
 *  E  guard ON, moves 30s apart (real review)      -> no suspension
 *  P  the pre-fix logic, copied from tools/prefix/FrameProcessor.kt.before, same inputs -> fails
 */
public class GuardTests {

    static int failures = 0;

    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + name + "  " + detail);
        if (!ok) failures++;
    }

    /** Start position and four follow-up positions, each one legal move apart. */
    static List<Board> moveChain(int count) {
        List<Board> chain = new ArrayList<>();
        Board b = Board.Companion.startPosition();
        chain.add(b);
        for (int i = 0; i < count; i++) {
            List<Move> moves = MoveGen.INSTANCE.legalMoves(b, b.getSideToMove());
            Move m = moves.get((i * 7) % moves.size());
            b = MoveGen.INSTANCE.applyMove(b, m);
            chain.add(b);
        }
        return chain;
    }

    static Board withNoise(Board base) {
        Board noisy = base;
        Piece whitePawn = new Piece(PieceType.PAWN, Color.WHITE);
        int[] squares = {16, 17, 18, 19, 20, 21, 22};
        for (int sq : squares) {
            if (noisy.pieceAt(sq) == null) noisy = noisy.withPiece(sq, whitePawn);
        }
        return noisy;
    }

    static FrameProcessor processor(VisionState vs, ReviewGuard guard, boolean enabled) {
        return new FrameProcessor(
            new TemplateBank(Collections.emptyList()),
            vs,
            guard,
            null,
            (Function0<Boolean>) () -> enabled,
            null
        );
    }

    public static void main(String[] args) {
        List<Board> chain = moveChain(4);

        // ---- A: switch off, five moves at game pace --------------------------------
        {
            VisionState vs = new VisionState();
            ReviewGuard guard = new ReviewGuard();
            FrameProcessor fp = processor(vs, guard, false);
            long t = 0;
            for (Board b : chain) {
                fp.processBoard(b, t); t += 1000;
                fp.processBoard(b, t); t += 1000;
            }
            check("A guard OFF, 5 fast moves -> no suspension",
                !guard.state().getSuspended() && guard.state().getSuggestionsAllowed(),
                "suspended=" + guard.state().getSuspended() + " pace=" + guard.state().getRecentPaceMs());
        }

        // ---- B: switch on, three moves at game pace --------------------------------
        {
            VisionState vs = new VisionState();
            ReviewGuard guard = new ReviewGuard();
            FrameProcessor fp = processor(vs, guard, true);
            long t = 0;
            boolean suspendedAfterTwo = false;
            fp.processBoard(chain.get(0), t); t += 1000;
            for (int i = 1; i <= 2; i++) {
                fp.processBoard(chain.get(i), t); t += 1000;
                fp.processBoard(chain.get(i), t); t += 1000;
            }
            suspendedAfterTwo = guard.state().getSuspended();
            for (int i = 3; i <= 3; i++) {
                fp.processBoard(chain.get(i), t); t += 1000;
                fp.processBoard(chain.get(i), t); t += 1000;
            }
            check("B guard ON, 3 fast moves -> suspended",
                !suspendedAfterTwo && guard.state().getSuspended(),
                "after2=" + suspendedAfterTwo + " after3=" + guard.state().getSuspended()
                    + " reason=\"" + guard.state().getReason() + "\"");
        }

        // ---- C: seven wrong squares, one frame, reverted, five times --------------
        {
            VisionState vs = new VisionState();
            ReviewGuard guard = new ReviewGuard();
            FrameProcessor fp = processor(vs, guard, true);
            Board clean = chain.get(0);
            Board noisy = withNoise(clean);
            long t = 0;
            fp.processBoard(clean, t); t += 1000;
            boolean anySettled = false;
            for (int i = 0; i < 5; i++) {
                ChangeTracker.Outcome o = fp.processBoard(noisy, t); t += 1000;
                anySettled |= o.getSettledChange();
                fp.processBoard(clean, t); t += 1000;
            }
            check("C guard ON, 7-square flicker x5 -> no suspension",
                !guard.state().getSuspended() && !anySettled,
                "suspended=" + guard.state().getSuspended() + " countedChange=" + anySettled
                    + " pace=" + guard.state().getRecentPaceMs());
        }

        // ---- D: a wrong reading that persists -------------------------------------
        {
            VisionState vs = new VisionState();
            ReviewGuard guard = new ReviewGuard();
            FrameProcessor fp = processor(vs, guard, true);
            Board clean = chain.get(0);
            Board noisy = withNoise(clean);
            long t = 0;
            fp.processBoard(clean, t); t += 1000;
            ChangeTracker.Outcome o1 = fp.processBoard(noisy, t); t += 1000;
            ChangeTracker.Outcome o2 = fp.processBoard(noisy, t); t += 1000;
            fp.processBoard(noisy, t); t += 1000;
            check("D persistent wrong reading -> shown, not counted",
                !o1.getSettledChange() && !o2.getSettledChange()
                    && MoveInference.INSTANCE.placementEquals(o2.getBoard(), noisy)
                    && !guard.state().getSuspended(),
                "boardShown=" + MoveInference.INSTANCE.placementEquals(o2.getBoard(), noisy)
                    + " counted=" + o2.getSettledChange() + " suspended=" + guard.state().getSuspended());
        }

        // ---- E: real review pace, 30s apart ---------------------------------------
        {
            VisionState vs = new VisionState();
            ReviewGuard guard = new ReviewGuard();
            FrameProcessor fp = processor(vs, guard, true);
            long t = 0;
            for (Board b : chain) {
                fp.processBoard(b, t); t += 1000;
                fp.processBoard(b, t); t += 29000;
            }
            check("E guard ON, moves 30s apart -> no suspension",
                !guard.state().getSuspended(), "suspended=" + guard.state().getSuspended());
        }

        // ---- P: the pre-fix logic, verbatim from tools/prefix/FrameProcessor.kt.before
        {
            ReviewGuard guard = new ReviewGuard();
            Board previous = null;
            long t = 0;
            for (Board b : chain) {
                previous = oldFrame(guard, previous, b, t); t += 1000;
                previous = oldFrame(guard, previous, b, t); t += 1000;
            }
            check("P PRE-FIX, switch OFF, 5 fast moves -> guard still trips (defect reproduced)",
                guard.state().getSuspended(),
                "suspended=" + guard.state().getSuspended() + " reason=\"" + guard.state().getReason() + "\"");

            ReviewGuard guard2 = new ReviewGuard();
            Board clean = chain.get(0);
            Board noisy = withNoise(clean);
            Board prev = null;
            t = 0;
            prev = oldFrame(guard2, prev, clean, t); t += 1000;
            for (int i = 0; i < 5; i++) {
                prev = oldFrame(guard2, prev, noisy, t); t += 1000;
                prev = oldFrame(guard2, prev, clean, t); t += 1000;
            }
            check("P PRE-FIX, 7-square flicker x5 -> guard trips (defect reproduced)",
                guard2.state().getSuspended(),
                "suspended=" + guard2.state().getSuspended() + " reason=\"" + guard2.state().getReason() + "\"");
        }

        // ---- F: the home-screen sentence exists in Arabic and still describes the switch ---------------
        // The sentence now comes from values-ar through GuardCopy, so it is checked where it lives: both bodies
        // must exist, differ, and say the right thing about the guard. (It used to be an English literal, which
        // is exactly what an Arabic-first screen must not show.)
        {
            String ar = "";
            try {
                ar = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/res/values-ar/strings_ui.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException error) {
                check("F home-screen guard sentence is Arabic, differs per switch, and the shipped default reads as OFF",
                    false, "could not read strings_ui.xml: " + error);
            }
            java.util.regex.Matcher onM = java.util.regex.Pattern
                .compile("<string name=\"guard_on_body\">([^<]*)</string>").matcher(ar);
            java.util.regex.Matcher offM = java.util.regex.Pattern
                .compile("<string name=\"guard_off_body\">([^<]*)</string>").matcher(ar);
            boolean found = onM.find() && offM.find();
            String on = found ? onM.group(1) : "";
            String off = found ? offM.group(1) : "";
            boolean ok = found
                && !on.equals(off)
                && on.matches(".*[\\u0600-\\u06FF].*")
                && off.matches(".*[\\u0600-\\u06FF].*")
                && !on.matches(".*[A-Za-z]{4,}.*")
                && !off.matches(".*[A-Za-z]{4,}.*")
                && new com.chessvision.ai.data.AppSettings().getLiveGuardEnabled() == false;
            check("F home-screen guard sentence is Arabic, differs per switch, and the shipped default reads as OFF",
                ok, "on=\"" + on + "\" | off=\"" + off + "\"");
        }

        System.out.println(failures == 0 ? "ALL SHIPPING CASES PASSED" : (failures + " CASE(S) FAILED"));
        if (failures != 0) System.exit(1);
    }

    /** The pre-fix frame block: any difference counts as a move, the setting was never read. */
    static Board oldFrame(ReviewGuard guard, Board previous, Board observed, long now) {
        if (previous != null) {
            int changed = MoveInference.INSTANCE.changedSquares(previous, observed);
            if (changed > 0) guard.onBoardChanged(now);
        }
        return observed;
    }
}
