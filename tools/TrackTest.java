import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.guard.ChangeTracker;

/**
 * Measures ChangeTracker: does a confirmed read that no legal move explains become the reference?
 * Usage: TrackTest
 */
public class TrackTest {
    public static void main(String[] a) {
        ChangeTracker t = new ChangeTracker();
        Board start = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
        Board afterE4 = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1");
        // A board no single legal move explains: white has an extra queen on d4 out of nowhere.
        Board nonsense = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/3Q4/8/PPPPPPPP/RNBQKBNR b KQkq - 0 1");
        t.reset(start);
        System.out.println("seed           -> " + t.observe(start).getBoard().getFen());
        var o0 = t.observe(afterE4);
        System.out.println("legal e4 once  -> awaiting=" + o0.getAwaitingConfirmation());
        var o1 = t.observe(afterE4);
        System.out.println("legal e4 twice -> settled=" + o1.getSettledChange() + " move=" + (o1.getMove() == null ? "null" : o1.getMove().toString()));
        System.out.println("  reference    -> " + t.reference().getFen());
        var o2 = t.observe(nonsense);
        System.out.println("nonsense once  -> awaiting=" + o2.getAwaitingConfirmation());
        var o3 = t.observe(nonsense);
        System.out.println("nonsense twice -> unexplained=" + o3.getUnexplained() + " settled=" + o3.getSettledChange()
            + " shown=" + o3.getBoard().getFen());
        System.out.println("  reference    -> " + t.reference().getFen());
    }
}
