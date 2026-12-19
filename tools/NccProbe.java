import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Objects;

/** Teaches from one frame and reads another, exactly as the app does. */
public class NccProbe {
    static final String E4E5 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
    static final String MID = "r1bqkb1r/ppp2ppp/2n5/3pp3/2P5/3P1N2/PP2BKPP/RNBQ3R w kq - 0 1";
    record Shot(String path, BoardQuad quad, String fen) {}
    public static void main(String[] a) throws Exception {
        Shot big = new Shot("/downloads/image-809e18e1.jpg", new BoardQuad(53f,223f,520f,223f,520f,690f,53f,690f), E4E5);
        Shot f008 = new Shot("/downloads/ahmed-board-f008-dac43429.jpg", new BoardQuad(32f,138f,325f,138f,325f,430f,32f,430f), E4E5);
        Shot f020 = new Shot("/downloads/ahmed-board-f020-b57472fc.jpg", new BoardQuad(32f,138f,325f,138f,325f,430f,32f,430f), MID);
        teachThenRead(f008, f020);
        teachThenRead(f020, f008);
        teachThenRead(big, f008);
        teachThenRead(big, f020);
    }
    static void teachThenRead(Shot teach, Shot test) throws Exception {
        TemplateBank bank = new TemplateBank();
        LumaImage ti = load(teach.path());
        int learned = BoardReader.INSTANCE.learnTemplates(ti, teach.quad(), Board.Companion.fromFen(teach.fen()), 0, new PieceClassifier(bank), bank);
        LumaImage xi = load(test.path());
        RecognitionResult r = BoardReader.INSTANCE.read(xi, new PieceClassifier(bank), null, test.quad(), null, false);
        Board expected = Board.Companion.fromFen(test.fen());
        int wrong = 0, missed = 0, invented = 0, type = 0;
        for (int i = 0; i < 64; i++) {
            Piece g = r.getBoard().getSquares().get(i), w = expected.getSquares().get(i);
            if (Objects.equals(g, w)) continue;
            wrong++;
            if (g == null) missed++; else if (w == null) invented++; else if (g.getType() != w.getType()) type++;
        }
        System.out.println("teach " + new File(teach.path()).getName() + " (" + learned + " templates) -> read "
            + new File(test.path()).getName() + ": correct " + (64 - wrong) + "/64  (missed=" + missed
            + " invented=" + invented + " type=" + type + ")  legal=" + r.getLegal());
    }
    static LumaImage load(String p) throws Exception {
        BufferedImage img = ImageIO.read(new File(p));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0,0,img.getWidth(),img.getHeight(),argb,0,img.getWidth());
        return LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
    }
}
