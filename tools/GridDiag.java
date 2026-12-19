import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.awt.Graphics2D;
import java.awt.BasicStroke;
import java.awt.Color;

public class GridDiag {
    static void draw(String out, BufferedImage img, BoardQuad coarse, BoardQuad fit) throws Exception {
        BufferedImage copy = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.setStroke(new BasicStroke(2f));
        g.setColor(new Color(0x3366FF));
        g.drawRect(Math.round(coarse.getX0()), Math.round(coarse.getY0()),
            Math.round(coarse.getX1() - coarse.getX0()), Math.round(coarse.getY2() - coarse.getY0()));
        g.setColor(new Color(0x00C853));
        g.setStroke(new BasicStroke(1.5f));
        float stepX = (fit.getX1() - fit.getX0()) / 8f, stepY = (fit.getY2() - fit.getY0()) / 8f;
        for (int i = 0; i <= 8; i++) {
            g.drawLine(Math.round(fit.getX0() + i * stepX), Math.round(fit.getY0()), Math.round(fit.getX0() + i * stepX), Math.round(fit.getY2()));
            g.drawLine(Math.round(fit.getX0()), Math.round(fit.getY0() + i * stepY), Math.round(fit.getX1()), Math.round(fit.getY0() + i * stepY));
        }
        ImageIO.write(copy, "png", new File(out));
        System.out.println("  drawn: " + out);
    }

    public static void main(String[] a) throws Exception {
        String[] paths = {
            "/downloads/image-809e18e1.jpg",
            "/downloads/image-0db38624.jpg",
            "/downloads/image-ccd84fd3.jpg",
            "/downloads/image-5365b193.jpg",
            "/downloads/image-9d854186.jpg",
            "/downloads/image-dc7258c9.jpg",
            "/downloads/image-88f05da8.jpg",
            "/downloads/image-bf359cea.jpg",
            "/downloads/ahmed-board-f008-dac43429.jpg",
        };
        for (String p : paths) {
            BufferedImage img = ImageIO.read(new File(p));
            int[] argb = new int[img.getWidth() * img.getHeight()];
            img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
            LumaImage luma = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
            BoardDetection det = BoardDetector.INSTANCE.detect(luma);
            System.out.println("== " + p + " " + img.getWidth() + "x" + img.getHeight());
            if (det == null) { System.out.println("  NO DETECTION"); continue; }
            System.out.println("  detector x " + String.format("%.1f", det.getQuad().getX0()) + ".." + String.format("%.1f", det.getQuad().getX1())
                + " y " + String.format("%.1f", det.getQuad().getY0()) + ".." + String.format("%.1f", det.getQuad().getY2()));
            System.out.print(GridLines.INSTANCE.diagnostics(luma, det.getQuad(), 0.22f));
            GridAligner.AlignResult al = GridAligner.INSTANCE.alignDetailed(luma, det.getQuad());
            System.out.println("  align ok=" + al.getOk() + " reason=" + al.getReason()
                + " quad x " + String.format("%.1f", al.getQuad().getX0()) + ".." + String.format("%.1f", al.getQuad().getX1())
                + " y " + String.format("%.1f", al.getQuad().getY0()) + ".." + String.format("%.1f", al.getQuad().getY2()));
            draw("/downloads/grid-" + new File(p).getName(), img, det.getQuad(), al.getQuad());
        }
    }
}
