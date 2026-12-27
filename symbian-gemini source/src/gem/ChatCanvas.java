package gem;

import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** Scrolling view of one chat. */
final class ChatCanvas extends Screen {
    // Colours, light then dark.
    static final int BG = 0;
    static final int TEXT = 1;
    private static final int USER_BG = 2;
    static final int CODE_BG = 3;
    static final int ACCENT = 4;
    static final int MUTED = 5;
    private static final int ERROR = 6;
    private static final int BAR_COLOR = 7;
    /** Bars of the photo picker; white text is readable on it. */
    static final int BARS = 8;
    /** Selected row of a menu, also under white text. */
    static final int SELECTED = 9;
    /** Around the chosen message. */
    private static final int OUTLINE = 10;
    static final int[][] COLORS = {
        { 0xffffff, 0x1f1f1f, 0xd3e3fd, 0xf0f4f9, 0x0b57d0, 0x5f6368, 0xb3261e, 0xc4c7c5,
            0x0842a0, 0x0b57d0, 0x0b57d0 },
        { 0x131314, 0xe3e3e3, 0x2d3a4f, 0x282a2c, 0xa8c7fa, 0x9aa0a6, 0xf2b8b5, 0x5f6368,
            0x1a3350, 0x2f62a8, 0x4d8dff },
    };
    private static final int PAD = 6;
    private static final int GAP = 8;
    private static final int BAR = 3;
    private static final int EDGE = 4;      // space for the outline of a message
    private static final int BOX_LINES = 3; // most lines the typing box grows to

    private static final String NO_THUMB = "[Photo]";

    private static final int PLAIN = 0;
    private static final int BOLD = 1;
    private static final int CODE = 2;

    private static final class Line {
        final String text;
        final int style;

        Line(String text, int style) {
            this.text = text;
            this.style = style;
        }
    }

    private static final class Block {
        Message message;
        String laidOut;
        Vector lines;
        int height;
    }

    private final GeminiMidlet app;
    private Chat chat = new Chat();
    private Vector blocks = new Vector();
    private final Font[] fonts = new Font[3];
    private int width = -1;
    private int scroll;
    private int total;
    private boolean follow = true;
    private int chosen = -1;                // message with the outline, or -1
    private int view = 1;                   // height of the messages in the last painting
    private final Typing typing = new Typing();
    private boolean photo;                  // one is attached to the text in the box
    private Image photoThumb;
    private Timer timer;
    private TimerTask blink;
    private String status;
    private String error;

    ChatCanvas(GeminiMidlet app, Config look) {
        super(look.textSize, look.dark);
        this.app = app;
        setLook(look.textSize, look.dark);
    }

    String head() {
        return chat.title();
    }

    synchronized void setLook(int size, boolean dark) {
        look(size, dark);
        int s = size == 2 ? Font.SIZE_LARGE : size == 1 ? Font.SIZE_MEDIUM : Font.SIZE_SMALL;
        fonts[PLAIN] = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, s);
        fonts[BOLD] = Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, s);
        fonts[CODE] = Font.getFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, s);
        blocks.removeAllElements();
        repaint();
    }

    synchronized void setChat(Chat c) {
        chat = c;
        chosen = -1;
        blocks.removeAllElements();
        follow = true;
        error = null;
        status = null;
        repaint();
    }

    /** Call after messages were added, removed or extended. */
    synchronized void changed() {
        repaint();
    }

    synchronized void showEnd() {
        chosen = -1;
        follow = true;
        repaint();
    }

    synchronized void setStatus(String s) {
        status = s;
        repaint();
    }

    synchronized void setError(String e) {
        error = e;
        follow = follow || e != null;
        repaint();
    }

    private void layout(int w) {
        if (w != width) {
            blocks.removeAllElements();
            width = w;
        }
        while (blocks.size() > chat.size()) {
            blocks.removeElementAt(blocks.size() - 1);
        }
        total = GAP;
        for (int i = 0; i < chat.size(); i++) {
            Message m = chat.get(i);
            Block b;
            if (i < blocks.size()) {
                b = (Block) blocks.elementAt(i);
            } else {
                b = new Block();
                blocks.addElement(b);
            }
            String t = m.text;
            if (b.message != m || b.laidOut != t) {
                b.message = m;
                b.laidOut = t;
                b.lines = !m.user ? markdown(t, w - 2 * PAD - BAR)
                        : t.length() == 0 ? new Vector() : plain(t, w - 4 * PAD);
                b.height = height(b.lines) + (m.user ? 2 * PAD : 0) + photoHeight(m);
            }
            total += b.height + GAP;
        }
    }

    /** Space above the text for an attached photo. */
    private int photoHeight(Message m) {
        if (m.photo == 0) {
            return 0;
        }
        Image i = m.thumbnail();
        return (i == null ? fonts[BOLD].getHeight() : i.getHeight())
                + (m.text.length() == 0 ? 0 : PAD);
    }

    private int height(Vector lines) {
        int h = 0;
        for (int i = 0; i < lines.size(); i++) {
            h += fonts[((Line) lines.elementAt(i)).style].getHeight();
        }
        return h;
    }

    private Vector plain(String t, int w) {
        Vector out = new Vector();
        int start = 0;
        while (start <= t.length()) {
            int nl = t.indexOf('\n', start);
            int end = nl < 0 ? t.length() : nl;
            wrap(out, clean(t.substring(start, end), false), PLAIN, w);
            start = end + 1;
        }
        return out;
    }

    /** Enough Markdown for chat answers: headings, bullets and code blocks. */
    private Vector markdown(String t, int w) {
        Vector out = new Vector();
        boolean code = false;
        int start = 0;
        while (start <= t.length()) {
            int nl = t.indexOf('\n', start);
            int end = nl < 0 ? t.length() : nl;
            String s = t.substring(start, end);
            start = end + 1;
            String trimmed = s.trim();
            if (trimmed.startsWith("```")) {
                code = !code;
                continue;
            }
            if (code) {
                wrap(out, clean(s, false), CODE, w);
                continue;
            }
            int hashes = 0;
            while (hashes < trimmed.length() && trimmed.charAt(hashes) == '#') {
                hashes++;
            }
            int style = PLAIN;
            if (hashes > 0 && hashes < trimmed.length() && trimmed.charAt(hashes) == ' ') {
                s = trimmed.substring(hashes + 1);
                style = BOLD;
            } else if (trimmed.startsWith("* ") || trimmed.startsWith("- ")) {
                s = s.substring(0, s.indexOf(trimmed)) + "\u2022 " + trimmed.substring(2);
            } else if (trimmed.length() > 4 && trimmed.startsWith("**") && trimmed.endsWith("**")
                    && trimmed.indexOf("**", 2) == trimmed.length() - 2) {
                style = BOLD;
            }
            wrap(out, clean(s, true), style, w);
        }
        return out;
    }

    /** Drops Markdown markers and characters the phone's font can only draw as boxes. */
    private static String clean(String s, boolean markers) {
        StringBuffer b = new StringBuffer(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0xd800 && c < 0xe000 || c == 0xfe0f || c == 0x200d || c == '\r') {
                continue;
            }
            if (markers && (c == '`'
                    || c == '*' && i + 1 < s.length() && s.charAt(i + 1) == '*')) {
                if (c == '*') {
                    i++;
                }
                continue;
            }
            if (c == '\t') {
                b.append("  ");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private void wrap(Vector out, String s, int style, int w) {
        int[] starts = Text.starts(fonts[style], s, w);
        for (int i = 0; i < starts.length; i++) {
            String line = Text.line(s, starts, i);
            int end = line.length();
            while (end > 0 && line.charAt(end - 1) == ' ') {
                end--;
            }
            out.addElement(new Line(line.substring(0, end), style));
        }
    }

    synchronized void draw(Graphics g, int w, int h) {
        int all = h;
        h -= paintBox(g, w, h);
        g.setClip(0, 0, w, h);
        g.setColor(colours[BG]);
        g.fillRect(0, 0, w, h);
        Font f = fonts[PLAIN];

        Vector foot = null;
        if (error != null) {
            foot = plain(error, w - 2 * PAD);
            while (foot.size() * f.getHeight() > h / 2) {
                foot.removeElementAt(foot.size() - 1);
            }
        }
        int footH = foot != null ? foot.size() * f.getHeight() + PAD
                : status != null ? f.getHeight() + PAD : 0;
        view = Math.max(1, h - footH);

        if (chat.size() == 0 && foot == null && status == null) {
            g.setFont(fonts[BOLD]);
            g.setColor(colours[ACCENT]);
            g.drawString("Gemini", w / 2, h / 3, Graphics.HCENTER | Graphics.TOP);
            g.setFont(f);
            g.setColor(colours[MUTED]);
            g.drawString("Type your question below", w / 2,
                    h / 3 + fonts[BOLD].getHeight() + 4, Graphics.HCENTER | Graphics.TOP);
            paintChoices(g, w, h, all);
            return;
        }

        layout(w);
        int max = Math.max(0, total - view);
        if (follow || scroll > max) {
            scroll = max;
        }
        if (scroll < 0) {
            scroll = 0;
        }

        g.setClip(0, 0, w, view);
        int y = GAP - scroll;
        for (int i = 0; i < blocks.size() && y < view; i++) {
            Block b = (Block) blocks.elementAt(i);
            if (y + b.height > 0) {
                drawBlock(g, b, y, w, view, i == chosen);
            }
            y += b.height + GAP;
        }
        if (total > view) {
            int bar = Math.max(12, view * view / total);
            g.setColor(colours[BAR_COLOR]);
            g.fillRect(w - 3, (view - bar) * scroll / max, 3, bar);
        }
        g.setClip(0, 0, w, h);

        if (footH > 0) {
            g.setFont(f);
            g.setColor(colours[CODE_BG]);
            g.fillRect(0, view, w, footH);
            g.setColor(colours[foot != null ? ERROR : ACCENT]);
            if (foot == null) {
                g.drawString(status, PAD, view + PAD / 2, Graphics.LEFT | Graphics.TOP);
            } else {
                for (int i = 0; i < foot.size(); i++) {
                    g.drawString(((Line) foot.elementAt(i)).text, PAD,
                            view + PAD / 2 + i * f.getHeight(), Graphics.LEFT | Graphics.TOP);
                }
            }
        }
        paintChoices(g, w, h, all);
    }

    private void drawBlock(Graphics g, Block b, int y, int w, int view, boolean outline) {
        int x = PAD;
        if (outline && !b.message.user) {
            outline(g, 3, y, w - BAR - 6, b.height);
        }
        if (b.message.user) {
            Image photo = b.message.photo == 0 ? null : b.message.thumbnail();
            int widest = photo != null ? photo.getWidth()
                    : b.message.photo != 0 ? fonts[BOLD].stringWidth(NO_THUMB) : 0;
            for (int i = 0; i < b.lines.size(); i++) {
                widest = Math.max(widest,
                        Text.width(fonts[PLAIN], ((Line) b.lines.elementAt(i)).text));
            }
            int bw = widest + 2 * PAD;
            x = w - PAD - BAR - bw;
            g.setColor(colours[USER_BG]);
            g.fillRoundRect(x, y, bw, b.height, 10, 10);
            if (outline) {
                outline(g, x, y, bw, b.height);
            }
            x += PAD;
            y += PAD;
            if (photo != null) {
                g.drawImage(photo, x, y, Graphics.LEFT | Graphics.TOP);
            } else if (b.message.photo != 0) {
                g.setFont(fonts[BOLD]);
                g.setColor(colours[ACCENT]);
                g.drawString(NO_THUMB, x, y, Graphics.LEFT | Graphics.TOP);
            }
            y += photoHeight(b.message);
        }
        for (int i = 0; i < b.lines.size() && y < view; i++) {
            Line l = (Line) b.lines.elementAt(i);
            Font f = fonts[l.style];
            int lh = f.getHeight();
            if (y + lh > 0) {
                if (l.style == CODE) {
                    g.setColor(colours[CODE_BG]);
                    g.fillRect(PAD - 3, y, w - 2 * PAD - BAR + 3, lh);
                }
                g.setFont(f);
                g.setColor(colours[l.style == BOLD ? ACCENT : TEXT]);
                g.drawString(l.text, x, y, Graphics.LEFT | Graphics.TOP);
            }
            y += lh;
        }
    }

    /** Two pixels thick, just outside the given area. */
    private void outline(Graphics g, int x, int y, int w, int h) {
        g.setColor(colours[OUTLINE]);
        g.drawRoundRect(x - 1, y - 1, w + 1, h + 1, 10, 10);
        g.drawRoundRect(x - 2, y - 2, w + 3, h + 3, 12, 12);
    }

    // ---- typing box, as in the messenger

    synchronized String text() {
        return typing.toString();
    }

    /** Takes text from the phone's editor, or clears the box after sending. */
    synchronized void setText(String s) {
        typing.set(s);
        repaint();
    }

    synchronized void finishTyping() {
        typing.finish();
        repaint();
    }

    /** The thumbnail may be null. */
    synchronized void setPhoto(boolean attached, Image thumb) {
        photo = attached;
        photoThumb = thumb == null ? null : Gallery.fit(thumb, 80, 40);
        repaint();
    }

    /** Paints the box at the bottom and returns its height. */
    private int paintBox(Graphics g, int w, int h) {
        Font f = fonts[PLAIN];
        int lineH = f.getHeight();
        String s = typing.toString();
        int textW = w - 2 * PAD - 4 - Text.width(f, "T9 ABC ");
        int[] starts = Text.starts(f, s, textW);
        int boxH = Math.min(starts.length, BOX_LINES) * lineH + 6;
        int y = h - boxH;
        int strip = !photo ? 0 : Math.max(2 * lineH, photoThumb == null ? 0 : photoThumb.getHeight()) + 6;
        if (photo) {
            int sy = y - strip;
            g.setColor(colours[USER_BG]);
            g.fillRect(0, sy, w, strip);
            int sx = PAD;
            if (photoThumb != null) {
                g.drawImage(photoThumb, PAD, sy + 3, Graphics.TOP | Graphics.LEFT);
                sx += photoThumb.getWidth() + PAD;
            }
            g.setFont(f);
            g.setColor(colours[TEXT]);
            g.drawString("Photo not sent yet", sx, sy + 3, Graphics.TOP | Graphics.LEFT);
            g.drawString(Text.fit(f, s.length() == 0 ? "Centre: send, C: remove"
                    : "Centre: send", w - sx - 2), sx, sy + 3 + lineH, Graphics.TOP | Graphics.LEFT);
        }
        g.setFont(f);
        g.setColor(colours[BG]);
        g.fillRect(0, y, w, boxH);
        g.setColor(colours[ACCENT]);
        g.drawRect(0, y, w - 1, boxH - 1);
        g.drawRect(1, y + 1, w - 3, boxH - 3);
        g.setColor(colours[MUTED]);
        if (s.length() == 0) {
            g.drawString("Ask Gemini", PAD + 2, y + 3, Graphics.TOP | Graphics.LEFT);
        }
        g.drawString(typing.mode(), w - PAD - 1, h - 3 - lineH, Graphics.TOP | Graphics.RIGHT);
        int at = starts.length - 1;
        while (starts[at] > typing.cursor()) {
            at--;
        }
        int first = Math.max(0, Math.min(at - BOX_LINES + 1, starts.length - BOX_LINES));
        g.setColor(colours[TEXT]);
        for (int i = first; i < starts.length && i < first + BOX_LINES; i++) {
            g.drawString(Text.line(s, starts, i), PAD, y + 3 + (i - first) * lineH,
                    Graphics.TOP | Graphics.LEFT);
        }
        int x = PAD + Text.width(f, s, starts[at], typing.cursor());
        int cy = y + 3 + (at - first) * lineH;
        int from = Math.max(starts[at], typing.pendingStart(System.currentTimeMillis()));
        if (from < typing.cursor()) {
            // This word or letter can still change.
            g.drawLine(x - Text.width(f, s, from, typing.cursor()), cy + lineH - 1, x, cy + lineH - 1);
        } else {
            g.drawLine(x, cy, x, cy + lineH - 1);
        }
        return boxH + strip;
    }

    /** The other T9 words, over the end of the messages. */
    private void paintChoices(Graphics g, int w, int bottom, int all) {
        String s = typing.choices();
        if (s.length() > 0) {
            Font f = fonts[PLAIN];
            int barH = f.getHeight() + 2;
            g.setColor(colours[USER_BG]);
            g.fillRect(0, bottom - barH, w, barH);
            g.setColor(colours[TEXT]);
            g.setFont(f);
            g.drawString(Text.fit(f, s, w - 4), 2, bottom - barH + 1, Graphics.TOP | Graphics.LEFT);
        }
        g.setClip(0, 0, w, all);
    }

    /** Shows the cursor again when the last typed letter can no longer change. */
    private void repaintLater() {
        if (timer == null) {
            timer = new Timer();
        }
        if (blink != null) {
            blink.cancel();
        }
        blink = new TimerTask() {
            public void run() {
                repaint();
            }
        };
        timer.schedule(blink, 1050);
    }

    // ---- keys

    private int top(int i) {
        int y = GAP;
        for (int k = 0; k < i; k++) {
            y += ((Block) blocks.elementAt(k)).height + GAP;
        }
        return y;
    }

    private int bottom(int i) {
        return top(i) + ((Block) blocks.elementAt(i)).height;
    }

    /** The lowest message that can be seen, or -1. */
    private int lowest() {
        int i = blocks.size() - 1;
        while (i > 0 && top(i) >= scroll + view) {
            i--;
        }
        return i;
    }

    private void scrollTo(int y, boolean down) {
        int max = Math.max(0, total - view);
        scroll = Math.max(0, Math.min(max, y));
        follow = down && scroll >= max;
        repaint();
    }

    /** Scrolls through the chosen message, then goes on to the next one. */
    private synchronized void choose(boolean down, int step) {
        if (blocks.size() != chat.size() || blocks.size() == 0) {
            return;                     // not painted yet
        }
        if (chosen < 0) {
            if (!down || scroll < total - view) {
                chosen = lowest();
            }
            repaint();
            return;
        }
        int above = scroll - top(chosen) + EDGE;
        int below = bottom(chosen) + EDGE - scroll - view;
        if (down && below > 0) {
            scrollTo(scroll + Math.min(step, below), true);
        } else if (!down && above > 0) {
            scrollTo(scroll - Math.min(step, above), false);
        } else if (down && chosen == blocks.size() - 1) {
            chosen = -1;
            scrollTo(total, true);
        } else if (down || chosen > 0) {
            chosen += down ? 1 : -1;
            above = scroll - top(chosen) + EDGE;
            below = bottom(chosen) + EDGE - scroll - view;
            boolean fits = bottom(chosen) - top(chosen) + 2 * EDGE <= view;
            int rest = Math.max(0, down ? below : above);
            int d = fits ? rest : Math.min(step, rest);
            scrollTo(down ? scroll + d : scroll - d, down);
        } else {
            scrollTo(0, false);
        }
    }

    private synchronized void page(boolean down) {
        int d = Math.max(1, view - fonts[PLAIN].getHeight());
        scrollTo(scroll + (down ? d : -d), down);
        if (blocks.size() == chat.size() && blocks.size() > 0) {
            chosen = lowest();
        }
    }

    /** The message with the outline, or null. */
    synchronized Message chosen() {
        return chosen >= 0 && chosen < chat.size() ? chat.get(chosen) : null;
    }

    void pressed(int key) {
        if (key == Typing.CLEAR && photo && text().length() == 0) {
            app.removePhoto();
            return;
        }
        boolean multitap = Typing.multitap;
        boolean typed;
        synchronized (this) {
            typed = typing.press(key, System.currentTimeMillis());
            if (typed) {
                chosen = -1;
            }
        }
        if (typed) {
            if (multitap != Typing.multitap) {
                app.saveConfig();
            }
            repaint();
            repaintLater();
            app.connectSoon();
            return;
        }
        boolean text = text().length() > 0;
        int a = key > 0 ? 0 : action(key);
        if (a == FIRE) {
            if (text || photo) {
                app.sendBox();
            } else if (chosen() != null) {
                app.showText();
            } else {
                app.write();
            }
        } else if (a == UP || a == DOWN) {
            choose(a == DOWN, 2 * fonts[PLAIN].getHeight());
        } else if (a == LEFT || a == RIGHT) {
            int way = a == LEFT ? -1 : 1;
            if (text) {
                synchronized (this) {
                    typing.move(way);
                }
                repaint();
            } else {
                page(a == RIGHT);
            }
        }
    }

    void repeated(int key) {
        if (key >= '0' && key <= '9') {
            synchronized (this) {
                typing.hold(key);
            }
            repaint();
        } else if (key == Typing.CLEAR) {
            if (text().length() > 0) {
                pressed(key);
            }
        } else if (key < 0) {
            int a = action(key);
            if (a == UP || a == DOWN) {
                choose(a == DOWN, 3 * fonts[PLAIN].getHeight());
            } else if (a != FIRE) {
                pressed(key);
            }
        }
    }
}
