import com.chessvision.ai.core.engine.EngineListener;
import com.chessvision.ai.core.engine.EngineScore;
import com.chessvision.ai.core.engine.UciCommands;
import com.chessvision.ai.core.engine.UciEngine;
import com.chessvision.ai.data.AppSettings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Checks the exact lines the app puts on the engine's stdin, then runs the real UciEngine against a
 * real Stockfish binary and reports what a time budget actually buys.
 *
 * Usage: EngineTests <path-to-stockfish-binary>
 */
public class EngineTests {

    static int failures = 0;

    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + name + "  " + detail);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        // ---- 1. the shipped default settings ------------------------------------
        AppSettings d = new AppSettings();
        int expectedThreads = Math.min(Runtime.getRuntime().availableProcessors(), 4);
        check("settings: guard off by default", !d.getLiveGuardEnabled(), "liveGuardEnabled=" + d.getLiveGuardEnabled());
        check("settings: 500 ms budget, 64 MB hash, min(cores,4) threads",
            d.getAnalyzeTimeMs() == 500 && d.getEngineHashMb() == 64 && d.getEngineThreads() == expectedThreads,
            "time=" + d.getAnalyzeTimeMs() + "ms hash=" + d.getEngineHashMb() + "MB threads=" + d.getEngineThreads()
                + " (cores=" + Runtime.getRuntime().availableProcessors() + ")");

        // ---- 2. the exact command strings --------------------------------------
        check("startup lines, in order",
            UciCommands.INSTANCE.startup(4, 64).equals(List.of(
                "setoption name Threads value 4",
                "setoption name Hash value 64",
                "isready")),
            UciCommands.INSTANCE.startup(4, 64).toString());
        String search = UciCommands.INSTANCE.search(500, 22);
        check("search command is a time budget, not a fixed depth",
            search.equals("go movetime 500 depth 22") && !search.contains("go depth 16"), search);

        // ---- 3. the real engine, driven by the shipping class -------------------
        if (args.length == 0) {
            System.out.println("(no engine binary given - skipping the live run)");
        } else {
            runEngine(args[0]);
        }

        System.out.println(failures == 0 ? "ALL ENGINE CASES PASSED" : (failures + " CASE(S) FAILED"));
        if (failures != 0) System.exit(1);
    }

    static void runEngine(String binary) throws Exception {
        List<String> trace = Collections.synchronizedList(new ArrayList<>());
        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        final int[] lastDepth = {0};
        final long[] lastNodes = {0};
        final long[] lastNps = {0};
        final long[] lastTime = {0};
        final String[] lastScore = {"-"};
        final CountDownLatch[] best = {new CountDownLatch(1)};
        final long[] goAt = {0};
        final long[] bestAt = {0};

        UciEngine engine = new UciEngine(
            List.of(binary),
            null,
            4,
            64,
            new EngineListener() {
                @Override public void onInfo(int depth, EngineScore score, List<String> pv, long nodes, long nps, long timeMs) {
                    lastDepth[0] = depth;
                    lastNodes[0] = nodes;
                    lastNps[0] = nps;
                    lastTime[0] = timeMs;
                    if (score != null) {
                        lastScore[0] = score.getMateIn() != null ? ("M" + score.getMateIn())
                            : (score.getCentipawns() == null ? "-" : String.format("%+.2f", score.getCentipawns() / 100.0));
                    }
                }
                @Override public void onBestMove(String moveUci) {
                    bestAt[0] = System.currentTimeMillis();
                    best[0].countDown();
                }
                @Override public void onEngineLine(String line) { lines.add(line); }
                @Override public void onError(String message) { System.out.println("engine error: " + message); }
            },
            (String line) -> { trace.add(line); return kotlin.Unit.INSTANCE; }
        );

        boolean started = engine.start(8000L);
        check("engine handshake", started, "started=" + started);
        int iThreads = trace.indexOf("setoption name Threads value 4");
        int iHash = trace.indexOf("setoption name Hash value 64");
        int iReady = trace.indexOf("isready");
        check("Threads 4 and Hash 64 reach the engine before isready",
            iThreads >= 0 && iHash >= 0 && iReady > iThreads && iReady > iHash,
            "index threads=" + iThreads + " hash=" + iHash + " isready=" + iReady);

        String startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
        String midFen = "r1bqk2r/1pppbppp/p1n2n2/4p3/B3P3/5N2/PPPP1PPP/RNBQ1RK1 w kq - 4 6";

        measure(engine, trace, best, goAt, bestAt, startFen, 500, lastDepth, lastNodes, lastNps, lastTime, lastScore, "start position, 500 ms");
        measure(engine, trace, best, goAt, bestAt, midFen, 500, lastDepth, lastNodes, lastNps, lastTime, lastScore, "middlegame, 500 ms");
        measure(engine, trace, best, goAt, bestAt, midFen, 2000, lastDepth, lastNodes, lastNps, lastTime, lastScore, "middlegame, 2000 ms");

        System.out.println("FULL COMMAND TRACE (every line the shipping class put on the engine's stdin):");
        for (String line : trace) System.out.println("  > " + line);

        engine.stop();
    }

    static void measure(UciEngine engine, List<String> trace, CountDownLatch[] best, long[] goAt, long[] bestAt,
                        String fen, long movetime,
                        int[] depth, long[] nodes, long[] nps, long[] time, String[] score, String label) throws Exception {
        depth[0] = 0; nodes[0] = 0; nps[0] = 0; time[0] = 0; score[0] = "-";
        best[0] = new CountDownLatch(1);
        engine.stopAnalysis();
        String expected = UciCommands.INSTANCE.search(movetime, 22);
        goAt[0] = System.currentTimeMillis();
        engine.analyze(fen, movetime, 22);
        check("command sent: " + expected, trace.contains(expected), "trace tail=" + tail(trace, 2));
        boolean got = best[0].await(movetime + 20000, TimeUnit.MILLISECONDS);
        long wall = got ? (bestAt[0] - goAt[0]) : -1;
        System.out.println("MEASURED " + label + ": depth=" + depth[0] + " nodes=" + nodes[0]
            + " nps=" + nps[0] + " searchTime=" + time[0] + "ms wallToBestmove=" + wall + "ms score=" + score[0]
            + " bestmoveReceived=" + got);
        check(label + " reached a real search", depth[0] >= 8 && nodes[0] > 10000,
            "depth=" + depth[0] + " nodes=" + nodes[0]);
    }

    static String tail(List<String> trace, int n) {
        int from = Math.max(0, trace.size() - n);
        return trace.subList(from, trace.size()).toString();
    }
}
