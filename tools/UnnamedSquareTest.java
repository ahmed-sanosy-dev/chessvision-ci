import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.vision.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/**
 * P0-5: a square the classifier cannot name must be reported for review, not silently dropped from the FEN.
 *
 * The bank is taught from the frame with the knights labelled as pawns, so no knight template exists. Reading
 * the real board then leaves four squares unnameable: they have to appear in squaresNeedingReview.
 */
public class UnnamedSquareTest {

    public static void main(String[] args) throws Exception {
        String truthFen = "rnb1k1nr/pppp1ppp/4p3/8/1b2P2r/3P2P1/PPP2P1P/RNBQKBNR";
        BufferedImage img = ImageIO.read(new File("/downloads/v2_100-29234384.png"));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        BoardQuad quad = BoardQuad.Companion.square(1f, 382f, 574f);
        Board truth = Board.Companion.fromFen(truthFen + " w - - 0 1");
        // Same board, but the knight squares are labelled empty: no knight template is learned, and the
        // labelled board is still a legal position, so the reader gets far enough to report what it cannot name.
        var squares = new java.util.ArrayList<com.chessvision.ai.core.chess.Piece>(truth.getSquares());
        for (int i = 0; i < 64; i++) {
            var piece = squares.get(i);
            if (piece != null && piece.getType() == com.chessvision.ai.core.chess.PieceType.KNIGHT) squares.set(i, null);
        }
        Board noKnights = new Board(squares, truth.getSideToMove(), truth.getCastling(), truth.getEnPassant(),
            truth.getHalfmoveClock(), truth.getFullmoveNumber());
        TemplateBank bank = new TemplateBank();
        PieceClassifier classifier = new PieceClassifier(bank);
        var learned = BoardReader.INSTANCE.learnFromConfirmed(luma, classifier, quad, noKnights);
        System.out.println("learned " + learned.getFirst() + " templates, agreement " + learned.getSecond());
        var unsure = new java.util.ArrayList<Integer>();
        var outcome = BoardReader.INSTANCE.readOutcomeWithUnsure(luma, classifier, null, quad, null, false, unsure);
        var result = outcome.getFirst();
        if (result == null) {
            // The refused read still has to say which squares it was unsure about (the parent's decision).
            System.out.println("refused: " + outcome.getSecond());
            System.out.println("squares the reader was unsure about: " + unsure.size() + " -> " + unsure);
            System.out.println(unsure.isEmpty()
                ? "FAIL a refused read carried no squares, so the UI can only say 'not readable'"
                : "PASS the refusal carries " + unsure.size() + " squares the user can be pointed at");
            return;
        }
        var review = result.getSquaresNeedingReview();
        System.out.println("squares needing review: " + review.size() + " -> " + review);
        System.out.println("fen " + result.getBoard().getFen());
        System.out.println("legal " + result.getLegal() + " problems " + result.getLegalProblems());
        int correct = 0;
        for (int i = 0; i < 64; i++) {
            if (java.util.Objects.equals(result.getBoard().getSquares().get(i), truth.getSquares().get(i))) correct++;
        }
        System.out.println("squares matching the confirmed board: " + correct + "/64");
        boolean pass = review.size() >= 4;
        System.out.println(pass
            ? "PASS the unnameable squares are reported (" + review.size() + "), not silently dropped"
            : "FAIL unnameable squares were dropped without a trace");
    }
}
