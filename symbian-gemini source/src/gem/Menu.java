package gem;

import java.util.Vector;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.Graphics;

/** A list on the whole screen in the colours of the app. The centre key runs its command. */
final class Menu extends Screen {
    private static final int PAD = 4;
    private final String title;
    private final Command command;
    private final Vector labels = new Vector();
    private final Vector values = new Vector();   // shown on the right, may be ""
    private int selected;
    private int first;

    Menu(String title, Command command, Config look) {
        super(look.textSize, look.dark);
        this.title = title;
        this.command = command;
    }

    String head() {
        return title;
    }

    void add(String label, String value) {
        if (labels.size() == 0) {
            addCommand(command);
        }
        labels.addElement(label);
        values.addElement(value);
        repaint();
    }

    int selected() {
        return selected;
    }

    void select(int i) {
        selected = Math.max(0, Math.min(i, labels.size() - 1));
        repaint();
    }

    String label(int i) {
        return (String) labels.elementAt(i);
    }

    int size() {
        return labels.size();
    }

    void draw(Graphics g, int w, int h) {
        int rowH = font.getHeight() + 2 * PAD;
        int rows = Math.max(1, h / rowH);
        first = Math.max(selected - rows + 1, Math.min(first, selected));
        g.setColor(colours[ChatCanvas.BG]);
        g.fillRect(0, 0, w, h);
        g.setFont(font);
        if (labels.size() == 0) {
            g.setColor(colours[ChatCanvas.MUTED]);
            g.drawString("Nothing here", w / 2, h / 3, Graphics.TOP | Graphics.HCENTER);
        }
        for (int i = first; i < labels.size() && i < first + rows; i++) {
            int y = (i - first) * rowH;
            boolean on = i == selected;
            if (on) {
                g.setColor(colours[ChatCanvas.SELECTED]);
                g.fillRect(0, y, w, rowH);
            }
            String value = Text.fit(font, (String) values.elementAt(i), w * 3 / 5);
            int right = w - 2 * PAD - Text.width(font, value);
            g.setColor(on ? 0xffffff : colours[ChatCanvas.MUTED]);
            g.drawString(value, right, y + PAD, Graphics.TOP | Graphics.LEFT);
            g.setColor(on ? 0xffffff : colours[ChatCanvas.TEXT]);
            g.drawString(Text.fit(font, label(i), right - 4 * PAD), 2 * PAD, y + PAD,
                    Graphics.TOP | Graphics.LEFT);
        }
    }

    void pressed(int key) {
        int n = labels.size();
        int a = action(key);
        if (n == 0) {
            return;
        }
        if (a == FIRE) {
            run(command);
        } else if (a == UP) {
            select((selected + n - 1) % n);
        } else if (a == DOWN) {
            select((selected + 1) % n);
        }
    }
}
