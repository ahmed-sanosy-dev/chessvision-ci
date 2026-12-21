import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Board;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Learns from a confirmed board (a FEN the user vouches for), verifies the templates, then reads a series.
 *
 * Usage: LearnConfirmed <learn.png> <quad> <confirmed-fen> [<png> <quad> ...]
 */
public class LearnConfirmed {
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
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        Board confirmed = Board.Companion.fromFen(args[2]);
        var learned = BoardReader.INSTANCE.learnFromConfirmed(load(args[0]), classifier, quad(args[1]), confirmed);
        System.out.println("learned " + learned.getFirst() + " pieces, verification agreement "
            + String.format("%.3f", learned.getSecond()) + ", bank " + classifier.bankSize());
        Board previous = confirmed;
        for (int i = 3; i + 1 < args.length; i += 2) {
            var out = BoardReader.INSTANCE.readOutcome(load(args[i]), classifier, previous, quad(args[i + 1]), null, false, null);
            RecognitionResult r = out.getFirst();
            System.out.println(new File(args[i]).getName() + " -> " + (r == null ? "null" : r.getBoard().getFen())
                + "  legal=" + (r != null && r.getLegal()) + "  (" + out.getSecond() + ")");
            if (r != null) previous = r.getBoard();
        }
    }
}
