import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

/** Dumps one normalised 16x16 ink mask per cell, labelled by the known FEN, for training/eval. */
public class DumpMasks {
    record Shot(String path, String fen) {}
    public static void main(String[] a) throws Exception {
        List<Shot> shots = List.of(
            new Shot("/downloads/image-809e18e1.jpg", "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"),
            new Shot("/downloads/image-9d854186.jpg", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
            new Shot("/downloads/image-88f05da8.jpg", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
            new Shot("/downloads/image-bf359cea.jpg", "4k3/1pp3p1/p7/1r6/5r2/2KB4/PPP5/4q3 w - - 0 1"),
            new Shot("/downloads/image-dc7258c9.jpg", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
            new Shot("/downloads/image-5365b193.jpg", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
            new Shot("/downloads/image-ccd84fd3.jpg", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
            new Shot("/downloads/image-0db38624.jpg", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
            new Shot("/downloads/ahmed-board-f008-dac43429.jpg", "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2")
        );
        PrintWriter out = new PrintWriter(new FileWriter("/downloads/masks.csv"));
        out.println("image,square,label," + joinCols());
        for (Shot shot : shots) {
            BufferedImage img = ImageIO.read(new File(shot.path()));
            int[] argb = new int[img.getWidth() * img.getHeight()];
            img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
            LumaImage luma = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
            BoardDetection det = BoardDetector.INSTANCE.detect(luma);
            if (det == null) { System.err.println("no detection: " + shot.path()); continue; }
            GridAligner.AlignResult al = GridAligner.INSTANCE.alignDetailed(luma, det.getQuad());
            if (!al.getOk()) { System.err.println("grid rejected: " + shot.path() + " " + al.getReason()); continue; }
            BoardQuad quad = al.getQuad();
            List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(luma, quad, 0f, 0f);
            var modes = BoardReader.INSTANCE.assignBackgrounds(patches);
            float light = modes.getFirst(), dark = modes.getSecond();
            float thr = Math.max(9f, Math.abs(light - dark) * 0.16f);
            float[] colours = BoardReader.INSTANCE.squareColours(patches);
            Board expected = Board.Companion.fromFen(shot.fen());
            String name = new File(shot.path()).getName();
            for (CellPatch p : patches) {
                int file = p.getSquare() % 8, row = p.getSquare() / 8, rank = 7 - row;
                int boardSquare = rank * 8 + file;
                Piece want = expected.getSquares().get(boardSquare);
                String label = want == null ? "empty" : (want.getColor().name().charAt(0) + "" + want.getType().name().charAt(0));
                float squareColour = colours[p.getSquare()];
                float[] mask = normalise(p, squareColour, thr);
                out.println(name + "," + boardSquare + "," + label + "," + join(mask));
            }
        }
        out.close();
        System.out.println("wrote /downloads/masks.csv");
    }

    static String joinCols() { StringBuilder b = new StringBuilder(); for (int i = 0; i < 255; i++) b.append("f").append(i).append(","); b.append("f255"); return b.toString(); }
    static String join(float[] v) { StringBuilder b = new StringBuilder(); for (int i = 0; i < v.length; i++) { if (i > 0) b.append(","); b.append(String.format("%.3f", v[i])); } return b.toString(); }

    /** Cell ink mask resampled to 16x16. */
    static float[] normalise(CellPatch p, float squareColour, float thr) {
        int n = 16;
        float[] out = new float[n * n];
        int size = p.getSize();
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float u = (x + 0.5f) / n * size;
                float v = (y + 0.5f) / n * size;
                int ix = Math.min(size - 1, (int) u), iy = Math.min(size - 1, (int) v);
                out[y * n + x] = Math.abs(p.at(ix, iy) - squareColour) > thr ? 1f : 0f;
            }
        }
        return out;
    }
}
