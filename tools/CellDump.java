import com.chessvision.ai.core.vision.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

public class CellDump {
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("/downloads/image-809e18e1.jpg"));
        int[] argb = new int[img.getWidth() * img.getHeight()];
        img.getRGB(0, 0, img.getWidth(), img.getHeight(), argb, 0, img.getWidth());
        LumaImage luma = LumaImage.Companion.fromArgb(argb, img.getWidth(), img.getHeight());
        BoardQuad quad = new BoardQuad(53f, 223f, 520f, 223f, 520f, 690f, 53f, 690f);
        List<CellPatch> patches = BoardReader.INSTANCE.samplePatches(luma, quad, 0f, 0f);
        var modes = BoardReader.INSTANCE.assignBackgrounds(patches);
        float[] colours = BoardReader.INSTANCE.squareColours(patches);
        System.out.println("light=" + modes.getFirst() + " dark=" + modes.getSecond());
        String[] names = {"a2","e1","a1","d4"};
        int[] squares = {8, 4, 0, 27};
        for (int k = 0; k < names.length; k++) {
            CellPatch p = patches.get(squares[k]);
            System.out.println("=== " + names[k] + " parity=" + p.isLightSquare() + " squareColour=" + colours[squares[k]]);
            for (int y = 0; y < p.getSize(); y += 2) {
                StringBuilder b = new StringBuilder();
                for (int x = 0; x < p.getSize(); x += 1) {
                    int v = (int) p.at(x, y);
                    b.append(v < 40 ? '#' : v < 80 ? '*' : v < 120 ? '+' : v < 160 ? '-' : v < 200 ? ':' : v < 235 ? '.' : ' ');
                }
                System.out.println("  " + b);
            }
        }
    }
}
