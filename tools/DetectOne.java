import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

public class DetectOne {
    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        for (String path : args) {
            BufferedImage img = ImageIO.read(new File(path));
            int w = img.getWidth(), h = img.getHeight();
            LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0,0,w,h,null,0,w), w, h);
            var det = BoardDetector.INSTANCE.detect(luma);
            System.out.println(path + " " + w + "x" + h + " -> " + (det == null ? "no board"
                : ("quad " + det.getQuad().getX0() + "," + det.getQuad().getY0() + " side " + det.getQuad().getSideEstimate() + " score " + det.getScore())));
            PieceClassifier c = new PieceClassifier(new TemplateBank());
            var r = BoardReader.INSTANCE.read(luma, c, null, det == null ? null : det.getQuad(), null, false);
            System.out.println("   read " + (r == null ? "null" : r.getBoard().getFen() + " legal=" + r.getLegal() + " bank=" + c.bankSize()));
        }
    }
}
