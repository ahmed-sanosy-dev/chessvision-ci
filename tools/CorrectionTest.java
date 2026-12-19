import com.chessvision.ai.core.chess.*;
import com.chessvision.ai.core.vision.BoardReader;

/** A tap-to-correct must change the FEN and leave a position the analyser will accept. */
public class CorrectionTest {
    static int failures = 0;
    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + name + "  " + detail);
        if (!ok) failures++;
    }
    public static void main(String[] a) {
        // a real misread: the black king on e8 was not seen
        Board read = Board.Companion.fromFen("rnbq1bnr/pppp1ppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2");
        check("read position is not legal before correction",
            !PositionValidator.INSTANCE.validate(read).isLegal(),
            "problems=" + PositionValidator.INSTANCE.validate(read).getProblems());
        // the user taps e8 and puts the black king back
        Board corrected = read.withPiece(Squares.INSTANCE.of("e8"), new Piece(PieceType.KING, Color.BLACK));
        check("one correction changes the FEN",
            !corrected.getFen().equals(read.getFen()),
            "before=" + read.getFen() + " after=" + corrected.getFen());
        check("corrected position is legal, so analysis may run",
            PositionValidator.INSTANCE.validate(corrected).isLegal(),
            "problems=" + PositionValidator.INSTANCE.validate(corrected).getProblems());
        System.out.println(failures == 0 ? "ALL CORRECTION CASES PASSED" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
