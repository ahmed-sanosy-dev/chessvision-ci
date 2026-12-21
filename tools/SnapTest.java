import com.chessvision.ai.core.vision.*;
import java.io.*; import javax.imageio.ImageIO; import java.awt.image.BufferedImage;

/** Imprecise taps on the real phone frame, through the same three tries the app uses. */
public class SnapTest {
    static char[][] sq(String f){char[][]g=new char[8][8];String[]r=f.split(" ")[0].split("/");
        for(int i=0;i<8;i++){int c=0;for(char ch:r[i].toCharArray()){if(Character.isDigit(ch)){for(int k=0;k<ch-'0';k++)g[i][c++]='.';}else g[i][c++]=ch;}}return g;}
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        int w=img.getWidth(), h=img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0,0,w,h,null,0,w),w,h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        String truth = a[1];
        var auto = BoardDetector.INSTANCE.detect(luma);
        int[][] taps = {{0,0},{10,0},{-10,8},{15,-12},{20,0},{0,20},{-18,-16},{20,20},{-20,20},{25,-15},{-25,25},{30,0},{0,-25}};
        int ok = 0;
        for (int[] t : taps) {
            BoardQuad given = BoardQuad.Companion.square(48f + t[0], 224f + t[1], 476f);
            long t0 = System.nanoTime();
            var refined = BoardDetector.INSTANCE.refineFrom(luma, given);
            var clf = new PieceClassifier(new TemplateBank());
            RecognitionResult r = null; String which = "none"; BoardQuad used = refined;
            var tries = new java.util.ArrayList<Object[]>();
            tries.add(new Object[]{"refined", refined});
            tries.add(new Object[]{"tapped", given});
            if (auto != null) tries.add(new Object[]{"automatic", auto.getQuad()});
            for (Object[] c : tries) {
                r = BoardReader.INSTANCE.read(luma, clf, null, (BoardQuad) c[1], null, false);
                if (r != null) { which = (String) c[0]; used = (BoardQuad) c[1]; break; }
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            int correct = 0;
            if (r != null) {
                char[][] g = sq(r.getBoard().getFen()), tr = sq(truth);
                for (int i=0;i<8;i++) for (int j=0;j<8;j++) if (g[i][j]==tr[i][j]) correct++;
            }
            if (correct == 64) ok++;
            System.out.printf("tap %+d,%+d -> %s %.0f,%.0f side %.0f | %d/64 in %d ms%n",
                t[0], t[1], which, used.getX0(), used.getY0(), used.getSideEstimate(), correct, ms);
        }
        System.out.println(ok + "/" + taps.length + " taps read 64/64");
    }
}
