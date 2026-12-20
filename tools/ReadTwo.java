import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Learns from the first image, then reads the second with the learned bank. */
public class ReadTwo {
    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        for (int i = 0; i < 2; i++) {
            String path = args[i];
            BufferedImage img = ImageIO.read(new File(path));
            int w = img.getWidth(), h = img.getHeight();
            LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0,0,w,h,null,0,w), w, h);
            BoardQuad quad = BoardQuad.Companion.square(168f, 187f, 744f);
            var out = BoardReader.INSTANCE.readOutcome(luma, classifier, null, quad, null, false);
            RecognitionResult r = out.getFirst();
            System.out.println(path + " -> " + (r == null ? "null" : r.getBoard().getFen())
                + "  legal=" + (r != null && r.getLegal()) + "  bank=" + classifier.bankSize()
                + "  (" + out.getSecond() + ")");
        }
    }
}
