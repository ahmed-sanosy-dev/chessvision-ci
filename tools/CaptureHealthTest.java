import com.chessvision.ai.core.capture.CaptureHealth;

/**
 * The blank-capture warning, asserted instead of photographed.
 *
 * The emulator cannot be photographed in the capturing state reliably, so the rule that decides when the app
 * tells the user "the screen is not sending a picture" is tested directly: which frame means count as blank,
 * and when the warning is on.
 */
public class CaptureHealthTest {

    static int failures = 0;

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check(CaptureHealth.INSTANCE.isBlank(0f), "a frame with mean 0 is blank");
        check(CaptureHealth.INSTANCE.isBlank(5.9f), "a frame just under the threshold is blank");
        check(!CaptureHealth.INSTANCE.isBlank(6f), "a frame at the threshold is not blank");
        check(!CaptureHealth.INSTANCE.isBlank(88.2f), "the measured real frame mean 88.2 is not blank");

        check(!CaptureHealth.INSTANCE.shouldWarnBlank(false, 0), "capture off: no warning");
        check(!CaptureHealth.INSTANCE.shouldWarnBlank(false, 50), "capture off after many blank frames: no warning");
        check(!CaptureHealth.INSTANCE.shouldWarnBlank(true, 0), "capture on, no blank frames: no warning");
        check(!CaptureHealth.INSTANCE.shouldWarnBlank(true, 5), "capture on, five blank frames: no warning yet");
        check(CaptureHealth.INSTANCE.shouldWarnBlank(true, 6), "capture on, six blank frames: warning");
        check(CaptureHealth.INSTANCE.shouldWarnBlank(true, 60), "capture on, sixty blank frames: warning stays");

        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
