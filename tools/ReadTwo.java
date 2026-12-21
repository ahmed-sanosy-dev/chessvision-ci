import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

public class ReadTwo {
    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceModel.INSTANCE.load(new FileInputStream("app/src/main/assets/piece_model.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        for (String path : args) {
            BufferedImage img = ImageIO.read(new File(path));
            int w = img.getWidth(), h = img.getHeight();
            LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0,0,w,h,null,0,w), w, h);
            var det = BoardDetector.INSTANCE.detect(luma);
            var out = BoardReader.INSTANCE.readOutcome(luma, classifier, null, det == null ? null : det.getQuad(), null, false, null);
            RecognitionResult r = out.getFirst();
            System.out.println(new File(path).getName() + " -> " + (r == null ? "null" : r.getBoard().getFen())
                + "  legal=" + (r != null && r.getLegal()) + "  bank=" + classifier.bankSize() + "  (" + out.getSecond() + ")");
        }
    }
}
