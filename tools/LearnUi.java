import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Board;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Measures the path the UI buttons take: BoardReader.learnTemplates -> (learned, agreement).
 * Usage: LearnUi <png> <quad> <confirmed-fen>
 */
public class LearnUi {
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
        LumaImage img = load(args[0]);
        BoardQuad q = quad(args[1]);
        Board confirmed = Board.Companion.fromFen(args[2]);
        TemplateBank bank = new TemplateBank();
        PieceClassifier classifier = new PieceClassifier(bank);
        var out = BoardReader.INSTANCE.learnTemplates(img, q, confirmed, 0, classifier, bank);
        System.out.println(new File(args[0]).getName() + " learned=" + out.getFirst()
            + " agreement=" + String.format("%.3f", out.getSecond()) + " bank=" + bank.counts());
        // read the same frame back with the bank that was just built
        var r = BoardReader.INSTANCE.readOutcome(img, classifier, confirmed, q, null, false, null).getFirst();
        System.out.println("  reread -> " + (r == null ? "null" : r.getBoard().getFen()) + " legal=" + (r != null && r.getLegal()));
    }
}
