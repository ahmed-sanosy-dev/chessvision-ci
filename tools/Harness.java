import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.chess.Squares;
import com.chessvision.ai.core.vision.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the recognition pipeline over real screenshots on the desktop JVM and reports, per image,
 * the FEN produced next to the expected FEN plus the number of wrong squares. Also writes a debug
 * picture showing the detected board and every square's reading.
 *
 * The classes it calls are the exact classes that ship in the APK.
 */
public class Harness {

    static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    static final String ENDGAME = "4k3/1pp3p1/p7/1r6/5r2/2KB4/PPP5/4q3 w - - 0 1";

    record Shot(String name, String path, String expected) {}

    public static void main(String[] args) throws Exception {
        List<Shot> shots = List.of(
            new Shot("start-fullscreen", "/downloads/image-dc7258c9.jpg", START),
            new Shot("start-pip-window", "/downloads/image-88f05da8.jpg", START),
            new Shot("endgame-highlights", "/downloads/image-bf359cea.jpg", ENDGAME)
        );

        TemplateBank bank = new TemplateBank();
        System.out.println("=========== COLD READ (no templates) ===========");
        for (Shot shot : shots) readOne(shot, bank, true);

        System.out.println();
        System.out.println("=========== CALIBRATED (templates learned from the start-position screenshot) ===========");
        Shot calibration = shots.get(0);
        LumaImage calImage = load(calibration.path());
        BoardDetection det = BoardDetector.INSTANCE.detect(calImage);
        System.out.println("calibration detection: " + det);
        if (det != null) {
            BoardQuad calQuad = GridAligner.INSTANCE.align(calImage, det.getQuad());
            int learned = BoardReader.INSTANCE.learnTemplates(
                calImage, calQuad, Board.Companion.fromFen(START), 0,
                new PieceClassifier(bank), bank);
            System.out.println("learned " + learned + " templates, bank=" + bank.counts());
        }
        for (Shot shot : shots) readOne(shot, bank, false);
    }

    static void readOne(Shot shot, TemplateBank bank, boolean cold) throws Exception {
        LumaImage image = load(shot.path());
        PieceClassifier classifier = new PieceClassifier(bank);
        long t0 = System.currentTimeMillis();
        RecognitionResult result = BoardReader.INSTANCE.read(image, classifier, null, null, null, true);
        long elapsed = System.currentTimeMillis() - t0;
        if (result == null) {
            System.out.println("---- " + shot.name() + " NO BOARD DETECTED (" + elapsed + " ms)");
            return;
        }
        Board expected = Board.Companion.fromFen(shot.expected());
        List<String> diff = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            Piece got = result.getBoard().getSquares().get(i);
            Piece want = expected.getSquares().get(i);
            if (!java.util.Objects.equals(got, want)) {
                diff.add(Squares.INSTANCE.name(i) + " want=" + glyph(want) + " got=" + glyph(got));
            }
        }
        System.out.println("---- " + shot.name() + " (" + image.getWidth() + "x" + image.getHeight() + ") " + (cold ? "[cold]" : "[calibrated]"));
        System.out.println("quad=" + result.getQuad() + " rotation=" + result.getRotation()
            + " score=" + String.format("%.2f", result.getDetectionScore())
            + " confidence=" + String.format("%.2f", result.getConfidence()) + " " + elapsed + " ms");
        System.out.println("FEN got      : " + result.getBoard().getFen());
        System.out.println("FEN expected : " + shot.expected());
        // Break the errors into the three kinds that matter to a user of the app.
        int wrongType = 0, invented = 0, missed = 0, wrongColour = 0;
        for (int i = 0; i < 64; i++) {
            Piece g = result.getBoard().getSquares().get(i);
            Piece w = expected.getSquares().get(i);
            if (java.util.Objects.equals(g, w)) continue;
            if (g == null) missed++;                                   // piece present, read as empty
            else if (w == null) invented++;                             // empty square, invented a piece
            else if (g.getType() != w.getType()) wrongType++;           // present, wrong kind
            else wrongColour++;                                         // present, right kind, wrong side
        }
        System.out.println("wrong squares: " + diff.size() + "/64   correct: " + (64 - diff.size()) + "/64");
        System.out.println("  breakdown -> wrongType=" + wrongType + "  inventedOnEmpty=" + invented
            + "  missedPiece=" + missed + "  wrongColour=" + wrongColour);
        if (!diff.isEmpty()) System.out.println("  " + String.join("\n  ", diff));
        System.out.println("legal=" + result.getLegal() + " problems=" + result.getLegalProblems()
            + " needsReview=" + result.getSquaresNeedingReview().size());
        writeDebug(shot.name(), image, result.getQuad(), result.getBoard(), expected, cold);
    }

    static String glyph(Piece p) { return p == null ? "." : String.valueOf(p.getFenChar()); }

    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        return LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
    }

    static void writeDebug(String name, LumaImage image, BoardQuad quad, Board got, Board expected, boolean cold) throws Exception {
        BufferedImage base = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int v = image.getData()[y * image.getWidth() + x] & 0xFF;
                base.setRGB(x, y, (0xFF << 24) | (v << 16) | (v << 8) | v);
            }
        }
        Graphics2D g = base.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x3DDC97));
        g.setStroke(new BasicStroke(3f));
        g.drawPolygon(
            new int[]{(int) quad.getX0(), (int) quad.getX1(), (int) quad.getX2(), (int) quad.getX3()},
            new int[]{(int) quad.getY0(), (int) quad.getY1(), (int) quad.getY2(), (int) quad.getY3()}, 4);
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
        float cell = quad.getSideEstimate() / 8f;
        for (int square = 0; square < 64; square++) {
            int file = Squares.INSTANCE.file(square);
            int rank = Squares.INSTANCE.rank(square);
            int col = file;
            int row = 7 - rank;
            float cx = quad.getX0() + (col + 0.5f) * cell;
            float cy = quad.getY0() + (row + 0.5f) * cell;
            boolean ok = java.util.Objects.equals(got.getSquares().get(square), expected.getSquares().get(square));
            g.setColor(ok ? new Color(0x3DDC97) : new Color(0xFF5C5C));
            g.drawString(glyph(got.getSquares().get(square)), (int) (cx - 5), (int) (cy + 5));
            if (!ok) {
                g.setStroke(new BasicStroke(2f));
                g.drawRect((int) (cx - cell / 2), (int) (cy - cell / 2), (int) cell, (int) cell);
            }
        }
        File out = new File("/downloads/debug-" + (cold ? "cold" : "calibrated") + "-" + name + ".png");
        ImageIO.write(base, "png", out);
        System.out.println("debug image: " + out.getPath());
    }
}
