import com.chessvision.ai.core.vision.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;

/**
 * Writes the evidence for one frame: the detected quad and its 9x9 grid drawn on the frame, and the
 * board flattened to 800x800 through the same sampler the reader uses.
 *
 * Usage: Proof <image> <out-prefix> [truth-fen]
 */
public class Proof {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        String prefix = a[1];
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        long t0 = System.nanoTime();
        BoardDetection detection = BoardDetector.INSTANCE.detect(luma);
        long detectMs = (System.nanoTime() - t0) / 1_000_000;
        if (detection == null) { System.out.println("NO DETECTION"); return; }
        BoardQuad q = detection.getQuad();
        System.out.println("quad " + q);
        System.out.printf("corners (%.1f,%.1f) (%.1f,%.1f) (%.1f,%.1f) (%.1f,%.1f) side %.1f  detect %d ms%n",
            q.getX0(), q.getY0(), q.getX1(), q.getY1(), q.getX2(), q.getY2(), q.getX3(), q.getY3(),
            q.getSideEstimate(), detectMs);

        // 1. the frame with the quad and the nine grid lines drawn on it
        BufferedImage drawn = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = drawn.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        QuadSampler sampler = new QuadSampler(q);
        g.setColor(new Color(0, 200, 255));
        g.setStroke(new BasicStroke(2f));
        for (int k = 0; k <= 8; k++) {
            float u = k / 8f;
            var p0 = sampler.point(u, 0f); var p1 = sampler.point(u, 1f);
            g.drawLine(p0.getFirst().intValue(), p0.getSecond().intValue(), p1.getFirst().intValue(), p1.getSecond().intValue());
            var q0 = sampler.point(0f, u); var q1 = sampler.point(1f, u);
            g.drawLine(q0.getFirst().intValue(), q0.getSecond().intValue(), q1.getFirst().intValue(), q1.getSecond().intValue());
        }
        g.setColor(new Color(255, 60, 60));
        g.setStroke(new BasicStroke(3f));
        int[] xs = {(int) q.getX0(), (int) q.getX1(), (int) q.getX2(), (int) q.getX3(), (int) q.getX0()};
        int[] ys = {(int) q.getY0(), (int) q.getY1(), (int) q.getY2(), (int) q.getY3(), (int) q.getY0()};
        g.drawPolyline(xs, ys, 5);
        g.setColor(new Color(255, 230, 0));
        int[][] corners = {{(int) q.getX0(), (int) q.getY0()}, {(int) q.getX1(), (int) q.getY1()},
            {(int) q.getX2(), (int) q.getY2()}, {(int) q.getX3(), (int) q.getY3()}};
        for (int[] c : corners) g.fillOval(c[0] - 6, c[1] - 6, 12, 12);
        g.dispose();
        ImageIO.write(drawn, "png", new File(prefix + "-corners.png"));

        // 2. the board flattened to 800x800 through the reader's own sampler
        int side = 800;
        BufferedImage flat = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                var p = sampler.point((x + 0.5f) / side, (y + 0.5f) / side);
                int px = Math.round(p.getFirst().floatValue()), py = Math.round(p.getSecond().floatValue());
                px = Math.max(0, Math.min(w - 1, px)); py = Math.max(0, Math.min(h - 1, py));
                flat.setRGB(x, y, img.getRGB(px, py));
            }
        }
        Graphics2D fg = flat.createGraphics();
        fg.setColor(new Color(255, 60, 60));
        fg.setStroke(new BasicStroke(1f));
        for (int k = 0; k <= 8; k++) {
            int p = Math.round(k * side / 8f);
            fg.drawLine(p, 0, p, side); fg.drawLine(0, p, side, p);
        }
        fg.dispose();
        ImageIO.write(flat, "png", new File(prefix + "-warp.png"));

        // 3. what the shipping reader says about the frame
        var classifier = new PieceClassifier(new TemplateBank());
        var outcome = BoardReader.INSTANCE.readOutcome(luma, classifier, null, null, null, false, null);
        RecognitionResult result = (RecognitionResult) outcome.getFirst();
        String fen = result == null ? "(refused: " + outcome.getSecond() + ")" : result.getBoard().placementFen();
        System.out.println("FEN   " + fen);
        if (result != null) System.out.println("legal=" + result.getLegal() + " confidence=" + result.getConfidence()
            + " rotation=" + result.getRotation() + " reviewSquares=" + result.getSquaresNeedingReview().size());
        try (PrintWriter out = new PrintWriter(prefix + "-fen.txt")) {
            out.println(a[0]);
            out.println("quad " + q);
            out.println("FEN " + fen);
            out.println("detect " + detectMs + " ms");
        }
    }
}
