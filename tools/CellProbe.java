import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.List;

/** What the classifier sees on one square, after teaching on another frame. */
public class CellProbe {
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
        var patches = BoardReader.INSTANCE.samplePatches(frame, detection.getQuad(), 0f, 0f);
        var bg = BoardReader.INSTANCE.assignBackgrounds(patches);
        var colours = BoardReader.INSTANCE.squareColours(patches);
        var readings = classifier.classifyAll(patches, bg.getFirst(), bg.getSecond(), colours);
        String[] targets = a[2].split(",");
        for (String t : targets) {
            int file = t.charAt(0) - 'a';
            int rank = t.charAt(1) - '1';
            int grid = (7 - rank) * 8 + file;
            CellPatch p = patches.get(grid);
            SquareReading r = readings.get(grid);
            var match = classifier.classifyAny(classifier.patchVector(p), p.getCellSizePx());
            System.out.printf("%s grid=%d cellPx=%.1f  reading: occupied=%s %s %s conf=%.2f | best template match %s %s %.3f | bg %.1f/%.1f%n",
                t, grid, p.getCellSizePx(), r.getOccupied(),
                r.getColor() == null ? "-" : r.getColor().name(),
                r.getType() == null ? "-" : r.getType().name(),
                r.getConfidence(),
                match == null ? "-" : match.getSecond().name(),
                match == null ? "-" : match.getFirst().name(),
                match == null ? -1f : match.getThird(),
                bg.getFirst(), bg.getSecond());
        }
    }
}
