import com.chessvision.ai.core.vision.*;
import java.io.*;
import java.lang.reflect.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Walks the detector's own stages one at a time, so a null result can be pinned to the stage that killed it. */
public class DetectStages {
    static Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = BoardDetector.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(BoardDetector.INSTANCE, args);
    }
    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File(a[0]));
        int w = img.getWidth(), h = img.getHeight();
        LumaImage luma = LumaImage.Companion.fromArgb(img.getRGB(0, 0, w, h, null, 0, w), w, h);
        SyntheticTemplates.INSTANCE.load(new FileInputStream("app/src/main/assets/synthetic_templates.bin").readAllBytes());
        int factor = Math.max(1, Math.max(w, h) / 900);
        LumaImage work = luma.downscale(factor);
        Object coarse = call("coarseSearch", new Class<?>[]{LumaImage.class}, work);
        if (coarse == null) { System.out.println("coarseSearch -> null"); return; }
        BoardQuad q = ((BoardDetection) coarse).getQuad();
        System.out.println("coarse (work px) " + q);
        q = BoardQuad.Companion.square(q.getX0() * factor, q.getY0() * factor, q.getSideEstimate() * factor);
        System.out.println("coarse (full px) " + q);
        q = (BoardQuad) call("refine", new Class<?>[]{LumaImage.class, BoardQuad.class}, luma, q);
        System.out.println("refine   " + q);
        try {
            Object locked = call("gridLock", new Class<?>[]{LumaImage.class, BoardQuad.class}, luma, q);
            System.out.println("gridLock " + (locked == null ? "null" : locked.toString()));
        } catch (NoSuchMethodException e) {
            System.out.println("gridLock (not in this build)");
        }
        q = (BoardQuad) call("disambiguate", new Class<?>[]{LumaImage.class, BoardQuad.class}, luma, q);
        System.out.println("disambig " + q);
        BoardQuad fitted = (BoardQuad) call("fitGrid", new Class<?>[]{LumaImage.class, BoardQuad.class}, luma, q);
        System.out.println("fitGrid  " + (fitted == null ? "null" : fitted.toString()));
        BoardQuad use = fitted != null ? fitted : q;
        BoardDetector.BoardCheck check = BoardDetector.INSTANCE.checkBoard(luma, use);
        System.out.println("checkBoard ok=" + check.getOk() + " contrast=" + check.getContrast()
            + " consistency=" + check.getConsistency() + " reason=" + check.getReason());
        var colours = BoardDetector.INSTANCE.cellColours(luma, use);
        System.out.println("cellColours light=" + colours.getFirst() + " dark=" + colours.getSecond()
            + " diff=" + Math.abs(colours.getFirst() - colours.getSecond()));
    }
}
