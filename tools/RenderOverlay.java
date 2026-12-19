import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Renders the geometry of OverlayBoardLayer (same formulas, same colours) onto a real screenshot.
 *
 * This is a render of the drawing code on a photo, NOT a screenshot of the app running: there is no
 * Android device or emulator here. It exists to check that the arrow lands on the right squares.
 */
public class RenderOverlay {

    // Board corners as set by hand on this screenshot.
    static final float X0 = 53f, Y0 = 223f, X1 = 520f, Y1 = 690f;
    // What Stockfish answers for this position: bestmove g1f3, score cp 31, depth 19.
    static final String FROM = "g1", TO = "f3", SCORE = "+0.31", DEPTH = "19", FEN =
        "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";

    public static void main(String[] a) throws Exception {
        BufferedImage img = ImageIO.read(new File("/downloads/image-809e18e1.jpg"));
        BufferedImage out = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(0x202632));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        // Keep the actual board pixels, omit the old HUD baked into the supplied screenshot.
        g.drawImage(img, 0, 200, img.getWidth(), 710, 0, 200, img.getWidth(), 710, null);
        g.setColor(Color.WHITE);
        g.setFont(new Font("SansSerif", Font.BOLD, 19));
        g.drawString("Preview only | Not an Android screenshot", 20, 175);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        float stepX = (X1 - X0) / 8f, stepY = (Y1 - Y0) / 8f;
        int[] from = squareCentre(FROM, stepX, stepY);
        int[] to = squareCentre(TO, stepX, stepY);

        // tinted squares: from = #66FFB454, to = #663DDC97 (alpha 0x66)
        g.setColor(new Color(0xFF, 0xB4, 0x54, 0x66));
        g.fillRect(Math.round(from[0] - stepX / 2f), Math.round(from[1] - stepY / 2f), Math.round(stepX), Math.round(stepY));
        g.setColor(new Color(0x3D, 0xDC, 0x97, 0x66));
        g.fillRect(Math.round(to[0] - stepX / 2f), Math.round(to[1] - stepY / 2f), Math.round(stepX), Math.round(stepY));

        // arrow, same head maths as the overlay view
        float dx = to[0] - from[0], dy = to[1] - from[1];
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float ux = dx / len, uy = dy / len;
        float head = Math.max(stepX * 0.42f, 12f);
        float baseX = to[0] - ux * head, baseY = to[1] - uy * head;
        Path2D.Float path = new Path2D.Float();
        path.moveTo(to[0], to[1]);
        path.lineTo(baseX - uy * head * 0.45f, baseY + ux * head * 0.45f);
        path.lineTo(baseX + uy * head * 0.45f, baseY - ux * head * 0.45f);
        path.closePath();
        g.setStroke(new BasicStroke(5f));
        g.setColor(new Color(0x0B, 0x12, 0x20));
        g.drawLine(from[0], from[1], Math.round(baseX), Math.round(baseY));
        g.draw(path);
        g.setColor(new Color(0x3D, 0xDC, 0x97));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(from[0], from[1], Math.round(baseX), Math.round(baseY));
        g.fill(path);

        // HUD card, bottom of the frame, laid out like OverlayHudView
        int cardX = 20, cardY = 736, cardW = img.getWidth() - 40, cardH = 220;
        g.setColor(new Color(0x0B, 0x12, 0x20, 0xF2));
        g.fillRoundRect(cardX, cardY, cardW, cardH, 28, 28);
        g.setColor(new Color(0x3D, 0xDC, 0x97));
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.drawString("review   ChessVision", cardX + 24, cardY + 40);

        // evaluation bar
        int barX = cardX + 24, barY = cardY + 64, barW = 18, barH = 106;
        g.setColor(new Color(0x1B, 0x22, 0x30));
        g.fillRoundRect(barX, barY, barW, barH, 10, 10);
        float share = 0.5f + 31 / 1600f;
        int white = Math.round(barH * share);
        g.setColor(new Color(0xF7, 0xFA, 0xFF));
        g.fillRoundRect(barX, barY + barH - white, barW, white, 10, 10);

        g.setFont(new Font("SansSerif", Font.BOLD, 34));
        g.setColor(new Color(0xE9, 0xEE, 0xF6));
        g.drawString(SCORE, barX + 44, barY + 34);
        g.setFont(new Font("SansSerif", Font.PLAIN, 18));
        g.setColor(new Color(0x9A, 0xA7, 0xBC));
        g.drawString("depth " + DEPTH, barX + 44, barY + 62);
        g.setColor(new Color(0x3D, 0xDC, 0x97));
        g.setFont(new Font("SansSerif", Font.BOLD, 24));
        g.drawString("best " + FROM + TO, barX + 44, barY + 96);
        g.setColor(new Color(0x9A, 0xA7, 0xBC));
        g.setFont(new Font("SansSerif", Font.PLAIN, 15));
        g.drawString("last move e4 e5", barX + 44, barY + 122);
        g.setFont(new Font("SansSerif", Font.PLAIN, 13));
        g.drawString(FEN, cardX + 24, cardY + cardH - 8);

        ImageIO.write(out.getSubimage(0, 148, img.getWidth(), 829), "png", new File("/downloads/overlay-render.png"));
        System.out.println("wrote /downloads/overlay-render.png");
    }

    static int[] squareCentre(String name, float stepX, float stepY) {
        int file = name.charAt(0) - 'a';
        int rank = name.charAt(1) - '1';
        float col = file, row = 7 - rank;   // white at the bottom
        return new int[]{Math.round(X0 + (col + 0.5f) * stepX), Math.round(Y0 + (row + 0.5f) * stepY)};
    }
}
