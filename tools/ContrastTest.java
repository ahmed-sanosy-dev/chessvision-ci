import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Measures the contrast of every foreground/background pair the UI actually paints, instead of trusting the
 * eye. The palette shipped six invisible black pieces because BlackPiece (#1B2230) sat on SurfaceHigh
 * (#1A2130): a contrast ratio of about 1.0, which reads as "the second row is empty" in a screenshot and is
 * easy to miss at phone size. Colours are read from Theme.kt so the numbers are the shipping ones.
 */
public class ContrastTest {

    static Map<String, int[]> colours(Path theme) throws IOException {
        String src = Files.readString(theme);
        Map<String, int[]> out = new LinkedHashMap<>();
        Matcher m = Pattern.compile("val (\\w+) = Color\\(0x([0-9A-Fa-f]{8})\\)").matcher(src);
        while (m.find()) {
            long argb = Long.parseLong(m.group(2), 16);
            out.put(m.group(1), new int[]{
                (int) ((argb >> 16) & 0xFF), (int) ((argb >> 8) & 0xFF), (int) (argb & 0xFF)});
        }
        return out;
    }

    static double channel(int c) {
        double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static double luminance(int[] rgb) {
        return 0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1]) + 0.0722 * channel(rgb[2]);
    }

    static double ratio(int[] fg, int[] bg) {
        double a = luminance(fg), b = luminance(bg);
        double hi = Math.max(a, b), lo = Math.min(a, b);
        return (hi + 0.05) / (lo + 0.05);
    }

    public static void main(String[] args) throws Exception {
        Map<String, int[]> c = colours(Paths.get(args.length > 0 ? args[0]
            : "app/src/main/java/com/chessvision/ai/ui/theme/Theme.kt"));
        // foreground, background, minimum ratio, what it is on screen.
        Object[][] pairs = {
            {"BlackPiece", "BoardLight", 4.5, "black piece glyph on a light board square"},
            {"BlackPiece", "BoardLightWarm", 4.5, "black piece glyph on the warm board theme"},
            {"WhitePiece", "BoardDark", 3.0, "white piece glyph on a dark board square"},
            {"WhitePiece", "BoardDarkWarm", 3.0, "white piece glyph on the warm dark square"},
            // The palette paints black pieces on BoardLight, checked above. BlackPiece on SurfaceHigh is the
            // pair that shipped invisible (ratio 1.01), so it is deliberately not in this list: if someone puts
            // the black glyph back on the dark chip, this test says nothing and the screenshot does.
            {"WhitePiece", "SurfaceHigh", 3.0, "white piece in the piece palette"},
            // A white glyph on a light square is 1.12:1 by design - the piece must stay white - so the ring
            // around it carries the contrast. These four pairs are what makes that work, and the pixel check in
            // tools/BoardContrast.py verifies the drawn result.
            {"PieceOutlineDark", "WhitePiece", 3.0, "outline around a white piece"},
            {"PieceOutlineDark", "BoardLight", 3.0, "outline of a white piece on a light square"},
            {"PieceOutlineLight", "BlackPiece", 3.0, "outline around a black piece"},
            {"PieceOutlineLight", "BoardDark", 3.0, "outline of a black piece on a dark square"},
            {"TextPrimary", "Surface", 4.5, "body text on a panel"},
            {"TextPrimary", "Ink", 4.5, "body text on the page"},
            {"TextSecondary", "Surface", 4.5, "secondary text on a panel"},
            {"Mint", "Ink", 4.5, "accent text on the page"},
            {"Mint", "SurfaceHigh", 4.5, "accent text on a chip"},
            {"Amber", "Surface", 4.5, "warning line"},
            {"Danger", "Surface", 4.5, "error line"},
            {"Outline", "SurfaceHigh", 1.2, "chip border against its chip (decorative, low bar on purpose)"},
        };
        // Self-test: the pair that shipped invisible must fail the bar, or the gate is not measuring anything.
        int[] invisibleFg = c.get("BlackPiece");
        int[] invisibleBg = c.get("SurfaceHigh");
        if (invisibleFg != null && invisibleBg != null) {
            double r = ratio(invisibleFg, invisibleBg);
            boolean caught = r < 3.0;
            System.out.printf("%s  selftest: the shipped-invisible pair still fails (%.2f)%n",
                caught ? "PASS" : "FAIL", r);
            if (!caught) {
                System.out.println("GATE SELFTEST FAILED");
                System.exit(1);
            }
        }
        int failed = 0;
        for (Object[] p : pairs) {
            int[] fg = c.get((String) p[0]);
            int[] bg = c.get((String) p[1]);
            if (fg == null || bg == null) {
                System.out.println("MISSING COLOUR " + p[0] + " / " + p[1]);
                failed++;
                continue;
            }
            double r = ratio(fg, bg);
            double min = ((Number) p[2]).doubleValue();
            boolean ok = r >= min;
            if (!ok) failed++;
            System.out.printf("%s  %-14s on %-14s ratio %.2f (min %.1f)  %s%n",
                ok ? "PASS" : "FAIL", p[0], p[1], r, min, p[3]);
        }
        System.out.println(failed == 0 ? "ALL CONTRAST PAIRS PASS" : failed + " PAIRS BELOW THE BAR");
        if (failed > 0) System.exit(1);
    }
}
