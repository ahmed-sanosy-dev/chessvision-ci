import com.chessvision.ai.core.vision.*;
import com.chessvision.ai.core.chess.Board;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Reads a board image from the target app (com.shenmareparas.chess) through the shipping reader and scores it
 * against the position that is actually in the picture.
 *
 * Usage: TargetAppRead <png> <ground-truth-fen> <auto|x,y,side> [teach]
 *   teach: after the cold read, learn the theme from this image with the ground truth as the confirmed board
 *          (the app's "teach from the start position" / "correct the board and teach" path), then read again.
 */
public class TargetAppRead {

    static char[][] squares(String fen) {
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

    static int[] compare(String got, String truth) {
        char[][] a = squares(got), b = squares(truth);
        int correct = 0;
        StringBuilder wrong = new StringBuilder();
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                if (a[r][c] == b[r][c]) correct++;
                else wrong.append("").append((char) ('a' + c)).append(8 - r)
                        .append(":truth=").append(b[r][c]).append(",read=").append(a[r][c]).append(' ');
            }
        }
        return new int[]{correct, wrong.length()};
    }

    static String wrongList(String got, String truth) {
        char[][] a = squares(got), b = squares(truth);
        StringBuilder s = new StringBuilder();
        for (int r = 0; r < 8; r++)
            for (int c = 0; c < 8; c++)
                if (a[r][c] != b[r][c])
                    s.append((char) ('a' + c)).append(8 - r).append("(truth ").append(b[r][c])
                     .append(", read ").append(a[r][c]).append(") ");
        return s.toString().trim();
    }

    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    public static void main(String[] args) throws Exception {
        String image = args[0];
        Board truth = Board.Companion.fromFen(args[1]);
        String quadArg = args.length > 2 ? args[2] : "auto";
        boolean teach = args.length > 3 && args[3].equals("teach");

        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        PieceClassifier classifier = new PieceClassifier(new TemplateBank());
        LumaImage luma = load(image);

        BoardQuad quad;
        double score = -1;
        long t0 = System.nanoTime();
        if (quadArg.equals("auto")) {
            var detection = BoardDetector.INSTANCE.detect(luma);
            if (detection == null) { System.out.println(image + ": no board detected"); return; }
            quad = detection.getQuad();
            score = detection.getScore();
        } else {
            String[] q = quadArg.split(",");
            quad = BoardQuad.Companion.square(Float.parseFloat(q[0]), Float.parseFloat(q[1]), Float.parseFloat(q[2]));
        }
        var outcome = BoardReader.INSTANCE.readOutcome(luma, classifier, null, quad, null, false, null);
        long coldMs = (System.nanoTime() - t0) / 1_000_000;

        RecognitionResult cold = outcome.getFirst();
        System.out.println("== " + new File(image).getName());
        System.out.printf("quad %.1f,%.1f side %.1f (%s, detector score %.2f)%n",
                quad.getX0(), quad.getY0(), quad.getSideEstimate(), quadArg.equals("auto") ? "auto" : "given", score);
        if (cold == null) {
            System.out.println("COLD: no read (" + outcome.getSecond() + ") in " + coldMs + " ms");
        } else {
            int correct = compare(cold.getBoard().getFen(), truth.getFen())[0];
            System.out.println("COLD fen  " + cold.getBoard().getFen());
            System.out.println("COLD score " + correct + "/64 correct in " + coldMs + " ms, legal=" + cold.getLegal()
                    + ", gridOk=" + cold.getGridOk());
            System.out.println("COLD wrong " + wrongList(cold.getBoard().getFen(), truth.getFen()));
        }

        if (teach) {
            long l0 = System.nanoTime();
            var learned = BoardReader.INSTANCE.learnFromConfirmed(luma, classifier, quad, truth);
            long learnMs = (System.nanoTime() - l0) / 1_000_000;
            System.out.println("TEACH learned " + learned.getFirst() + " pieces, agreement "
                    + String.format("%.3f", learned.getSecond()) + ", bank " + classifier.bankSize()
                    + ", in " + learnMs + " ms");
            long r0 = System.nanoTime();
            Board previous = args.length > 4 && args[4].equals("noprev") ? null : truth;
            var after = BoardReader.INSTANCE.readOutcome(luma, classifier, previous, quad, null, false, null);
            long readMs = (System.nanoTime() - r0) / 1_000_000;
            RecognitionResult r = after.getFirst();
            if (r == null) {
                System.out.println("TAUGHT: no read (" + after.getSecond() + ") in " + readMs + " ms");
            } else {
                int correct = compare(r.getBoard().getFen(), truth.getFen())[0];
                System.out.println("TAUGHT fen  " + r.getBoard().getFen());
                System.out.println("TAUGHT score " + correct + "/64 correct in " + readMs + " ms, legal=" + r.getLegal());
                System.out.println("TAUGHT wrong " + wrongList(r.getBoard().getFen(), truth.getFen()));
            }
        }
    }
}
