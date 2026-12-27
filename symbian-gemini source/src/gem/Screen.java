package gem;

import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/**
 * A canvas on the whole display. The phone shows no title and no key labels then,
 * so this draws both in the colours of the app, and the menu of the left key too.
 * Commands stay here: the phone would put its own menu on the softkeys otherwise.
 */
abstract class Screen extends Canvas {
    private static final int LEFT_KEY = -6;
    private static final int RIGHT_KEY = -7;
    private static final int PAD = 3;

    private final Vector commands = new Vector();   // in the order of their priority
    private CommandListener listener;
    private boolean open;                    // the menu
    private int chosen;
    private int first;                       // topmost entry on the screen
    int[] colours;                           // see ChatCanvas
    Font font;
    Font bold;
    /** Of the bar under the title, 0 to 1000, or -1 without one. */
    private int progress = -1;
    private static final int PROGRESS = 4;   // height of the bar
    private String clock = "";               // as it was painted

    Screen(int textSize, boolean dark) {
        look(textSize, dark);
        setFullScreenMode(true);
    }

    final void look(int textSize, boolean dark) {
        colours = ChatCanvas.COLORS[dark ? 1 : 0];
        int size = textSize == 2 ? Font.SIZE_LARGE : textSize == 1 ? Font.SIZE_MEDIUM : Font.SIZE_SMALL;
        font = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, size);
        bold = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, size);
    }

    // ---------------------------------------------------------- for the screens

    /** Paints everything between the two bars. */
    abstract void draw(Graphics g, int w, int h);

    abstract void pressed(int key);

    void repeated(int key) {
        if (action(key) != FIRE) {
            pressed(key);
        }
    }

    /** The text in the top bar. */
    abstract String head();

    /** Height without the bars. */
    final int high() {
        return Math.max(1, getHeight() - headHeight() - footHeight());
    }

    private int headHeight() {
        return bold.getHeight() + 2 * PAD;
    }

    private int footHeight() {
        return font.getHeight() + 2;
    }

    /** The game action of a key, 0 for keys without one. */
    final int action(int key) {
        try {
            return getGameAction(key);
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    final void setProgress(int p) {
        int old = progress;
        progress = p;
        if (p < 0 != old < 0) {
            repaint();
        } else if (p != old) {
            repaint(0, headHeight() - PROGRESS, getWidth(), PROGRESS);
        }
    }

    private void paintProgress(Graphics g, int w) {
        int y = headHeight() - PROGRESS;
        g.setColor(colours[ChatCanvas.SELECTED]);
        g.fillRect(0, y, w, PROGRESS);
        g.setColor(0xA8C7FA);           // light blue on both themes, unlike the page below it
        g.fillRect(0, y, w * progress / 1000, PROGRESS);
    }

    final void repaintClock() {
        if (!clock.equals(Clock.now())) {
            repaint();
        }
    }

    // ---------------------------------------------------------- commands

    public void addCommand(Command c) {
        if (commands.indexOf(c) >= 0) {
            return;
        }
        int i = 0;
        while (i < commands.size() && ((Command) commands.elementAt(i)).getPriority() <= c.getPriority()) {
            i++;
        }
        commands.insertElementAt(c, i);
        repaint();
    }

    public void removeCommand(Command c) {
        commands.removeElement(c);
        repaint();
    }

    public void setCommandListener(CommandListener l) {
        listener = l;
    }

    private static boolean leaves(Command c) {
        int type = c.getCommandType();
        return type == Command.BACK || type == Command.EXIT || type == Command.CANCEL;
    }

    /** The command of the right key, or null. */
    private Command right() {
        for (int i = 0; i < commands.size(); i++) {
            if (leaves((Command) commands.elementAt(i))) {
                return (Command) commands.elementAt(i);
            }
        }
        return null;
    }

    /** The commands of the left key. */
    private Vector left() {
        Vector v = new Vector();
        for (int i = 0; i < commands.size(); i++) {
            if (!leaves((Command) commands.elementAt(i))) {
                v.addElement(commands.elementAt(i));
            }
        }
        return v;
    }

    /** Does what choosing the command does. */
    final void run(Command c) {
        open = false;
        repaint();
        if (c != null && listener != null) {
            listener.commandAction(c, this);
        }
    }

    // ---------------------------------------------------------- keys

    protected final void keyPressed(int key) {
        Vector menu = left();
        if (key == RIGHT_KEY) {
            run(open ? null : right());
        } else if (key == LEFT_KEY) {
            if (open || menu.size() == 1) {
                run((Command) menu.elementAt(open ? chosen : 0));
            } else if (menu.size() > 0) {
                open = true;
                chosen = 0;
                first = 0;
                repaint();
            }
        } else if (!open) {
            pressed(key);
        } else if (key > '0' && key <= '9') {
            if (key - '1' < menu.size()) {
                run((Command) menu.elementAt(key - '1'));
            }
        } else {
            int action = action(key);
            if (action == FIRE) {
                run((Command) menu.elementAt(chosen));
            } else if (action == UP || action == DOWN) {
                chosen = (chosen + (action == UP ? menu.size() - 1 : 1)) % menu.size();
                repaint();
            }
        }
    }

    protected final void keyRepeated(int key) {
        if (key == LEFT_KEY || key == RIGHT_KEY) {
            return;
        }
        if (!open) {
            repeated(key);
        } else if (action(key) != FIRE) {
            keyPressed(key);
        }
    }

    protected void hideNotify() {
        open = false;
    }

    // ---------------------------------------------------------- painting

    protected final void paint(Graphics g) {
        int w = getWidth();
        if (progress >= 0 && g.getClipHeight() <= PROGRESS) {
            paintProgress(g, w);
            return;
        }
        int all = getHeight();
        int top = headHeight();
        int h = high();
        g.translate(0, top);
        g.setClip(0, 0, w, h);
        draw(g, w, h);
        g.translate(0, -top);
        g.setClip(0, 0, w, all);

        g.setColor(colours[ChatCanvas.BARS]);
        g.fillRect(0, 0, w, top);
        g.fillRect(0, top + h, w, all - top - h);
        g.setColor(0xFFFFFF);
        g.setFont(bold);
        clock = Clock.now();
        int left = w - 2 * PAD - Text.width(bold, clock);
        g.drawString(clock, w - PAD, PAD, Graphics.TOP | Graphics.RIGHT);
        g.drawString(Text.fit(bold, head(), left - 3 * PAD), 2 * PAD, PAD, Graphics.TOP | Graphics.LEFT);
        if (progress >= 0) {
            paintProgress(g, w);
        }
        Vector menu = left();
        Command right = right();
        g.setFont(font);
        g.drawString(open ? "Select" : menu.size() == 0 ? "" : menu.size() > 1 ? "Menu"
                : ((Command) menu.elementAt(0)).getLabel(), PAD, top + h + 1, Graphics.TOP | Graphics.LEFT);
        g.drawString(open ? "Close" : right == null ? "" : right.getLabel(), w - PAD, top + h + 1,
                Graphics.TOP | Graphics.RIGHT);
        if (open) {
            paintMenu(g, w, all - footHeight());
        }
    }

    private void paintMenu(Graphics g, int w, int bottom) {
        Vector menu = left();
        Font f = font;
        int rowH = f.getHeight() + 2 * PAD;
        int rows = Math.min(menu.size(), Math.max(1, (bottom - 4) / rowH));
        first = Math.max(chosen - rows + 1, Math.min(first, chosen));
        int wide = w / 2;
        for (int i = 0; i < menu.size(); i++) {
            wide = Math.max(wide, Text.width(f, label(menu, i)) + 4 * PAD);
        }
        wide = Math.min(wide, w);
        int y = bottom - rows * rowH - 4;
        g.setColor(colours[ChatCanvas.BARS]);
        g.fillRect(0, y, wide, rows * rowH + 4);
        g.setColor(colours[ChatCanvas.BG]);
        g.fillRect(2, y + 2, wide - 4, rows * rowH);
        g.setFont(f);
        for (int i = 0; i < rows; i++) {
            boolean on = first + i == chosen;
            if (on) {
                g.setColor(colours[ChatCanvas.BARS]);
                g.fillRect(2, y + 2 + i * rowH, wide - 4, rowH);
            }
            g.setColor(on ? 0xFFFFFF : colours[ChatCanvas.TEXT]);
            g.drawString(label(menu, first + i), 2 * PAD, y + 2 + i * rowH + PAD, Graphics.TOP | Graphics.LEFT);
        }
    }

    private static String label(Vector menu, int i) {
        return (i + 1) + "  " + ((Command) menu.elementAt(i)).getLabel();
    }
}
