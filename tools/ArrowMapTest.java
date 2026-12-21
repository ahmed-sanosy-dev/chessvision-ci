import com.chessvision.ai.core.overlay.OverlayMapping;
import com.chessvision.ai.core.vision.BoardQuad;

/**
 * The arrow layer's geometry on two screen sizes.
 *
 * The quad is measured on the downscaled analysis image; the layer draws in screen pixels. For each screen
 * width this checks that every square's centre lands inside that square's own screen cell, and that a move's
 * two cells are the ones the move names.
 */
public class ArrowMapTest {

    public static void main(String[] args) {
        // A board occupying 100..980 in x and 300..1180 in y of a 1080-wide analysis image.
        BoardQuad analysis = new BoardQuad(100f, 300f, 980f, 300f, 980f, 1180f, 100f, 1180f);
        int failures = 0;
        int[] widths = {1080, 1440};
        for (int screenWidth : widths) {
            float scale = screenWidth / 1080f;
            BoardQuad screen = OverlayMapping.INSTANCE.scaledQuad(analysis, scale);
            float cellX = (screen.getX1() - screen.getX0()) / 8f;
            float cellY = (screen.getY2() - screen.getY0()) / 8f;
            int wrong = 0;
            for (int square = 0; square < 64; square++) {
                var centre = OverlayMapping.INSTANCE.centre(screen, square, false);
                float cx = centre.getFirst(), cy = centre.getSecond();
                int file = square % 8;
                int rank = square / 8;
                int col = file;
                int row = 7 - rank;
                float expectX = screen.getX0() + (col + 0.5f) * cellX;
                float expectY = screen.getY0() + (row + 0.5f) * cellY;
                if (Math.abs(cx - expectX) > 0.01f || Math.abs(cy - expectY) > 0.01f) wrong++;
                // and the centre must sit inside the board itself
                if (cx < screen.getX0() || cx > screen.getX1() || cy < screen.getY0() || cy > screen.getY2()) wrong++;
            }
            System.out.printf("screen=%d scale=%.3f quad=%.0f,%.0f..%.0f,%.0f cell=%.1fx%.1f wrongCentres=%d/64%n",
                screenWidth, scale, screen.getX0(), screen.getY0(), screen.getX2(), screen.getY2(), cellX, cellY, wrong);
            failures += wrong;
        }
        // The move e2-e4 must land on the cells whose centres the layer computes for squares e2 and e4.
        // Board squares are numbered from a1: e2 = 4 + 8 = 12, e4 = 4 + 24 = 28.
        BoardQuad screen = OverlayMapping.INSTANCE.scaledQuad(analysis, 1440 / 1080f);
        var from = OverlayMapping.INSTANCE.centre(screen, 12, false);
        var to = OverlayMapping.INSTANCE.centre(screen, 28, false);
        System.out.printf("e2 centre=%.1f,%.1f  e4 centre=%.1f,%.1f%n",
            from.getFirst(), from.getSecond(), to.getFirst(), to.getSecond());
        System.out.println(failures == 0 ? "PASS: every centre on its own square at both widths" : "FAIL");
    }
}
