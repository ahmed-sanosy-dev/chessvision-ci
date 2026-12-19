import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

/**
 * Dumps one 32x32 ink mask per cell, labelled from the known FEN, for every screenshot.
 * Grid: strict when the finder trusts it, relaxed otherwise (measurement only).
 */
public class DumpFeatures {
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
            new Shot("/downloads/ahmed-board-f008-dac43429.jpg", "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"),
            new Shot("/downloads/ahmed-board-f020-b57472fc.jpg", "r1bqkb1r/ppp2ppp/2n5/3pp3/2P5/3P1N2/PP2BKPP/RNBQ3R w kq - 0 1")
        );
        PrintWriter out = new PrintWriter(new FileWriter("/downloads/features.csv"));
        StringBuilder head = new StringBuilder("image,square,label");
        for (int i = 0; i < 1024; i++) head.append(",m").append(i);
        out.println(head);
        for (Shot shot : shots) {
            BufferedImage img = ImageIO.read(new File(shot.path()));
            int[] argb = new int[img.getWidth() * img.getHeight()];
            img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
            LumaImage luma = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
            BoardDetection det = BoardDetector.INSTANCE.detect(luma);
            if (det == null) { System.err.println("no detection " + shot.path()); continue; }
            GridAligner.AlignResult strict = GridAligner.INSTANCE.alignDetailed(luma, det.getQuad(), true);
            GridAligner.AlignResult grid = strict.getOk() ? strict : GridAligner.INSTANCE.alignDetailed(luma, det.getQuad(), false);
            if (grid.getQuad() == null) { System.err.println("no grid " + shot.path()); continue; }
            System.err.println(new File(shot.path()).getName() + " grid strict=" + strict.getOk() + " cv=" + grid.getGapCv() + " sq=" + grid.getSquareness());
            BoardQuad quad = grid.getQuad();
            List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(luma, quad, 0f, 0f);
            var modes = BoardReader.INSTANCE.assignBackgrounds(patches);
            float[] colours = BoardReader.INSTANCE.squareColours(patches);
            float thr = Math.max(9f, Math.abs(modes.getFirst() - modes.getSecond()) * 0.16f);
            Board expected = Board.Companion.fromFen(shot.fen());
            String name = new File(shot.path()).getName();
            for (CellPatch p : patches) {
                int file = p.getSquare() % 8, row = p.getSquare() / 8, rank = 7 - row;
                int boardSquare = rank * 8 + file;
                Piece want = expected.getSquares().get(boardSquare);
                String label = want == null ? "empty" : (want.getColor().name().charAt(0) + "" + want.getType().name().charAt(0));
                StringBuilder b = new StringBuilder(name + "," + boardSquare + "," + label);
                for (float v : mask(p, colours[p.getSquare()], thr, 32)) b.append(",").append(v > 0.5f ? "1" : "0");
                out.println(b);
            }
        }
        out.close();
        System.out.println("wrote /downloads/features.csv");
    }

    static float[] mask(CellPatch p, float squareColour, float thr, int n) {
        float[] out = new float[n * n];
        int size = p.getSize();
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int ix = Math.min(size - 1, (int) ((x + 0.5f) / n * size));
                int iy = Math.min(size - 1, (int) ((y + 0.5f) / n * size));
                out[y * n + x] = Math.abs(p.at(ix, iy) - squareColour) > thr ? 1f : 0f;
            }
        }
        return out;
    }
}
