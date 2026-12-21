import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.*;

/** Reads one image with a given square quad and prints the FEN plus per-cell readings. */
public class ReadOne {
    public static void main(String[] args) throws Exception {
        String path = args[0];
        float x = Float.parseFloat(args[1]);
        float y = Float.parseFloat(args[2]);
        float side = Float.parseFloat(args[3]);
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        LumaImage luma = LumaImage.Companion.fromArgb(argb, w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceModel.INSTANCE.load(new FileInputStream("app/src/main/assets/piece_model.bin").readAllBytes());
        System.out.println("synthetic bank size = " + SyntheticTemplates.INSTANCE.getBank().getSize());
        BoardQuad quad = BoardQuad.Companion.square(x, y, side);
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        var outcome = BoardReader.INSTANCE.readOutcome(luma, classifier, null, quad, null, false, null);
        RecognitionResult r = outcome.getFirst();
        if (r == null) { System.out.println("no read: " + outcome.getSecond()); return; }
        System.out.println("image " + w + "x" + h + " quad " + x + "," + y + " side " + side);
        System.out.println("fen   " + r.getBoard().getFen());
        System.out.println("legal " + r.getLegal() + " problems " + r.getLegalProblems());
        System.out.println("rot   " + r.getRotation() + " light " + r.getLightMean() + " dark " + r.getDarkMean());
        StringBuilder means = new StringBuilder("means\n");
        BoardQuad q = quad;
        float cell = side / 8f;
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                float cx = q.getX0() + (col + 0.5f) * cell;
                float cy = q.getY0() + (row + 0.5f) * cell;
                float m = luma.boxMean((int)(cx - cell * 0.3f), (int)(cy - cell * 0.3f), (int)(cx + cell * 0.3f), (int)(cy + cell * 0.3f));
                means.append(String.format("%3.0f ", m));
            }
            means.append('\n');
        }
        System.out.println(means);
        StringBuilder sb = new StringBuilder();
        for (SquareReading s : r.getReadings()) {
            String got = !s.getOccupied() ? "." : (s.getColor().name().charAt(0) + "" + (s.getType() == null ? "?" : s.getType().name().charAt(0)));
            sb.append(s.getSquare()).append(':').append(got).append(' ');
            if (s.getSquare() % 8 == 7) sb.append('\n');
        }
        System.out.println(sb);
    }
}
