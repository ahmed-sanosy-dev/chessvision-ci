import com.chessvision.ai.core.engine.UciEngine;
import com.chessvision.ai.core.engine.EngineListener;
import com.chessvision.ai.core.engine.EngineScore;
import java.util.*;

/**
 * DoD-4, the stale move: a search is started, cancelled, and a second one started. The first search's
 * bestmove must never reach the app as the position's move.
 *
 * Runs the shipping UciEngine against a fake engine (tools/fake_engine.py) whose first search answers
 * slowly with a2a3 and whose later searches answer quickly with e2e4.
 */
public class StaleMoveTest {

    static final List<String> moves = Collections.synchronizedList(new ArrayList<>());
    static final List<String> lines = Collections.synchronizedList(new ArrayList<>());
    static final List<String> sent = Collections.synchronizedList(new ArrayList<>());
    static volatile String error = null;

    public static void main(String[] args) throws Exception {
        UciEngine engine = new UciEngine(
            List.of("python3", "/tmp/fake/fake_engine.py"),
            null, 1, 16,
            new EngineListener() {
                public void onInfo(int depth, EngineScore score, List<String> pv, long nodes, long nps, long timeMs) {}
                public void onBestMove(String moveUci) { moves.add(String.valueOf(moveUci)); }
                public void onEngineLine(String line) { lines.add(line); }
                public void onError(String message) { error = message; }
            },
            line -> { sent.add(line); return kotlin.Unit.INSTANCE; }
        );
        if (!engine.start(5000)) {
            System.out.println("FAIL start: " + error);
            return;
        }
        boolean control = args.length > 0 && args[0].equals("control");
        engine.analyze("fen-one", 3000L, 20);
        Thread.sleep(250);
        if (control) {
            // One search and nothing else: its move has to arrive, which is what proves this harness can see
            // an engine bestmove at all. (A second search would queue it and swallow it even without a cancel,
            // so that is not the control.)
            Thread.sleep(1800);
            System.out.println("bestmoves delivered: " + moves);
            boolean seen = moves.contains("a2a3");
            System.out.println(seen
                ? "CONTROL OK a single search's bestmove a2a3 was delivered, so this harness sees engine moves"
                : "CONTROL BROKEN no bestmove arrived; the harness proves nothing");
            engine.stop();
            System.exit(seen ? 0 : 1);
        }
        engine.stopAnalysis();
        engine.analyze("fen-two", 3000L, 20);
        Thread.sleep(2200);

        boolean secondGoSent = sent.stream().anyMatch(s -> s.contains("fen-two"));
        boolean firstGoSent = sent.stream().anyMatch(s -> s.contains("fen-one"));
        System.out.println("sent go for search 1: " + firstGoSent + ", search 2: " + secondGoSent);
        System.out.println("bestmoves delivered: " + moves);
        boolean stale = moves.contains("a2a3");
        boolean fresh = moves.contains("e2e4");
        boolean pass = firstGoSent && secondGoSent && fresh && !stale && moves.size() == 1;
        System.out.println(pass
            ? "PASS the cancelled search's move never reached the app; only the second search's move did"
            : "FAIL stale=" + stale + " fresh=" + fresh + " delivered=" + moves);
        engine.stop();
        System.exit(pass ? 0 : 1);
    }
}
