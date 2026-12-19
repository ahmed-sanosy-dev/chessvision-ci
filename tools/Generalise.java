import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Piece;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Objects;

/** Train on one screenshot, test on other frames of the same app and theme. */
public class Generalise {
    static final String START_E4E5 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
    static final String MID = "r1bqkb1r/ppp2ppp/2n5/3pp3/2P5/3P1N2/PP2BKPP/RNBQ3R w kq - 0 1";

    public static void main(String[] a) throws Exception {
        TemplateBank bank = new TemplateBank();
        sharedBank = bank;
        PieceClassifier learning = new PieceClassifier(bank);
        LumaImage teach = load("/downloads/image-809e18e1.jpg");
        BoardQuad teachQuad = new BoardQuad(53f, 223f, 520f, 223f, 520f, 690f, 53f, 690f);
        int learned = BoardReader.INSTANCE.learnTemplates(teach, teachQuad, Board.Companion.fromFen(START_E4E5), 0, learning, bank);
        System.out.println("learned " + learned + " templates from image-809e18e1; bank=" + bank.counts());

        report("f008 (same theme, other frame)", "/downloads/ahmed-board-f008-dac43429.jpg",
            new BoardQuad(32f, 138f, 325f, 138f, 325f, 430f, 32f, 430f), START_E4E5);
        report("f020 (same theme, other position)", "/downloads/ahmed-board-f020-b57472fc.jpg",
            new BoardQuad(32f, 138f, 325f, 138f, 325f, 430f, 32f, 430f), MID);
    }

    static void report(String label, String path, BoardQuad quad, String fen) throws Exception {
        LumaImage image = load(path);
        Board expected = Board.Companion.fromFen(fen);
        for (boolean learned : new boolean[]{false, true}) {
            TemplateBank bank = learned ? sharedBank : new TemplateBank();
            RecognitionResult r = BoardReader.INSTANCE.read(image, new PieceClassifier(bank), null, quad, null, false);
            int wrong = 0, missed = 0, invented = 0, type = 0;
            for (int i = 0; i < 64; i++) {
                Piece g = r.getBoard().getSquares().get(i);
                Piece w = expected.getSquares().get(i);
                if (Objects.equals(g, w)) continue;
                wrong++;
                if (g == null) missed++;
                else if (w == null) invented++;
                else if (g.getType() != w.getType()) type++;
            }
            System.out.println(label + "  " + (learned ? "AFTER learning" : "COLD          ")
                + "  correct " + (64 - wrong) + "/64  (missed=" + missed + " invented=" + invented + " type=" + type
                + ")  legal=" + r.getLegal());
        }
    }

    static TemplateBank sharedBank;
    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        return LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
    }
}
