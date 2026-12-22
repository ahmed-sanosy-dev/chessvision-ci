import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Board;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** The real flow: learn the theme on a start position, then read a different, mid-game frame. */
public class LearnFlow {
    static LumaImage load(String p) throws Exception {
        BufferedImage img = ImageIO.read(new File(p));
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        return LumaImage.Companion.fromArgb(px, w, h);
    }
    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        LumaImage start = load(args[0]);
        LumaImage mid = load(args[1]);
        var classifier = new PieceClassifier(new TemplateBank());
        var dStart = BoardDetector.INSTANCE.detect(start);
        var dMid = BoardDetector.INSTANCE.detect(mid);
        System.out.println("start detect " + (dStart == null ? "NONE" : "side " + Math.round(dStart.getQuad().getSideEstimate())));
        System.out.println("mid detect " + (dMid == null ? "NONE" : "side " + Math.round(dMid.getQuad().getSideEstimate())));
        Board startBoard = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
        var taught = BoardReader.INSTANCE.learnFromConfirmed(start, classifier, dStart.getQuad(), startBoard);
        System.out.println("learned from start: ok=" + taught.getFirst() + " agreement=" + taught.getSecond() + " bank=" + classifier.bankSize());
        var o1 = BoardReader.INSTANCE.readOutcome(mid, classifier, null, dMid.getQuad(), null, false, null);
        System.out.println("mid read (no previous): " + (o1.getFirst() == null ? "NONE, " + o1.getSecond()
            : o1.getFirst().getBoard().getFen() + " legal=" + o1.getFirst().getLegal()));
        var o2 = BoardReader.INSTANCE.readOutcome(mid, classifier, startBoard, dMid.getQuad(), null, false, null);
        System.out.println("mid read (previous=start): " + (o2.getFirst() == null ? "NONE, " + o2.getSecond()
            : o2.getFirst().getBoard().getFen() + " legal=" + o2.getFirst().getLegal()));
        // Sanity: how many pieces are on the mid read, by side.
        if (o1.getFirst() != null) {
            String f = o1.getFirst().getBoard().getFen().split(" ")[0];
            int w = 0, b = 0;
            for (char c : f.toCharArray()) { if (Character.isUpperCase(c)) w++; else if (Character.isLowerCase(c)) b++; }
            System.out.println("pieces: white=" + w + " black=" + b);
        }
    }
}
