import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

/** Dumps the raw 28x28 luma patch of every cell, labelled from the known FEN. */
public class DumpRaw {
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
        PrintWriter out = new PrintWriter(new BufferedWriter(new FileWriter("/downloads/raw.csv")));
        StringBuilder head = new StringBuilder("image,square,label");
        for (int i = 0; i < 784; i++) head.append(",p").append(i);
        out.println(head);
        for (Shot shot : shots) {
            BufferedImage img = ImageIO.read(new File(shot.path()));
            int[] argb = new int[img.getWidth() * img.getHeight()];
            img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
            LumaImage luma = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
            BoardDetection det = BoardDetector.INSTANCE.detect(luma);
            if (det == null) continue;
            GridAligner.AlignResult strict = GridAligner.INSTANCE.alignDetailed(luma, det.getQuad(), true);
            GridAligner.AlignResult grid = strict.getOk() ? strict : GridAligner.INSTANCE.alignDetailed(luma, det.getQuad(), false);
            BoardQuad quad = grid.getQuad();
            List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(luma, quad, 0f, 0f);
            Board expected = Board.Companion.fromFen(shot.fen());
            String name = new File(shot.path()).getName();
            for (CellPatch p : patches) {
                int file = p.getSquare() % 8, row = p.getSquare() / 8, rank = 7 - row;
                Piece want = expected.getSquares().get(rank * 8 + file);
                String label = want == null ? "empty" : (want.getColor().name().charAt(0) + "" + want.getType().name().charAt(0));
                StringBuilder b = new StringBuilder(name + "," + (rank * 8 + file) + "," + label);
                for (float v : p.getLuma()) b.append(",").append(Math.round(v));
                out.println(b);
            }
        }
        out.close();
        System.out.println("wrote /downloads/raw.csv");
    }
}
