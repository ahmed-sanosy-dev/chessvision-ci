import com.chessvision.ai.core.chess.Board;
import com.chessvision.ai.core.chess.Squares;
import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

/** Dumps the 64 sampled cell patches as one picture so the input can be inspected by eye. */
public class DumpPatches {
    public static void main(String[] args) throws Exception {
        String path = args.length > 0 ? args[0] : "/downloads/image-dc7258c9.jpg";
        String tag = args.length > 1 ? args[1] : "start";
        BufferedImage img = ImageIO.read(new File(path));
        int[] argb = new int[img.getWidth()*img.getHeight()];
        img.getRGB(0,0,img.getWidth(),img.getHeight(),argb,0,img.getWidth());
        LumaImage image = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
        BoardDetection det = BoardDetector.INSTANCE.detect(image);
        BoardQuad quad = GridAligner.INSTANCE.align(image, det.getQuad());
        System.out.println("detected="+det.getQuad());
        System.out.println("aligned ="+quad);
        System.out.println("light="+det.getLightCellMean()+" dark="+det.getDarkCellMean());
        List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(image, quad);

        int scale = 4, cell = PieceClassifier.PATCH * scale;
        int labelH = 16;
        BufferedImage out = new BufferedImage(8*cell, 8*(cell+labelH), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.BLACK); g.fillRect(0,0,out.getWidth(),out.getHeight());
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        for (CellPatch p : patches) {
            int grid = p.getSquare();
            int col = grid % 8, row = grid / 8;
            int sq = BoardReader.INSTANCE.squareFor(grid, 0);
            int ox = col*cell, oy = row*(cell+labelH);
            for (int y=0;y<PieceClassifier.PATCH;y++)
                for (int x=0;x<PieceClassifier.PATCH;x++) {
                    int v = (int) p.getLuma()[y*PieceClassifier.PATCH+x];
                    v = Math.max(0, Math.min(255, v));
                    g.setColor(new Color(v,v,v));
                    g.fillRect(ox+x*scale, oy+y*scale, scale, scale);
                }
            g.setColor(new Color(0x3DDC97));
            g.drawString(Squares.INSTANCE.name(sq), ox+2, oy+cell+12);
        }
        ImageIO.write(out, "png", new File("/downloads/patches-"+tag+".png"));
        System.out.println("wrote /downloads/patches-"+tag+".png");

        // numeric view of each cell: background, core mean, core edge energy
        System.out.println("sq   bg     core   edge   ink");
        for (CellPatch p : patches) {
            int sq = BoardReader.INSTANCE.squareFor(p.getSquare(), 0);
            float bg = p.isLightSquare() ? det.getLightCellMean() : det.getDarkCellMean();
            int n = PieceClassifier.PATCH;
            float coreSum=0, coreEdge=0; int c=0;
            for (int y=(int)(n*0.28); y<(int)(n*0.72); y++)
                for (int x=(int)(n*0.28); x<(int)(n*0.72); x++) {
                    float v = p.getLuma()[y*n+x];
                    coreSum+=v;
                    float dx = p.getLuma()[y*n+Math.min(n-1,x+1)] - p.getLuma()[y*n+Math.max(0,x-1)];
                    float dy = p.getLuma()[Math.min(n-1,y+1)*n+x] - p.getLuma()[Math.max(0,y-1)*n+x];
                    coreEdge += (Math.abs(dx)+Math.abs(dy))*0.5f;
                    c++;
                }
            System.out.printf("%-4s %6.1f %6.1f %6.2f%n", Squares.INSTANCE.name(sq), bg, coreSum/c, coreEdge/c);
        }
    }
}
