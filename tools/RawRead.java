import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Board;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Reads the 64 squares of a board image without the legality gate, so a position the app would refuse can
 * still be scored square by square against the position that is actually in the picture.
 *
 * Usage: RawRead <png> <truth-fen> <x,y,side>
 */
public class RawRead {
    static char[][] sq(String fen) {
        char[][] g = new char[8][8];
        String[] rows = fen.split(" ")[0].split("/");
        for (int r = 0; r < 8; r++) {
            int c = 0;
            for (char ch : rows[r].toCharArray()) {
                if (Character.isDigit(ch)) { for (int k = 0; k < ch - '0'; k++) g[r][c++] = '.'; }
                else g[r][c++] = ch;
            }
        }
        return g;
    }
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        String[] q = a[2].split(",");
        BoardQuad quad = BoardQuad.Companion.square(Float.parseFloat(q[0]), Float.parseFloat(q[1]), Float.parseFloat(q[2]));
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier clf = new PieceClassifier(new TemplateBank());
        long t0 = System.nanoTime();
        // Snap to the board's own grid first, exactly as a read does; sampling an unsnapped quad costs whole
        // squares at the board's edge (measured: 46/64 on a board the reader itself read 64/64).
        var settled = BoardReader.INSTANCE.settleQuad(luma, quad, true);
        BoardQuad snapped = settled.getFirst() != null ? settled.getFirst() : quad;
        var patches = BoardReader.INSTANCE.samplePatches(luma, snapped, 0f, 0f);
        var bg = BoardReader.INSTANCE.assignBackgrounds(patches);
        var colours = BoardReader.INSTANCE.squareColours(patches);
        var readings = clf.classifyAll(patches, bg.getFirst(), bg.getSecond(), colours);
        Board board = BoardReader.INSTANCE.buildBoard(readings, 0);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        String got = board.getFen();
        char[][] g = sq(got), t = sq(a[1]);
        int correct = 0; StringBuilder wrong = new StringBuilder();
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
            if (g[r][c] == t[r][c]) correct++;
            else wrong.append((char)('a'+c)).append(8-r).append("(truth ").append(t[r][c]).append(", read ").append(g[r][c]).append(") ");
        }
        System.out.printf("RAW quad %.1f,%.1f side %.1f (snap %s)%n", snapped.getX0(), snapped.getY0(),
                snapped.getSideEstimate(), settled.getFirst() != null ? "ok" : settled.getSecond());
        System.out.println("RAW fen  " + got);
        System.out.println("RAW score " + correct + "/64 in " + ms + " ms, mean confidence " + String.format("%.2f", BoardReader.INSTANCE.meanConfidence(readings)));
        System.out.println("RAW wrong " + wrong.toString().trim());
    }
}
