import com.chessvision.ai.core.capture.CleanFrameGate;
import java.util.*;

/**
 * DoD-1's contract: a frame is only read if it was captured with the drawing layer hidden.
 *
 * The gate is driven with a scripted frame source, so each rule is an assertion rather than a story about the
 * device: the layer is hidden before anything is acquired, a queued frame is thrown away, the frame that is
 * returned arrived after the hide, the layer is restored afterwards, and an empty 150 ms budget ends in a
 * defined "no frame" instead of silence.
 */
public class CleanFrameGateTest {

    static int failures = 0;

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        // 1. The layer is hidden before the first acquire, and shown again at the end.
        {
            List<String> events = new ArrayList<>();
            long[] clock = {0};
            var gate = new CleanFrameGate(
                () -> { events.add("hide"); return kotlin.Unit.INSTANCE; }, () -> { events.add("show"); return kotlin.Unit.INSTANCE; },
                () -> { events.add("discard"); return kotlin.Unit.INSTANCE; },
                () -> { events.add("take"); return true; },
                () -> clock[0], ms -> { clock[0] += ms; return kotlin.Unit.INSTANCE; }, 150L, 6L);
            var outcome = gate.acquire();
            check(outcome.getTaken(), "a frame that arrives at once is taken");
            check(events.equals(List.of("hide", "discard", "take", "show")),
                "order is hide, discard the queued frame, take, show - got " + events);
            check(!events.contains("take") || events.indexOf("hide") < events.indexOf("take"),
                "nothing is acquired before the layer is hidden");
        }
        // 2. The frame that is read is one that arrived after the hide: the queued one is dropped.
        {
            int[] discards = {0};
            int[] takes = {0};
            long[] clock = {0};
            var gate = new CleanFrameGate(
                () -> kotlin.Unit.INSTANCE, () -> kotlin.Unit.INSTANCE,
                () -> { discards[0]++; return kotlin.Unit.INSTANCE; },
                () -> { takes[0]++; return takes[0] >= 3; },   // two empty polls, then a frame
                () -> clock[0], ms -> { clock[0] += ms; return kotlin.Unit.INSTANCE; }, 150L, 6L);
            var outcome = gate.acquire();
            check(outcome.getTaken(), "the fresh frame after the queued one is taken");
            check(discards[0] == 1, "exactly one queued frame was discarded, got " + discards[0]);
            check(outcome.getPolls() >= 2, "it waited for a frame that came after the hide, polls=" + outcome.getPolls());
        }
        // 3. Nothing arrives within the budget: a defined miss, and the layer is still restored.
        {
            boolean[] hidden = {false};
            boolean[] restored = {false};
            long[] clock = {0};
            var gate = new CleanFrameGate(
                () -> { hidden[0] = true; return kotlin.Unit.INSTANCE; },
                () -> { hidden[0] = false; restored[0] = true; return kotlin.Unit.INSTANCE; },
                () -> kotlin.Unit.INSTANCE,
                () -> false,
                () -> clock[0], ms -> { clock[0] += ms; return kotlin.Unit.INSTANCE; }, 150L, 6L);
            var outcome = gate.acquire();
            check(!outcome.getTaken(), "no frame within 150 ms is reported as no frame");
            check(outcome.getWaitedMs() >= 150 && outcome.getWaitedMs() < 200,
                "the wait is bounded at the budget, waited=" + outcome.getWaitedMs() + " ms");
            check(!hidden[0] && restored[0], "the layer is restored even when no frame arrived");
        }
        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
