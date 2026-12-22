import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** What the shipping detector says about an image, with no other machinery in the way. */
public class DetectProbe {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        long t0 = System.nanoTime();
        var detection = BoardDetector.INSTANCE.detect(luma);
        long detectMs = (System.nanoTime() - t0) / 1_000_000;
        if (detection == null) {
            System.out.println("NO DETECTION for " + a[0] + " (" + w + "x" + h + ")");
            return;
        }
        System.out.println("detected: " + detection);
        var classifier = new PieceClassifier(new TemplateBank());
        var outcome = BoardReader.INSTANCE.readOutcome(luma, classifier, null, null, null, false, null);
        System.out.println("read reason: " + outcome.getSecond());
        RecognitionResult result = (RecognitionResult) outcome.getFirst();
        System.out.println("read FEN   : " + (result == null ? "(refused)" : result.getBoard().placementFen()));
        if (result != null) System.out.println("legal=" + result.getLegal() + " confidence=" + result.getConfidence() + " rotation=" + result.getRotation());
        System.out.println("detect took " + detectMs + " ms");
    }
}
