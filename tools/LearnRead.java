import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Learns this screen's pieces from a start-position frame with known corners, then reads other frames.
 *
 * Usage: LearnRead <learn.png> <quad> <read.png> <quad> [<read2.png> <quad> ...]
 * A quad is either "x,y,side" or eight numbers "x0,y0,x1,y1,x2,y2,x3,y3".
 */
public class LearnRead {
    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    static BoardQuad quad(String spec) {
        String[] p = spec.split(",");
        if (p.length == 8) {
            return new BoardQuad(
                Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]),
                Float.parseFloat(p[4]), Float.parseFloat(p[5]), Float.parseFloat(p[6]), Float.parseFloat(p[7]));
        }
        return BoardQuad.Companion.square(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]));
    }

    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceModel.INSTANCE.load(new FileInputStream("app/src/main/assets/piece_model.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        var learn = BoardReader.INSTANCE.readOutcome(load(args[0]), classifier, null, quad(args[1]), null, false, null);
        RecognitionResult first = learn.getFirst();
        System.out.println("learn: " + (first == null ? "null" : first.getBoard().getFen())
            + "  bank=" + classifier.bankSize() + "  (" + learn.getSecond() + ")");
        for (int i = 2; i + 1 < args.length; i += 2) {
            var out = BoardReader.INSTANCE.readOutcome(load(args[i]), classifier, null, quad(args[i + 1]), null, false, null);
            RecognitionResult r = out.getFirst();
            System.out.println(new File(args[i]).getName() + " -> " + (r == null ? "null" : r.getBoard().getFen())
                + "  legal=" + (r != null && r.getLegal()) + "  bank=" + classifier.bankSize() + "  (" + out.getSecond() + ")");
        }
    }
}
