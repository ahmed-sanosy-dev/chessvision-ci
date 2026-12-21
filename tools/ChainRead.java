import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Board;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Reads frames in order, each with the previous position as context.
 *
 * Usage: ChainRead <png> <quad> [<png> <quad> ...]  (quad = x,y,side or eight corners)
 */
public class ChainRead {
    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    static BoardQuad quad(String spec) {
        String[] p = spec.split(",");
        if (p.length == 8) {
            return new BoardQuad(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]),
                Float.parseFloat(p[4]), Float.parseFloat(p[5]), Float.parseFloat(p[6]), Float.parseFloat(p[7]));
        }
        return BoardQuad.Companion.square(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]));
    }

    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceModel.INSTANCE.load(new FileInputStream("app/src/main/assets/piece_model.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        Board previous = null;
        int start = 0;
        // --learn <png> <quad>: learn this screen's pieces from a start-position frame first.
        if (args.length > 2 && args[0].equals("--learn")) {
            LumaImage luma = load(args[1]);
            var out = BoardReader.INSTANCE.readOutcome(luma, classifier, null, quad(args[2]), null, false, null);
            System.out.println("learn: " + (out.getFirst() == null ? "null" : out.getFirst().getBoard().getFen())
                + "  bank=" + classifier.bankSize() + "  (" + out.getSecond() + ")");
            start = 3;
        }
        boolean continuity = true;
        if (args.length > start && args[start].equals("--nocont")) { continuity = false; start += 1; }
        if (args.length > 1 && args[0].equals("--prev")) {
            previous = Board.Companion.fromFen(args[1]);
            start = 2;
        }
        for (int i = start; i + 1 < args.length; i += 2) {
            LumaImage luma = load(args[i]);
            BoardQuad q;
            if (args[i + 1].equals("auto")) {
                BoardDetection det = BoardDetector.INSTANCE.detect(luma);
                if (det == null) { System.out.println(new File(args[i]).getName() + " -> no board detected"); continue; }
                q = det.getQuad();
            } else {
                q = quad(args[i + 1]);
            }
            var out = BoardReader.INSTANCE.readOutcome(luma, classifier, continuity ? previous : null, q, null, false, null);
            RecognitionResult r = out.getFirst();
            System.out.println(new File(args[i]).getName() + " -> " + (r == null ? "null" : r.getBoard().getFen())
                + "  legal=" + (r != null && r.getLegal()) + "  (" + out.getSecond() + ")");
            if (r != null) previous = r.getBoard();
        }
    }
}
