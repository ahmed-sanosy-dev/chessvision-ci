import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.vision.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Measures the shipping recognition pipeline over a labelled corpus.
 *
 * Reads manifest.tsv (file, fen, set, theme, cell), runs BoardReader exactly as the APK does, and
 * prints per-image results plus per-set / per-theme / per-size aggregates. This is the fast
 * iteration loop; the instrumented emulator tests are the real-device gate.
 *
 * Usage: CorpusEval <corpus-dir> [max-images]
 */
public class CorpusEval {

    record Row(String file, String fen, String set, String theme, int cell) {}

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        int max = args.length > 1 ? Integer.parseInt(args[1]) : Integer.MAX_VALUE;
        List<Row> rows = new ArrayList<>();
        for (String line : Files.readAllLines(dir.resolve("manifest.tsv"))) {
            if (line.isBlank()) continue;
            String[] p = line.split("\t");
            rows.add(new Row(p[0], p[1], p[2], p[3], Integer.parseInt(p[4])));
        }
        if (rows.size() > max) rows = rows.subList(0, max);
        SyntheticTemplates.INSTANCE.load(Files.readAllBytes(Path.of("app/src/main/assets/synthetic_templates.bin")));
        System.out.println("synthetic templates: " + SyntheticTemplates.INSTANCE.getBank().getSize());

        Map<String, int[]> bySet = new LinkedHashMap<>();
        Map<String, int[]> byTheme = new LinkedHashMap<>();
        Map<String, int[]> byCell = new LinkedHashMap<>();
        int detected = 0, frames = 0, framesGood = 0, totalCorrect = 0, illegal = 0;
        int sizeOkCount = 0, phaseOkCount = 0, phaseErrors = 0;
        double sumDx = 0, sumDy = 0;
        long totalMs = 0;

        for (Row row : rows) {
            File f = dir.resolve(row.file()).toFile();
            if (!f.exists()) continue;
            LumaImage image = load(f);
            PieceClassifier classifier = new PieceClassifier(new TemplateBank());
            long t0 = System.currentTimeMillis();
            boolean requireGrid = !(args.length > 2 && args[2].equals("nogrid"));
            boolean oracle = args.length > 2 && args[2].equals("oracle");
            int[] truthBox = oracle ? nonWhiteBox(image) : null;
            com.chessvision.ai.core.vision.BoardQuad forced = null;
            if (oracle) {
                float side = ((truthBox[2] - truthBox[0]) + (truthBox[3] - truthBox[1])) / 2f;
                forced = com.chessvision.ai.core.vision.BoardQuad.Companion.square(truthBox[0], truthBox[1], side);
            }
            kotlin.Pair<RecognitionResult, String> outcome =
                BoardReader.INSTANCE.readOutcome(image, classifier, null, forced, null, requireGrid);
            RecognitionResult r = outcome.getFirst();
            String reason = outcome.getSecond();
            long ms = System.currentTimeMillis() - t0;
            totalMs += ms;
            frames++;
            if (r == null) {
                System.out.println("MISS  " + row.file() + "  [" + reason + "] (" + ms + " ms)");
                bump(bySet, row.set(), false, 0);
                bump(byTheme, row.theme(), false, 0);
                bump(byCell, String.valueOf(row.cell()), false, 0);
                continue;
            }
            detected++;
            Board expected = Board.Companion.fromFen(row.fen());
            int correct = 0;
            for (int i = 0; i < 64; i++) {
                Piece got = r.getBoard().getSquares().get(i);
                Piece want = expected.getSquares().get(i);
                if (Objects.equals(got, want)) correct++;
            }
            totalCorrect += correct;
            if (correct >= 60) framesGood++;
            if (!r.getLegal()) illegal++;
            bump(bySet, row.set(), true, correct);
            bump(byTheme, row.theme(), true, correct);
            bump(byCell, String.valueOf(row.cell()), true, correct);
            int[] bb = nonWhiteBox(image);
            double trueSide = (bb[2] - bb[0] + bb[3] - bb[1]) / 2.0;
            double gotSide = r.getQuad().getSideEstimate();
            boolean sizeOk = Math.abs(gotSide - trueSide) / trueSide < 0.05;
            if (sizeOk) sizeOkCount++;
            double dx = r.getQuad().getX0() - bb[0];
            double dy = r.getQuad().getY0() - bb[1];
            if (sizeOk) {
                phaseErrors++;
                if (Math.abs(dx) < trueSide / 32 && Math.abs(dy) < trueSide / 32) phaseOkCount++;
                sumDx += dx; sumDy += dy;
            }
            if (frames <= 8) {
                com.chessvision.ai.core.vision.BoardDetection det = BoardDetector.INSTANCE.detect(image);
                System.out.printf("   detectQuad=%s%n   finalQuad=%s trueBox=[%d,%d,%d,%d] sizeOk=%s dx=%.1f dy=%.1f%n",
                    det == null ? "null" : det.getQuad().toString(), r.getQuad(), bb[0], bb[1], bb[2], bb[3], sizeOk, dx, dy);
            }
            System.out.printf("%-45s %2d/64 correct  %2d wrong  rot=%d %4d ms  %s%n",
                row.file(), correct, 64 - correct, r.getRotation(), ms, r.getLegal() ? "" : "ILLEGAL");
            if (args.length > 3 && args[3].equals("detail") && frames <= 12) {
                StringBuilder sb = new StringBuilder("   ");
                for (int i = 0; i < 64; i++) {
                    Piece got = r.getBoard().getSquares().get(i);
                    Piece want = expected.getSquares().get(i);
                    if (!Objects.equals(got, want)) {
                        sb.append(String.format("%d:%s>%s ", i,
                            want == null ? "." : want.getColor().name().charAt(0) + "" + want.getType().name().charAt(0),
                            got == null ? "." : got.getColor().name().charAt(0) + "" + got.getType().name().charAt(0)));
                    }
                }
                System.out.println(sb);
            }
        }

        System.out.println();
        System.out.println("=== SUMMARY over " + frames + " images ===");
        System.out.printf("board detected : %d/%d (%.1f%%)%n", detected, frames, 100.0 * detected / frames);
        System.out.printf("mean correct   : %.1f/64   (mean wrong %.1f)%n",
            (double) totalCorrect / frames, 64.0 - (double) totalCorrect / frames);
        System.out.printf("frames >=60/64 : %d/%d%n", framesGood, frames);
        System.out.printf("illegal FENs   : %d/%d%n", illegal, detected);
        System.out.printf("mean time      : %d ms/image%n", totalMs / Math.max(1, frames));
        System.out.printf("SIZE correct   : %d/%d detected (%.1f%%)%n", sizeOkCount, detected, 100.0 * sizeOkCount / Math.max(1, detected));
        System.out.printf("PHASE correct  : %d/%d size-ok frames (%.1f%%)   mean dx=%.1f dy=%.1f%n",
            phaseOkCount, phaseErrors, 100.0 * phaseOkCount / Math.max(1, phaseErrors),
            sumDx / Math.max(1, phaseErrors), sumDy / Math.max(1, phaseErrors));
        report("by set", bySet);
        report("by theme", byTheme);
        report("by cell px", byCell);
    }

    static void bump(Map<String, int[]> map, String key, boolean detected, int correct) {
        int[] v = map.computeIfAbsent(key, k -> new int[3]);
        v[0]++;
        if (detected) v[1]++;
        v[2] += correct;
    }

    static void report(String title, Map<String, int[]> map) {
        System.out.println("--- " + title + " ---");
        for (Map.Entry<String, int[]> e : map.entrySet()) {
            int[] v = e.getValue();
            System.out.printf("  %-10s n=%3d detected=%3d meanCorrect=%.1f%n",
                e.getKey(), v[0], v[1], (double) v[2] / Math.max(1, v[0]));
        }
    }

    /** Bounding box of everything that is not the white page background. */
    static int[] nonWhiteBox(LumaImage img) {
        int minX = img.getWidth(), minY = img.getHeight(), maxX = 0, maxY = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (img.at(x, y) < 240) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }
        return new int[]{minX, minY, maxX, maxY};
    }

    static LumaImage load(File f) throws Exception {
        BufferedImage img = ImageIO.read(f);
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        return LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
    }
}
