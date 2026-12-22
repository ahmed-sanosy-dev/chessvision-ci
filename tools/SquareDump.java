import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Every square's reading for one frame, after teaching on another: what was read, how sure, and why. */
public class SquareDump {
    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }
    public static void main(String[] a) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        if (a.length > 2) BoardReader.INSTANCE.readOutcome(load(a[0]), classifier, null, null, null, false, null);
        LumaImage frame = load(a.length > 2 ? a[1] : a[0]);
        var outcome = BoardReader.INSTANCE.readOutcome(frame, classifier, null, null, null, false, null);
        RecognitionResult result = (RecognitionResult) outcome.getFirst();
        if (result == null) { System.out.println("refused: " + outcome.getSecond()); return; }
        System.out.println("bank=" + classifier.bankSize() + " legal=" + result.getLegal() + " review=" + result.getSquaresNeedingReview().size());
        for (SquareReading r : result.getReadings()) {

            String name = com.chessvision.ai.core.chess.Squares.INSTANCE.name(r.getSquare());
            boolean review = result.getSquaresNeedingReview().contains(r.getSquare());
            if (r.getOccupied() && !review && r.getConfidence() > 0.85f) continue;
            System.out.printf("%-3s occupied=%s %s %s conf=%.2f ink=%.3f%s%n", name, r.getOccupied(),
                r.getColor() == null ? "-" : r.getColor().name(),
                r.getType() == null ? "-" : r.getType().name(),
                r.getConfidence(), r.getInkRatio(), review ? "  NEEDS REVIEW" : "");
        }
    }
}
