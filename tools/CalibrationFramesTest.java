import com.chessvision.ai.core.capture.CalibrationFrames;
import kotlin.Unit;

public class CalibrationFramesTest {
    static int failures;
    static void expect(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }
    public static void main(String[] args) {
        boolean legacy = args.length > 0;
        var frames = new CalibrationFrames<String>();
        frames.setForeground(false, 100L);
        long accepted = frames.beginFrame(600L);
        frames.commit(accepted, "external chessboard", () -> Unit.INSTANCE);
        frames.commit(accepted, null, () -> Unit.INSTANCE);
        expect("external frame without a board does not replace the saved board", "external chessboard".equals(frames.latestBoard()));
        long processing = frames.beginFrame(800L);
        frames.setForeground(true, 850L);
        boolean[] published = {false};
        boolean committed = frames.commit(processing, "ChessVision UI", () -> { published[0] = true; return Unit.INSTANCE; });
        String shown = legacy ? "ChessVision UI" : frames.latestBoard(); // previous FrameProcessor assigned lastLuma unconditionally
        expect("Corners on foreground uses external board, not ChessVision UI", "external chessboard".equals(shown));
        expect("in-flight result cannot publish across onStart", !committed && !published[0]);
        expect("foreground screen is not read", frames.beginFrame(950L) == null);
        frames.setForeground(false, 1000L);
        expect("app transition frames are rejected", frames.beginFrame(1100L) == null);
        long fresh = frames.beginFrame(1450L);
        frames.commit(fresh, "next external chessboard", () -> Unit.INSTANCE);
        expect("new external board is captured after leaving the app", "next external chessboard".equals(frames.latestBoard()));
        if (failures > 0) System.exit(1);
    }
}
