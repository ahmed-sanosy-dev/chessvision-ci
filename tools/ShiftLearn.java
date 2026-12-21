import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * P0-3: does the learn path notice that the grid it learned on is wrong?
 *
 * The bank is taught from a quad shifted by a fraction of a cell, with the same board confirmed. Learning
 * and the read-back check both use that shifted grid, so the check can pass while the templates are wrong.
 * Then the frame is read with the correct quad: that number is what a user gets after such a save.
 */
public class ShiftLearn {

    public static void main(String[] args) throws Exception {
        String fen = "rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR";
        BufferedImage img = ImageIO.read(new File("/downloads/v2_100-29234384.png"));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        Board truth = Board.Companion.fromFen(fen + " w - - 0 1");
        float side = 574f;
        float cell = side / 8f;
        float[] fractions = {0f, 0.25f, 0.5f};
        for (float fraction : fractions) {
            float shift = cell * fraction;
            BoardQuad shifted = BoardQuad.Companion.square(1f + shift, 382f + shift, side);
            TemplateBank bank = new TemplateBank();
            PieceClassifier classifier = new PieceClassifier(bank);
            var learned = BoardReader.INSTANCE.learnFromConfirmed(luma, classifier, shifted, truth);
            // The check the save path uses: read the frame back on the grid it was taught on.
            var own = BoardReader.INSTANCE.readOutcome(luma, classifier, null, shifted, null, false, null).getFirst();
            int ownCorrect = 0;
            if (own != null) {
                for (int i = 0; i < 64; i++) {
                    if (java.util.Objects.equals(own.getBoard().getSquares().get(i), truth.getSquares().get(i))) ownCorrect++;
                }
            }
            // What the user gets afterwards, on the correct grid.
            BoardQuad correct = BoardQuad.Companion.square(1f, 382f, side);
            var after = BoardReader.INSTANCE.readOutcome(luma, classifier, null, correct, null, false, null).getFirst();
            int afterCorrect = 0;
            if (after != null) {
                for (int i = 0; i < 64; i++) {
                    if (java.util.Objects.equals(after.getBoard().getSquares().get(i), truth.getSquares().get(i))) afterCorrect++;
                }
            }
            String grid = own == null ? "no read" : "gridOk=" + own.getGridOk() + " reason=" + own.getGridReason();
            System.out.printf(
                "grid shifted %.0f%% of a cell (%.0f px): learned=%d agreement=%.3f  read-back on that grid=%d/64 [%s]  read after on the correct grid=%d/64%n",
                fraction * 100f, shift, learned.getFirst(), learned.getSecond(), ownCorrect, grid, afterCorrect);
        }
    }
}
