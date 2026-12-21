import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * Teaches the reader one board theme and reads the others with it.
 *
 * DoD-2: after one "learn from the start position" on a theme, that theme's frames must read 64/64 and the
 * other themes must not regress. Prints the 3x3 matrix of (taught on) x (read).
 *
 * Usage: ThemeTransfer <name> <png> <quad> [<name> <png> <quad> ...]
 */
public class ThemeTransfer {

    static LumaImage load(String path) throws Exception {
        BufferedImage img = ImageIO.read(new File(path));
        int w = img.getWidth(), h = img.getHeight();
        return LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
    }

    static BoardQuad quad(String spec) {
        String[] p = spec.split(",");
        if (p.length == 8) {
            return new BoardQuad(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]),
                Float.parseFloat(p[4]), Float.parseFloat(p[5]), Float.parseFloat(p[6]), Float.parseFloat(p[7]));
        }
        return BoardQuad.Companion.square(Float.parseFloat(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]));
    }

    public static void main(String[] args) throws Exception {
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        Board start = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
        int n = args.length / 3;
        String[] names = new String[n];
        LumaImage[] images = new LumaImage[n];
        BoardQuad[] quads = new BoardQuad[n];
        for (int i = 0; i < n; i++) {
            names[i] = args[i * 3];
            images[i] = load(args[i * 3 + 1]);
            quads[i] = quad(args[i * 3 + 2]);
        }
        // The baseline every later row is compared against: no teaching at all, synthetic templates only.
        {
            PieceClassifier cold = new PieceClassifier(new TemplateBank());
            StringBuilder line = new StringBuilder("cold (no teaching)                       :");
            for (int read = 0; read < n; read++) {
                var outcome = BoardReader.INSTANCE.readOutcome(images[read], cold, null, quads[read], null, false, null);
                var result = outcome.getFirst();
                int correct = 0;
                if (result != null) {
                    for (int i = 0; i < 64; i++)
                        if (java.util.Objects.equals(result.getBoard().getSquares().get(i), start.getSquares().get(i))) correct++;
                }
                line.append(String.format("  %s=%d/64%s", names[read], correct, result == null ? " [" + outcome.getSecond() + "]" : ""));
            }
            System.out.println(line);
        }
        for (int taught = 0; taught < n; taught++) {
            TemplateBank bank = new TemplateBank();
            PieceClassifier classifier = new PieceClassifier(bank);
            var learned = BoardReader.INSTANCE.learnFromConfirmed(images[taught], classifier, quads[taught], start);
            // The key the app files a learned bank under: bucketed light mean, dark mean and cell size.
            var own = BoardReader.INSTANCE.readOutcome(images[taught], classifier, null, quads[taught], null, false, null).getFirst();
            // The key the app files a learned bank under now: brightness of both square colours, the cell
            // size, and the theme's hue when the squares carry any colour.
            var signature = ThemeSignature.INSTANCE.of(images[taught], quads[taught],
                own == null ? 0f : own.getLightMean(), own == null ? 0f : own.getDarkMean());
            String key = signature.render() + String.format(" sat=%.3f", signature.getSaturation());
            StringBuilder line = new StringBuilder(String.format("taught on %-12s key %-12s (%d templates, agreement %.3f):",
                names[taught], key, learned.getFirst(), learned.getSecond()));
            for (int read = 0; read < n; read++) {
                var outcome = BoardReader.INSTANCE.readOutcome(images[read], classifier, null, quads[read], null, false, null);
                var result = outcome.getFirst();
                int correct = 0;
                if (result != null) {
                    for (int i = 0; i < 64; i++) if (java.util.Objects.equals(result.getBoard().getSquares().get(i), start.getSquares().get(i))) correct++;
                }
                line.append(String.format("  %s=%d/64%s", names[read], correct, result == null ? " [" + outcome.getSecond() + "]" : ""));
            }
            System.out.println(line);
        }
    }
}
