import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Where the board's own grid lines actually are, against the quad a user placed.
 *
 * P0-3's question: is a hand-placed quad off the board's real grid, or is the check too strict? The answer is
 * the distance between the quad's edges and the fitted lattice, in pixels and as a fraction of a cell.
 */
public class GridFit {

    static void report(String name, String path, BoardQuad quad) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        var result = GridLines.INSTANCE.find(luma, quad, 0.22f, false);
        var fit = result.getFit();
        float cell = quad.getSideEstimate() / 8f;
        if (fit == null) {
            System.out.printf("%-6s no fit (%s)%n", name, result.getReason());
            return;
        }
        BoardQuad f = fit.getQuad();
        float dx = Math.abs(f.centerX() - quad.centerX());
        float dy = Math.abs(f.centerY() - quad.centerY());
        float dSide = Math.abs(f.getSideEstimate() - quad.getSideEstimate());
        System.out.printf(
            "%-6s given=(%.1f,%.1f side %.1f) fitted=(%.1f,%.1f side %.1f) centre off %.1f,%.1f px = %.3f,%.3f cell; side off %.1f px; cell %.1f%n",
            name, quad.centerX(), quad.centerY(), quad.getSideEstimate(),
            f.centerX(), f.centerY(), f.getSideEstimate(), dx, dy, dx / cell, dy / cell, dSide, cell);
    }

    public static void main(String[] args) throws Exception {
        report("flat", "/downloads/s_6-d9b0ec1a.png", BoardQuad.Companion.square(54f, 223f, 467f));
        report("grey", "/downloads/image-279a0b40.jpg", BoardQuad.Companion.square(54f, 223f, 467f));
        report("brown", "/downloads/image-15676af0.jpg", new BoardQuad(
            20.201477f, 22.291233f, 1068.0381f, 22.291233f, 1068.0381f, 1105.5961f, 20.201477f, 1105.5961f));
        report("v2_100", "/downloads/v2_100-29234384.png", BoardQuad.Companion.square(1f, 382f, 574f));
    }
}
