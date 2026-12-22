import com.chessvision.ai.core.capture.CaptureHealth;
import com.chessvision.ai.core.capture.FrameStats;
import com.chessvision.ai.core.vision.LumaImage;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** A black frame must be reported as black, and a real frame must never be. */
public class FrameStatsTest {
    static int failures = 0;
    static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + name + "  " + detail);
        if (!ok) failures++;
    }
    public static void main(String[] a) throws Exception {
        // A: an all-zero frame, exactly what a refused MediaProjection hands over.
        int w = 576, h = 1280;
        int[] zeros = new int[w * h];
        FrameStats black = CaptureHealth.INSTANCE.statsOf(w, h, zeros, null);
        check("A an all-zero frame is black", black.isBlack(),
            "mean=" + black.getMeanLuma() + " max=" + black.getMaxLuma() + " colours=" + black.getUniqueColours());
        check("A an all-zero frame reports one colour", black.getUniqueColours() == 1, "colours=" + black.getUniqueColours());
        check("A an all-zero frame reports mean 0", black.getMeanLuma() == 0f, "mean=" + black.getMeanLuma());

        // B: a real frame from Ahmed's phone must not be called black.
        BufferedImage img = ImageIO.read(new File("/downloads/image-1c997e87.jpg"));
        int iw = img.getWidth(), ih = img.getHeight();
        int[] rgb = img.getRGB(0, 0, iw, ih, null, 0, iw);
        int[] luma = new int[iw * ih];
        for (int i = 0; i < rgb.length; i++) {
            int p = rgb[i];
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
            luma[i] = (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
        }
        FrameStats real = CaptureHealth.INSTANCE.statsOf(iw, ih, luma, rgb);
        check("B a real phone frame is not black", !real.isBlack(),
            "mean=" + Math.round(real.getMeanLuma()) + " max=" + real.getMaxLuma() + " colours=" + real.getUniqueColours());
        check("B a real phone frame has many colours", real.getUniqueColours() > 50, "colours=" + real.getUniqueColours());

        // C: the two states must not collapse into one: a dark but real frame is not black.
        int[] dim = new int[w * h];
        for (int i = 0; i < dim.length; i++) dim[i] = 18 + (i % 40);
        FrameStats dark = CaptureHealth.INSTANCE.statsOf(w, h, dim, null);
        check("C a dark frame with content is not called black", !dark.isBlack(),
            "mean=" + Math.round(dark.getMeanLuma()) + " max=" + dark.getMaxLuma() + " colours=" + dark.getUniqueColours());

        System.out.println(failures == 0 ? "ALL FRAME STATS CASES PASSED" : failures + " CASE(S) FAILED");
        if (failures != 0) System.exit(1);
    }
}
