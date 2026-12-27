package gem;

import java.util.Vector;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** The phone's pictures as tiles, newest first. */
final class Gallery extends Screen {
    private static final int COLUMNS = 3;
    private static final int FRAME = 4;      // thickness of the selection
    private static final int KEEP = 48;      // previews kept in memory
    private final GeminiMidlet app;
    private Vector items = new Vector();     // of Item
    private Vector shown = new Vector();     // of Item with a preview, oldest first
    private int selected;
    private int topRow;
    private String status = "Looking for files...";

    static final class Item {
        final String path;
        final String name;
        final String order;                  // sorts by date where the name tells it
        Image preview;
        boolean tried;                       // there is no preview to wait for

        Item(String folder, String name) {
            this.path = folder + name;
            this.name = name;
            this.order = order(folder, name);
        }

        /** Nokia cameras use names such as 22122008(001).jpg in folders such as 200812. */
        private static String order(String folder, String name) {
            String d = digits(name);
            if (d.length() >= 8) {
                int day = Integer.parseInt(d.substring(0, 2));
                int month = Integer.parseInt(d.substring(2, 4));
                String year = d.substring(4, 8);
                if (day >= 1 && day <= 31 && month >= 1 && month <= 12 && year.startsWith("20")) {
                    return year + d.substring(2, 4) + d.substring(0, 2) + d.substring(8);
                }
                if (d.startsWith("20")) {
                    return d;
                }
            }
            String f = digits(folder.substring(folder.lastIndexOf('/', folder.length() - 2) + 1));
            return (f.length() >= 6 ? f : "0") + " " + name;
        }

        private static String digits(String s) {
            StringBuffer b = new StringBuffer();
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) >= '0' && s.charAt(i) <= '9') {
                    b.append(s.charAt(i));
                }
            }
            return b.toString();
        }
    }

    Gallery(GeminiMidlet app, int textSize, boolean dark) {
        super(textSize, dark);
        this.app = app;
    }

    String head() {
        return "Choose a photo";
    }

    void setItems(Vector found) {
        items = found;
        setStatus(items.size() == 0 ? "Nothing found, try Folders" : "");
    }

    void setStatus(String s) {
        status = s;
        repaint();
    }

    Item selected() {
        return selected < items.size() ? (Item) items.elementAt(selected) : null;
    }

    int tileWidth() {
        return getWidth() / COLUMNS - 2 * FRAME;
    }

    int tileHeight() {
        return tileWidth() * 3 / 4;
    }

    private int lineHeight() {
        return font.getHeight() + 2;
    }

    private int rows() {
        return Math.max(1, (high() - lineHeight()) / (tileHeight() + 2 * FRAME));
    }

    /** The next tile on the screen that needs a preview, or null. */
    Item wanted() {
        int end = Math.min(items.size(), (topRow + rows()) * COLUMNS);
        for (int i = topRow * COLUMNS; i < end; i++) {
            Item t = (Item) items.elementAt(i);
            if (t.preview == null && !t.tried) {
                return t;
            }
        }
        return null;
    }

    void loaded(Item t, Image preview) {
        t.tried = true;
        t.preview = preview;
        if (preview != null) {
            shown.addElement(t);
            if (shown.size() > KEEP) {
                Item old = (Item) shown.elementAt(0);
                old.preview = null;
                old.tried = false;
                shown.removeElementAt(0);
            }
        }
        repaint();
    }

    void draw(Graphics g, int w, int h) {
        int tw = tileWidth();
        int th = tileHeight();
        g.setColor(colours[ChatCanvas.BG]);
        g.fillRect(0, 0, w, h);
        g.setFont(font);
        int end = Math.min(items.size(), (topRow + rows()) * COLUMNS);
        for (int i = topRow * COLUMNS; i < end; i++) {
            Item t = (Item) items.elementAt(i);
            int x = i % COLUMNS * (tw + 2 * FRAME);
            int y = (i / COLUMNS - topRow) * (th + 2 * FRAME);
            if (i == selected) {
                g.setColor(colours[ChatCanvas.ACCENT]);
                g.fillRect(x, y, tw + 2 * FRAME, th + 2 * FRAME);
            }
            g.setColor(colours[ChatCanvas.CODE_BG]);
            g.fillRect(x + FRAME, y + FRAME, tw, th);
            if (t.preview != null) {
                g.drawImage(t.preview, x + FRAME + (tw - t.preview.getWidth()) / 2,
                        y + FRAME + (th - t.preview.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
            } else {
                g.setColor(colours[ChatCanvas.MUTED]);
                g.drawString(t.tried ? "no preview" : "...", x + FRAME + tw / 2,
                        y + FRAME + (th - font.getHeight()) / 2, Graphics.TOP | Graphics.HCENTER);
            }
        }
        if (status.length() > 0) {
            g.setColor(colours[ChatCanvas.CODE_BG]);
            g.fillRect(0, h - lineHeight(), w, lineHeight());
            g.setColor(colours[ChatCanvas.ACCENT]);
            g.drawString(Text.fit(font, status, w - 4), 2, h - lineHeight() + 1, Graphics.TOP | Graphics.LEFT);
        } else if (selected() != null) {
            g.setColor(colours[ChatCanvas.TEXT]);
            String at = (selected + 1) + "/" + items.size();
            g.drawString(at, w - 2, h - lineHeight() + 1, Graphics.TOP | Graphics.RIGHT);
            g.drawString(Text.fit(font, selected().name, w - Text.width(font, at) - 10), 2,
                    h - lineHeight() + 1, Graphics.TOP | Graphics.LEFT);
        }
    }

    void pressed(int key) {
        int action = action(key);
        int to = selected;
        if (items.size() == 0) {
            return;
        }
        if (action == FIRE) {
            app.choose(this);
            return;
        } else if (action == LEFT) {
            to--;
        } else if (action == RIGHT) {
            to++;
        } else if (action == UP) {
            to -= COLUMNS;
        } else if (action == DOWN) {
            to += COLUMNS;
            if (to >= items.size() && selected / COLUMNS < (items.size() - 1) / COLUMNS) {
                to = items.size() - 1;       // the last row is shorter
            }
        }
        if (to >= 0 && to < items.size()) {
            selected = to;
            int row = selected / COLUMNS;
            topRow = Math.max(row - rows() + 1, Math.min(topRow, row));
            repaint();
            app.loadPreviews(this);
        }
    }

    /** Shrinks a picture to fit, averaging pixels. Smaller pictures stay as they are. */
    static Image fit(Image src, int maxW, int maxH) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (sw <= maxW && sh <= maxH) {
            return src;
        }
        int w = maxW;
        int h = sh * maxW / sw;
        if (h > maxH) {
            h = maxH;
            w = sw * maxH / sh;
        }
        w = Math.max(1, w);
        h = Math.max(1, h);
        int[] out = new int[w * h];
        int[] line = new int[sw];
        int[] r = new int[w];
        int[] g = new int[w];
        int[] b = new int[w];
        int[] n = new int[w];
        for (int y = 0; y < h; y++) {
            Thread.yield();
            for (int x = 0; x < w; x++) {
                r[x] = 0;
                g[x] = 0;
                b[x] = 0;
                n[x] = 0;
            }
            int to = Math.max(y * sh / h + 1, (y + 1) * sh / h);
            for (int sy = y * sh / h; sy < to; sy++) {
                src.getRGB(line, 0, sw, 0, sy, sw, 1);
                for (int sx = 0; sx < sw; sx++) {
                    int x = sx * w / sw;
                    int p = line[sx];
                    r[x] += p >> 16 & 255;
                    g[x] += p >> 8 & 255;
                    b[x] += p & 255;
                    n[x]++;
                }
            }
            for (int x = 0; x < w; x++) {
                out[y * w + x] = 0xFF000000 | r[x] / n[x] << 16 | g[x] / n[x] << 8 | b[x] / n[x];
            }
        }
        return Image.createRGBImage(out, w, h, false);
    }
}
