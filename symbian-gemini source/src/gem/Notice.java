package gem;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** A picture, if there is one, with a few words under it. */
final class Notice extends Screen {
    private final String title;
    private final String text;
    private final Image image;

    Notice(String title, String text, Image image, Config look) {
        super(look.textSize, look.dark);
        this.title = title;
        this.text = text;
        this.image = image;
    }

    String head() {
        return title;
    }

    void draw(Graphics g, int w, int h) {
        g.setColor(colours[ChatCanvas.BG]);
        g.fillRect(0, 0, w, h);
        int[] starts = Text.starts(font, text, w - 16);
        int high = starts.length * font.getHeight() + (image == null ? 0 : image.getHeight() + 8);
        int y = Math.max(0, (h - high) / 2);
        if (image != null) {
            g.drawImage(image, w / 2, y, Graphics.TOP | Graphics.HCENTER);
            y += image.getHeight() + 8;
        }
        g.setFont(font);
        g.setColor(colours[ChatCanvas.TEXT]);
        for (int i = 0; i < starts.length; i++) {
            g.drawString(Text.line(text, starts, i), w / 2, y + i * font.getHeight(),
                    Graphics.TOP | Graphics.HCENTER);
        }
    }

    void pressed(int key) {
    }
}
