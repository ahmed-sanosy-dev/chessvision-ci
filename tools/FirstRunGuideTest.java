import com.chessvision.ai.core.guide.FirstRunGuide;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The first-run instruction, asserted instead of photographed.
 *
 * The Arabic numbered steps on the Live tab cannot be photographed while the CI account's Actions are blocked
 * (the emulator jobs do not start at all), so the two things that can go wrong are tested directly:
 *   1. the rule that decides when the guide is on screen, and
 *   2. that every step exists, in both languages, in order, with the right script.
 * The words themselves are read from the resource files the app ships.
 */
public class FirstRunGuideTest {

    static int failures = 0;

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static final Pattern STRING = Pattern.compile(
            "<string\\s+name=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);

    static Map<String, String> read(Path p) throws Exception {
        String xml = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = STRING.matcher(xml);
        while (m.find()) out.put(m.group(1), m.group(2).trim());
        return out;
    }

    static boolean hasArabic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0600 && c <= 0x06FF) return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        // 1. The rule: on screen with capture off, gone once capture runs.
        check(FirstRunGuide.STEP_COUNT == 6, "the guide has six numbered steps");
        check(FirstRunGuide.INSTANCE.shouldShow(false), "capture off: the guide is shown");
        check(!FirstRunGuide.INSTANCE.shouldShow(true), "capture running: the guide is not shown");

        // 2. The words, from the files the APK is built from.
        Path en = Path.of("app/src/main/res/values/strings_ui.xml");
        Path ar = Path.of("app/src/main/res/values-ar/strings_ui.xml");
        Map<String, String> e = read(en);
        Map<String, String> a = read(ar);

        for (int step = 1; step <= FirstRunGuide.STEP_COUNT; step++) {
            String key = "first_run_step_" + step;
            check(e.containsKey(key) && !e.get(key).isEmpty(), "en has " + key);
            check(a.containsKey(key) && !a.get(key).isEmpty(), "ar has " + key);
            check(a.containsKey(key) && hasArabic(a.get(key)), "ar " + key + " is in Arabic script");
            check(e.containsKey(key) && !hasArabic(e.get(key)), "en " + key + " is not Arabic");
        }
        check(a.containsKey("first_run_title") && hasArabic(a.get("first_run_title")), "ar title is in Arabic script");
        check(a.containsKey("first_run_note") && hasArabic(a.get("first_run_note")), "ar note is in Arabic script");
        check(a.containsKey("first_run_teach_warning") && hasArabic(a.get("first_run_teach_warning")), "ar teach warning is in Arabic script");
        check(e.containsKey("first_run_teach_warning"), "en has the teach warning");
        check(e.containsKey("first_run_title") && e.containsKey("first_run_note"), "en has title and note");

        // 3. The order the reader sees: 1 install, 2 teach, 3 open the game, 4 start capture.
        String s2 = a.getOrDefault("first_run_step_2", "");
        String s3 = a.getOrDefault("first_run_step_3", "");
        String s4 = a.getOrDefault("first_run_step_4", "");
        String s5 = a.getOrDefault("first_run_step_5", "");
        // The teach card only exists while capture runs, so capture has to come first: a list that asks for
        // teaching first asks for a button that is not on the screen (the defect this order fixes).
        check(s2.contains("التقاط"), "step 2 starts capture");
        check(s3.contains("الشطرنج"), "step 3 opens the chess app");
        check(s4.contains("علّم من وضع البداية"), "step 4 is the teaching step");
        check(s5.contains("الأركان"), "step 5 is the manual corner calibration");
        check(a.getOrDefault("first_run_step_6", "").contains("تحليل"), "step 6 is where the analysis shows up");
        check(a.getOrDefault("first_run_teach_warning", "").contains("وضع البداية"), "the card warns to teach at the start position");
        check(a.getOrDefault("first_run_step_1", "").contains("ثبّت"), "step 1 is the install step");

        // 4. The two resource files name the same keys (a missing translation would fall back to English
        //    silently in an Arabic screen, which reads as a bug in the app).
        Set<String> onlyEn = new LinkedHashSet<>(e.keySet());
        onlyEn.removeAll(a.keySet());
        Set<String> onlyAr = new LinkedHashSet<>(a.keySet());
        onlyAr.removeAll(e.keySet());
        System.out.println("INFO keys only in en: " + onlyEn);
        System.out.println("INFO keys only in ar: " + onlyAr);
        check(onlyEn.isEmpty() && onlyAr.isEmpty(), "en and ar string files declare the same keys");

        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
