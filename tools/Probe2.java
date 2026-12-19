import com.chessvision.ai.core.chess.*;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

public class Probe2 {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("/downloads/image-dc7258c9.jpg"));
        int[] argb = new int[img.getWidth()*img.getHeight()];
        img.getRGB(0,0,img.getWidth(),img.getHeight(),argb,0,img.getWidth());
        LumaImage image = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
        BoardDetection det = BoardDetector.INSTANCE.detect(image);
        BoardQuad quad = GridAligner.INSTANCE.align(image, det.getQuad());
        Board start = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
        TemplateBank bank = new TemplateBank();
        PieceClassifier cls = new PieceClassifier(bank);
        int learned = BoardReader.INSTANCE.learnTemplates(image, quad, start, 0, cls, bank);
        System.out.println("learned="+learned+" entries="+bank.snapshot().size());
        List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(image, quad, 0f, 0f);
        BoardReader.INSTANCE.assignBackgrounds(patches);
        for (CellPatch p : patches) {
            int sq = BoardReader.INSTANCE.squareFor(p.getSquare(), 0);
            Piece want = start.getSquares().get(sq);
            if (want == null) continue;
            float[] v = cls.templateVector(p, 197f, 145f);
            Object best = v == null ? "no-vector" : bank.classify(v, want.getColor());
            SquareReading r = cls.classify(p, 197f, 145f);
            System.out.printf("%-3s want=%-2s classify=%s/%s %.2f  bank(classifyColor)=%s  bank(wantColor)=%s%n",
                Squares.INSTANCE.name(sq), want.getFenChar(), r.getColor(), r.getType(), r.getConfidence(),
                v==null?"-":String.valueOf(bank.classify(v, r.getColor()==null?want.getColor():r.getColor())),
                String.valueOf(best));
        }
    }
}
