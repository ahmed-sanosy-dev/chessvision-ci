import com.chessvision.ai.core.capture.SetupGuide;
import java.nio.file.Files;

public class SetupGuideTest {
    public static void main(String[] args) throws Exception {
        var guide = SetupGuide.INSTANCE;
        int step = 0;
        for (int i = 0; i < 4; i++) {
            if (!guide.canRun(step, i, true) || guide.canRun(step, i, false)) throw new AssertionError("prerequisite");
            if (i < 3 && (guide.canRun(step, i+1, true) || guide.advance(step, i+1) != step)) throw new AssertionError("future step unlocked");
            step = guide.advance(step, i);
            var checkpoint = Files.createTempFile("setup-test", ".checkpoint");
            Files.writeString(checkpoint, Integer.toString(step));
            int restored = Integer.parseInt(Files.readString(checkpoint));
            Files.delete(checkpoint);
            if (restored != i+1 || (restored < 4 && !guide.canRun(restored, restored, true))) throw new AssertionError("resume checkpoint");
        }
        if (guide.canRun(4, 3, true) || guide.canRun(5, 0, true)) throw new AssertionError("finished or skipped");
        System.out.println("PASS sequential unlocks, prerequisites, checkpoint round-trip and finish/skip (JVM model; not Android preferences)");
    }
}
