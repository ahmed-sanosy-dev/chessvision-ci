import com.chessvision.ai.core.chess.*;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;

public class Probe {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("/downloads/image-dc7258c9.jpg"));
        int[] argb = new int[img.getWidth()*img.getHeight()];
        img.getRGB(0,0,img.getWidth(),img.getHeight(),argb,0,img.getWidth());
        LumaImage image = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
        BoardDetection det = BoardDetector.INSTANCE.detect(image);
        System.out.println("quad="+det.getQuad()+" light="+det.getLightCellMean()+" dark="+det.getDarkCellMean());
        Board start = Board.Companion.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1");
        TemplateBank bank = new TemplateBank();
        PieceClassifier classifier = new PieceClassifier(bank);
        int learned = BoardReader.INSTANCE.learnTemplates(image, det.getQuad(), start, 0, classifier, bank);
        System.out.println("learned="+learned+" bank="+bank.counts());
        List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(image, det.getQuad());
        System.out.println("sq want  occ color type conf | bestTemplate(score)");
        for (CellPatch p : patches) {
            int sq = BoardReader.INSTANCE.squareFor(p.getSquare(), 0);
            Piece want = start.getSquares().get(sq);
            SquareReading r = classifier.classify(p, det.getLightCellMean(), det.getDarkCellMean());
            FloatArrayHolder h = new FloatArrayHolder(classifier.templateVector(p, det.getLightCellMean(), det.getDarkCellMean()));
            String best = "-";
            if (h.v != null) {
                if (r.getColor() != null) {
                    Object res = bank.classify(h.v, r.getColor());
                    best = String.valueOf(res);
                }
            }
            System.out.println(String.format("%-3s %-4s %s %-5s %-4s %.2f | %s",
                Squares.INSTANCE.name(sq), want==null?".":String.valueOf(want.getFenChar()),
                r.getOccupied()?"Y":"n", String.valueOf(r.getColor()), String.valueOf(r.getType()),
                r.getConfidence(), best));
        }
    }
    static class FloatArrayHolder { float[] v; FloatArrayHolder(float[] v){this.v=v;} }
}
