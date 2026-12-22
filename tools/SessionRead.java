import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Reads frames the way the app does: the first frame teaches the classifier this screen's pieces, and
 * every later frame is read with that bank.
 *
 * Usage: SessionRead <teach-frame> <read-frame> <truth-fen>
 */
public class SessionRead {
    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }
    public static void main(String[] a) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());

        LumaImage teach = load(a[0]);
        var teachOutcome = BoardReader.INSTANCE.readOutcome(teach, classifier, null, null, null, false, null);
        RecognitionResult taught = (RecognitionResult) teachOutcome.getFirst();
        System.out.println("teach frame: " + (taught == null ? "refused (" + teachOutcome.getSecond() + ")"
            : taught.getBoard().placementFen() + " legal=" + taught.getLegal() + " conf=" + taught.getConfidence()));
        System.out.println("bank after teaching: " + classifier.bankSize() + " templates  (" + teachOutcome.getSecond() + ")");

        LumaImage frame = load(a[1]);
        long t0 = System.nanoTime();
        var outcome = BoardReader.INSTANCE.readOutcome(frame, classifier, null, null, null, false, null);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        RecognitionResult result = (RecognitionResult) outcome.getFirst();
        System.out.println("read frame : " + (result == null ? "refused (" + outcome.getSecond() + ")"
            : result.getBoard().placementFen()));
        if (result == null) { System.out.println("reason: " + outcome.getSecond()); return; }
        System.out.println("legal=" + result.getLegal() + " confidence=" + result.getConfidence()
            + " rotation=" + result.getRotation() + " review=" + result.getSquaresNeedingReview().size() + " in " + ms + " ms");
        if (a.length > 2) {
            String got = result.getBoard().placementFen();
            String truth = a[2].split(" ")[0];
            String[] g = got.split("/"), t = truth.split("/");
            int correct = 0; StringBuilder wrong = new StringBuilder();
            for (int r = 0; r < 8; r++) {
                char[] gr = expand(g[r]), tr = expand(t[r]);
                for (int c = 0; c < 8; c++) {
                    if (gr[c] == tr[c]) correct++;
                    else wrong.append((char) ('a' + c)).append(8 - r)
                        .append("(truth ").append(tr[c]).append(", read ").append(gr[c]).append(") ");
                }
            }
            System.out.println("score " + correct + " of 64 correct, " + (64 - correct) + " wrong");
            System.out.println("wrong: " + wrong.toString().trim());
        }
    }
    static char[] expand(String row) {
        char[] out = new char[8]; int c = 0;
        for (char ch : row.toCharArray()) {
            if (Character.isDigit(ch)) { for (int k = 0; k < ch - '0'; k++) out[c++] = '.'; }
            else out[c++] = ch;
        }
        return out;
    }
}
