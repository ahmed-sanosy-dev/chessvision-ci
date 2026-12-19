import com.chessvision.ai.core.chess.Squares;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

public class CellStats {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("/downloads/image-dc7258c9.jpg"));
        int[] argb = new int[img.getWidth()*img.getHeight()];
        img.getRGB(0,0,img.getWidth(),img.getHeight(),argb,0,img.getWidth());
        LumaImage image = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
        BoardDetection det = BoardDetector.INSTANCE.detect(image);
        BoardQuad quad = GridAligner.INSTANCE.align(image, det.getQuad());
        List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(image, quad, 0f, 0f);
        BoardReader.INSTANCE.assignBackgrounds(patches);
        PieceClassifier cls = new PieceClassifier(new TemplateBank());
        int n = PieceClassifier.PATCH;
        System.out.println("sq  bg   mean inkR coreOcc  -> occ color type conf");
        for (CellPatch p : patches) {
            int sq = BoardReader.INSTANCE.squareFor(p.getSquare(), 0);
            float bg = p.getBackgroundMean();
            float sum=0; for (float v : p.getLuma()) sum+=v; float mean = sum/p.getLuma().length;
            int ink=0;
            for (int y=2;y<n-2;y++) for (int x=2;x<n-2;x++)
                if (Math.abs(p.getLuma()[y*n+x]-bg) > 11.4f) ink++;
            float inkR = ink/(float)(n*n);
            int core=0, coreInk=0;
            for (int y=(int)(n*0.25);y<(int)(n*0.75);y++) for (int x=(int)(n*0.25);x<(int)(n*0.75);x++) {
                core++; if (Math.abs(p.getLuma()[y*n+x]-bg) > 11.4f) coreInk++;
            }
            SquareReading r = cls.classify(p, 197f, 145f);
            System.out.printf("%-3s %5.0f %5.0f %4.2f %4.2f -> %s %s %s %.2f%n",
                Squares.INSTANCE.name(sq), bg, mean, inkR, coreInk/(float)core,
                r.getOccupied()?"Y":"n", r.getColor(), r.getType(), r.getConfidence());
        }
    }
}
