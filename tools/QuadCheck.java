import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

public class QuadCheck {
    static LumaImage load(String p) throws Exception {
        BufferedImage img = ImageIO.read(new File(p));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }
    public static void main(String[] a) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        BoardReader.INSTANCE.readOutcome(load(a[0]), classifier, null, null, null, false, null);
        LumaImage frame = load(a[1]);
        var detection = BoardDetector.INSTANCE.detect(frame);
        System.out.println("detect quad " + detection.getQuad());
        var outcome = BoardReader.INSTANCE.readOutcome(frame, classifier, null, null, null, false, null);
        RecognitionResult r = (RecognitionResult) outcome.getFirst();
        System.out.println("reader quad " + (r == null ? "-" : r.getQuad().toString()));
        System.out.println("rotation " + (r == null ? "-" : r.getRotation()));
        if (r != null) {
            var patches = BoardReader.INSTANCE.samplePatches(frame, r.getQuad(), 0f, 0f);
            for (int grid : new int[]{34, 26, 36, 3, 2}) {
                CellPatch p = patches.get(grid);
                float lo = 999f, hi = -999f;
                for (float v : p.getLuma()) { if (v < lo) lo = v; if (v > hi) hi = v; }
                System.out.printf("grid %d cellPx=%.1f min=%.0f max=%.0f%n", grid, p.getCellSizePx(), lo, hi);
            }
        }
    }
    static float[] toFloats(CellPatch p) { return p.getLuma(); }
}
