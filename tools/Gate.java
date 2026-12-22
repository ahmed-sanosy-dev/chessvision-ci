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

/**
 * The acceptance gate: reads every screenshot the app has to handle and prints the number of wrong
 * squares plus the grid geometry that produced it.
 *
 * Every printed number comes from this one command:
 *   java -cp <classes> Gate
 */
public class Gate {

    static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    static final String AFTER_E4E5 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
    static final String ENDGAME = "4k3/1pp3p1/p7/1r6/5r2/2KB4/PPP5/4q3 w - - 0 1";

    record Shot(String label, String path, String fen, boolean mustPass) {}

    public static void main(String[] a) throws Exception {
        List<Shot> shots = new ArrayList<>(List.of(
            new Shot("frame-576 (grey app, a captured screenshot)", "/downloads/image-809e18e1.jpg", AFTER_E4E5, true),
            new Shot("lichess start fullscreen", "/downloads/image-dc7258c9.jpg", START, true),
            new Shot("lichess start PiP window", "/downloads/image-88f05da8.jpg", START, true),
            new Shot("lichess endgame + highlights", "/downloads/image-bf359cea.jpg", ENDGAME, true),
            new Shot("video f008 (grey app)", "/downloads/frame-f008-dac43429.jpg", AFTER_E4E5, true)
        ));
        for (Shot s : shots) run(s, null);
        // gate item 3: manual corners must work when automatic detection fails
        run(new Shot("frame-576 with MANUAL CORNERS", "/downloads/image-809e18e1.jpg", AFTER_E4E5, true),
            new BoardQuad(53f, 223f, 520f, 223f, 520f, 690f, 53f, 690f));
    }

    static void run(Shot shot, BoardQuad manual) throws Exception {
        LumaImage image = load(shot.path());
        System.out.println("=== " + shot.label() + "  (" + image.getWidth() + "x" + image.getHeight() + ")");
        TemplateBank bank = new TemplateBank();
        BoardQuad forced = manual;
        if (manual == null) {
            BoardDetection det = BoardDetector.INSTANCE.detect(image);
            if (det == null) { System.out.println("  detector: NO BOARD"); return; }
            GridAligner.AlignResult al = GridAligner.INSTANCE.alignDetailed(image, det.getQuad(), true);
            System.out.printf("  detector box: x %.1f..%.1f  y %.1f..%.1f  (w=%.1f h=%.1f)%n",
                det.getQuad().getX0(), det.getQuad().getX1(), det.getQuad().getY0(), det.getQuad().getY2(),
                det.getQuad().getX1() - det.getQuad().getX0(), det.getQuad().getY2() - det.getQuad().getY0());
            System.out.printf("  grid: ok=%s reason=%s gapCv=%.4f squareness=%.4f  quad x %.1f..%.1f y %.1f..%.1f cell=%.2f%n",
                al.getOk(), al.getReason(), al.getGapCv(), al.getSquareness(),
                al.getQuad().getX0(), al.getQuad().getX1(), al.getQuad().getY0(), al.getQuad().getY2(),
                (al.getQuad().getX1() - al.getQuad().getX0()) / 8.0);
            forced = al.getQuad();
        } else {
            System.out.println("  manual corners: " + manual);
        }
        var pair = BoardReader.INSTANCE.readOutcome(image, new PieceClassifier(bank), null, forced, null, false, null);
        RecognitionResult r = pair.getFirst();
        if (r == null) { System.out.println("  read refused: " + pair.getSecond()); return; }
        Board expected = Board.Companion.fromFen(shot.fen());
        int wrong = 0, wrongType = 0, invented = 0, missed = 0, wrongColour = 0;
        for (int i = 0; i < 64; i++) {
            Piece g = r.getBoard().getSquares().get(i);
            Piece w = expected.getSquares().get(i);
            if (Objects.equals(g, w)) continue;
            wrong++;
            if (g == null) missed++;
            else if (w == null) invented++;
            else if (g.getType() != w.getType()) wrongType++;
            else wrongColour++;
        }
        System.out.println("  FEN got     : " + r.getBoard().getFen());
        System.out.println("  FEN expected: " + shot.fen());
        System.out.println("  correct " + (64 - wrong) + "/64   wrong " + wrong
            + "  (type=" + wrongType + " invented=" + invented + " missed=" + missed + " colour=" + wrongColour + ")");
        System.out.println("  legal=" + r.getLegal() + " problems=" + r.getLegalProblems()
            + " rotation=" + r.getRotation() + " confidence=" + String.format("%.2f", r.getConfidence()));
    }

    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        return LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
    }
}
