import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Why the board's own lattice cannot confirm a real chess app's quad, printed step by step. */
public class FitRealApp {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        var detection = BoardDetector.INSTANCE.detect(luma);
        var quad = detection.getQuad();
        float cell = quad.getSideEstimate() / 8f;
        System.out.printf("detector quad %.1f,%.1f side %.1f cell %.1f score %.2f%n",
            quad.getX0(), quad.getY0(), quad.getSideEstimate(), cell, detection.getScore());
        for (boolean strict : new boolean[]{false, true}) {
            var r = GridLines.INSTANCE.find(luma, quad, 0.22f, strict);
            var fit = r.getFit();
            if (fit == null) {
                System.out.println("strict=" + strict + " no fit: " + r.getReason());
            } else {
                var f = fit.getQuad();
                System.out.printf("strict=%s fit %.1f,%.1f side %.1f gapCv %.4f/%.4f squareness %.4f centre off %.1f,%.1f px (%.2f,%.2f cell)%n",
                    strict, f.getX0(), f.getY0(), f.getSideEstimate(), fit.getGapCvX(), fit.getGapCvY(),
                    fit.getSquareness(),
                    Math.abs(f.centerX() - quad.centerX()), Math.abs(f.centerY() - quad.centerY()),
                    Math.abs(f.centerX() - quad.centerX()) / cell, Math.abs(f.centerY() - quad.centerY()) / cell);
            }
        }
    }
}
