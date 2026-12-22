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
import java.util.Objects;

/** Diagnostic only: what the shipping reader makes of Ahmed's own screenshot. */
public class ProbeAhmed {

    static final String PATH = "/downloads/image-809e18e1.jpg";
    // after 1.e4 e5, 32 pieces, e2/e7 empty
    static final String EXPECTED = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";

    public static void main(String[] a) throws Exception {
        LumaImage image = load(PATH);
        System.out.println("image " + image.getWidth() + "x" + image.getHeight());
        BoardDetection det = BoardDetector.INSTANCE.detect(image);
        System.out.println("detector: " + det);
        if (det == null) { System.out.println("NO BOARD"); return; }
        BoardQuad raw = det.getQuad();
        System.out.println("raw quad corners: (" + raw.getX0() + "," + raw.getY0() + ") ("
            + raw.getX1() + "," + raw.getY1() + ") (" + raw.getX2() + "," + raw.getY2() + ") ("
            + raw.getX3() + "," + raw.getY3() + ")  side=" + raw.getSideEstimate()
            + " score=" + det.getScore());
        System.out.println("raw quad box: w=" + (raw.getX1() - raw.getX0()) + " h=" + (raw.getY2() - raw.getY0())
            + "  cellW=" + ((raw.getX1() - raw.getX0()) / 8) + " cellH=" + ((raw.getY2() - raw.getY0()) / 8));
        BoardQuad quad = new BoardQuad(53f, 223f, 520f, 223f, 520f, 690f, 53f, 690f);
        System.out.println("aligned quad box: x " + quad.getX0() + ".." + quad.getX1()
            + "  y " + quad.getY0() + ".." + quad.getY2()
            + "  w=" + (quad.getX1() - quad.getX0()) + " h=" + (quad.getY2() - quad.getY0()));

        TemplateBank bank = new TemplateBank();
        PieceClassifier cls = new PieceClassifier(bank);
        RecognitionResult r = BoardReader.INSTANCE.read(image, cls, null, quad, null, false);
        report("COLD (no templates)", r, image, quad);
        writeDebug("/downloads/debug-ahmed-cold.png", image, quad, r.getBoard(), Board.Companion.fromFen(EXPECTED));

        int learned = BoardReader.INSTANCE.learnTemplates(image, quad, Board.Companion.fromFen(EXPECTED), r.getRotation(), cls, bank);
        System.out.println("learned templates: " + learned + " bank=" + bank.counts());
        RecognitionResult r2 = BoardReader.INSTANCE.read(image, new PieceClassifier(bank), null, quad, null, false);
        report("AFTER LEARNING THIS BOARD'S THEME", r2, image, quad);
        writeDebug("/downloads/debug-ahmed-learned.png", image, quad, r2.getBoard(), Board.Companion.fromFen(EXPECTED));
    }

    static void report(String label, RecognitionResult r, LumaImage image, BoardQuad quad) {
        Board expected = Board.Companion.fromFen(EXPECTED);
        System.out.println("---- " + label);
        System.out.println("rotation=" + r.getRotation() + " score=" + String.format("%.2f", r.getDetectionScore())
            + " confidence=" + String.format("%.2f", r.getConfidence()));
        System.out.println("FEN got      : " + r.getBoard().getFen());
        System.out.println("FEN expected : " + EXPECTED);
        int wrong = 0, wrongType = 0, invented = 0, missed = 0, wrongColour = 0;
        List<String> diff = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            Piece g = r.getBoard().getSquares().get(i);
            Piece w = expected.getSquares().get(i);
            if (Objects.equals(g, w)) continue;
            wrong++;
            diff.add(Squares.INSTANCE.name(i) + " want=" + (w == null ? "." : w.getFenChar()) + " got=" + (g == null ? "." : g.getFenChar()));
            if (g == null) missed++;
            else if (w == null) invented++;
            else if (g.getType() != w.getType()) wrongType++;
            else wrongColour++;
        }
        System.out.println("wrong squares: " + wrong + "/64   correct: " + (64 - wrong) + "/64");
        System.out.println("  wrongType=" + wrongType + " inventedOnEmpty=" + invented
            + " missedPiece=" + missed + " wrongColour=" + wrongColour);
        System.out.println("  " + String.join("  ", diff));
        System.out.println("legal=" + r.getLegal() + " problems=" + r.getLegalProblems()
            + " needsReview=" + r.getSquaresNeedingReview().size());
    }

    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        return LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
    }

    static void writeDebug(String out, LumaImage image, BoardQuad quad, Board got, Board expected) throws Exception {
        BufferedImage base = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) {
                int v = image.getData()[y * image.getWidth() + x] & 0xFF;
                base.setRGB(x, y, (0xFF << 24) | (v << 16) | (v << 8) | v);
            }
        Graphics2D g = base.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x3DDC97));
        g.setStroke(new BasicStroke(3f));
        g.drawPolygon(new int[]{Math.round(quad.getX0()), Math.round(quad.getX1()), Math.round(quad.getX2()), Math.round(quad.getX3())},
                      new int[]{Math.round(quad.getY0()), Math.round(quad.getY1()), Math.round(quad.getY2()), Math.round(quad.getY3())}, 4);
        g.setStroke(new BasicStroke(1.4f));
        g.setColor(new Color(0xFF6B6B));
        float sideX = (quad.getX1() - quad.getX0()) / 8f, sideY = (quad.getY2() - quad.getY0()) / 8f;
        for (int i = 1; i < 8; i++) {
            g.drawLine(Math.round(quad.getX0() + i * sideX), Math.round(quad.getY0()), Math.round(quad.getX0() + i * sideX), Math.round(quad.getY2()));
            g.drawLine(Math.round(quad.getX0()), Math.round(quad.getY0() + i * sideY), Math.round(quad.getX1()), Math.round(quad.getY0() + i * sideY));
        }
        ImageIO.write(base, "png", new File(out));
        System.out.println("debug: " + out);
    }
}
