import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Reads a real chess app's screenshot through the detector's own quad, the way RealAppReadTest does. */
public class ReadDetected {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        var detection = BoardDetector.INSTANCE.detect(luma);
        if (detection == null) { System.out.println("no detection"); return; }
        var quad = detection.getQuad();
        System.out.printf("detected quad %.1f,%.1f side %.1f score %.2f%n",
            quad.getX0(), quad.getY0(), quad.getSideEstimate(), detection.getScore());
        var outcome = BoardReader.INSTANCE.readOutcome(luma, new PieceClassifier(new TemplateBank()), null, quad, null, false, null);
        var result = outcome.getFirst();
        if (result == null) { System.out.println("no read: " + outcome.getSecond()); return; }
        System.out.println("fen " + result.getBoard().getFen());
        System.out.println("legal " + result.getLegal() + " gridOk " + result.getGridOk() + " reason " + result.getGridReason());
    }
}
