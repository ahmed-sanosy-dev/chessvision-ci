import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

public class QuadDump {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        BoardDetection det = BoardDetector.INSTANCE.detect(luma);
        if (det == null) { System.out.println("no board"); return; }
        BoardQuad q = det.getQuad();
        System.out.println("corners " + q.getX0() + "," + q.getY0() + " " + q.getX1() + "," + q.getY1() + " "
            + q.getX2() + "," + q.getY2() + " " + q.getX3() + "," + q.getY3() + " score " + det.getScore());
    }
}
