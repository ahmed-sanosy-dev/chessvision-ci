import com.chessvision.ai.core.guard.TrainingController;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Checks the actual command handler's setter and engine gate, without claiming an Android tap. */
public class TrainingGateTest {
    static int failures;
    static void check(String label, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + label);
        if (!ok) failures++;
    }
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("before")) {
            var original = new TrainingWiring();
            run(original::setTraining, original::isTraining, original::shouldAnalyze, original::reset);
        } else {
            var shipping = new TrainingController();
            run(shipping::setTraining, shipping::isTraining, shipping::shouldAnalyze, shipping::reset);
        }
        if (failures > 0) System.exit(1);
    }
    static void run(Consumer<Boolean> set, BooleanSupplier enabled, Predicate<Boolean> analyze, Runnable reset) {
        check("starts off", !enabled.getAsBoolean() && !analyze.test(true));
        set.accept(true);
        check("one enable applies and allows live training", enabled.getAsBoolean() && analyze.test(true));
        set.accept(true);
        check("duplicate enable leaves training on", enabled.getAsBoolean() && analyze.test(true));
        boolean wasEnabled = enabled.getAsBoolean();
        set.accept(false);
        check("enable then disable blocks live, not review", wasEnabled && !enabled.getAsBoolean() && !analyze.test(true) && analyze.test(false));
        set.accept(true);
        boolean enabledBeforeReset = enabled.getAsBoolean();
        reset.run();
        check("reset from ON returns to OFF", enabledBeforeReset && !enabled.getAsBoolean() && !analyze.test(true));
    }
}
