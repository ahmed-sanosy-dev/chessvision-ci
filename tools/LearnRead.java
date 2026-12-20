import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Learns this screen's pieces from a start-position frame with known corners, then reads other frames
 * of the same screen with their own corners.
 *
 * Usage: LearnRead <learn.png> <x> <y> <side> <read.png> <x> <y> <side> [<read2.png> ...]
 */
public class LearnRead {
    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        BoardQuad learnQuad = BoardQuad.Companion.square(Float.parseFloat(args[1]), Float.parseFloat(args[2]), Float.parseFloat(args[3]));
        var learn = BoardReader.INSTANCE.readOutcome(load(args[0]), classifier, null, learnQuad, null, false);
        RecognitionResult first = learn.getFirst();
        System.out.println("learn: " + (first == null ? "null" : first.getBoard().getFen())
            + "  bank=" + classifier.bankSize() + "  (" + learn.getSecond() + ")");
        for (int i = 4; i + 3 < args.length; i += 4) {
            BoardQuad q = BoardQuad.Companion.square(Float.parseFloat(args[i + 1]), Float.parseFloat(args[i + 2]), Float.parseFloat(args[i + 3]));
            var out = BoardReader.INSTANCE.readOutcome(load(args[i]), classifier, null, q, null, false);
            RecognitionResult r = out.getFirst();
            System.out.println(new File(args[i]).getName() + " -> " + (r == null ? "null" : r.getBoard().getFen())
                + "  legal=" + (r != null && r.getLegal()) + "  bank=" + classifier.bankSize() + "  (" + out.getSecond() + ")");
        }
    }
}
