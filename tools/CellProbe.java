import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Squares;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

public class CellProbe {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("/downloads/image-809e18e1.jpg"));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        LumaImage luma = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
        BoardQuad quad = new BoardQuad(53f, 223f, 520f, 223f, 520f, 690f, 53f, 690f);
        List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(luma, quad, 0f, 0f);
        var pair = BoardReader.INSTANCE.assignBackgrounds(patches);
        System.out.println("assignBackgrounds light=" + pair.getFirst() + " dark=" + pair.getSecond());
        List<SquareReading> readings = new PieceClassifier(new TemplateBank()).classifyAll(patches, pair.getFirst(), pair.getSecond());
        String[] names = {"a8","d8","e8","h8","a7","e7","d4","e4","e5","a2","e2","h2","a1","e1","d5","c3"};
        for (int i = 0; i < 64; i++) {
            int file = i % 8, row = i / 8;
            int rank = 7 - row;
            String name = "" + (char)('a' + file) + (rank + 1);
            boolean show = false;
            for (String n : names) if (n.equals(name)) show = true;
            if (!show) continue;
            CellPatch p = patches.get(i);
            float min = 999, max = -1, sum = 0;
            for (float v : p.getLuma()) { min = Math.min(min, v); max = Math.max(max, v); sum += v; }
            SquareReading r = readings.get(i);
            System.out.printf("%s light=%s mean=%.1f min=%.0f max=%.0f  -> occupied=%s type=%s colour=%s ink=%.3f conf=%.2f%n",
                name, p.isLightSquare(), sum / p.getLuma().length, min, max,
                r.getOccupied(), r.getType(), r.getColor(), r.getInkRatio(), r.getConfidence());
        }
    }
}
