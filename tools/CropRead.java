import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Crops a frame exactly to the detected board (no margin) and reads the crop, as a fullscreen board would. */
public class CropRead {
    public static void main(String[] args) throws Exception {
        BufferedImage img = ImageIO.read(new File(args[0]));
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        LumaImage luma = LumaImage.Companion.fromArgb(px, w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        var detection = BoardDetector.INSTANCE.detect(luma);
        if (detection == null) { System.out.println("no detection"); return; }
        var quad = detection.getQuad();
        System.out.printf("full frame %dx%d quad %.1f,%.1f side %.1f%n", w, h, quad.getX0(), quad.getY0(), quad.getSideEstimate());
        int x0 = (int)Math.round(quad.getX0()), y0 = (int)Math.round(quad.getY0());
        int side = (int)Math.round(quad.getSideEstimate());
        if (x0 < 0) { side += x0; x0 = 0; }
        if (y0 < 0) { side += y0; y0 = 0; }
        if (x0 + side > w) side = w - x0;
        if (y0 + side > h) side = h - y0;
        BufferedImage crop = img.getSubimage(x0, y0, side, side);
        ImageIO.write(crop, "png", new File(args[1]));
        int[] cpx = crop.getRGB(0, 0, side, side, null, 0, side);
        LumaImage cl = LumaImage.Companion.fromArgb(cpx, side, side);
        var d2 = BoardDetector.INSTANCE.detect(cl);
        System.out.println("crop detect " + (d2 == null ? "NO DETECTION" : String.format("%.1f,%.1f side %.1f", d2.getQuad().getX0(), d2.getQuad().getY0(), d2.getQuad().getSideEstimate())));
        var outcome = BoardReader.INSTANCE.readOutcome(cl, new PieceClassifier(new TemplateBank()), null, d2 == null ? quad : d2.getQuad(), null, false, null);
        var result = outcome.getFirst();
        if (result == null) { System.out.println("crop read: none, reason " + outcome.getSecond()); return; }
        String fen = result.getBoard().getFen();
        System.out.println("crop fen " + fen + " legal " + result.getLegal());
        String start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR";
        String[] a = fen.split(" ")[0].split("/"), b = start.split("/");
        int wrong = 0;
        for (int i = 0; i < 8; i++) if (!a[i].equals(b[i])) wrong++;
        System.out.println((8 - wrong) + " correct of 8 ranks; differs from start on " + wrong + " ranks");
    }
}
