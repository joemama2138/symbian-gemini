package gem;

import java.io.IOException;
import java.util.Timer;
import java.util.TimerTask;
import java.util.Vector;
import javax.microedition.lcdui.Alert;
import javax.microedition.lcdui.AlertType;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextField;
import javax.microedition.midlet.MIDlet;
import javax.microedition.rms.RecordStoreException;

public final class GeminiMidlet extends MIDlet implements CommandListener {
    private static final int MAX_INPUT = 4000;

    private final Command write = new Command("Full editor", Command.SCREEN, 6);
    private final Command stop = new Command("Stop", Command.CANCEL, 1);
    private final Command retry = new Command("Try again", Command.SCREEN, 2);
    private final Command attach = new Command("Attach photo", Command.SCREEN, 3);
    private final Command detach = new Command("Remove photo", Command.SCREEN, 3);
    private final Command newChat = new Command("New chat", Command.SCREEN, 4);
    private final Command chats = new Command("Chats", Command.SCREEN, 5);
    private final Command copy = new Command("Open as text", Command.SCREEN, 7);
    private final Command settings = new Command("Settings", Command.SCREEN, 8);
    private final Command exit = new Command("Exit", Command.EXIT, 9);

    private final Command send = new Command("Send", Command.OK, 1);
    private final Command back = new Command("Back", Command.BACK, 9);
    private final Command open = new Command("Open", Command.ITEM, 1);
    private final Command delete = new Command("Delete", Command.SCREEN, 2);
    private final Command save = new Command("Save", Command.OK, 1);
    private final Command modelList = new Command("All models", Command.SCREEN, 2);
    private final Command change = new Command("Change", Command.OK, 1);
    private final Command standard = new Command("Use default", Command.SCREEN, 2);
    private final Command pick = new Command("Choose", Command.OK, 1);
    private final Command folders = new Command("Folders", Command.SCREEN, 2);
    private final Command use = new Command("Use", Command.OK, 1);
    private final Command choose = new Command("Choose", Command.ITEM, 1);

    private Display display;
    private ChatCanvas canvas;
    private Config cfg;
    private Chat chat = new Chat();
    Warm warm;

    private TextBox input;
    /** Photo chosen for the next message, or null. */
    private Photo photo;
    private Gallery gallery;
    private boolean loadingPreview;
    /** Files of one folder, or null while only the gallery is open. */
    private Menu picker;
    private String folder;
    /** Asks whether the picture is the right one. */
    private Notice confirmPhoto;
    private String photoFile;
    private Notice fileWait;
    /** Counts file jobs, so that a cancelled one cannot change the screen later. */
    private int fileJob;
    private TextBox textView;
    private Menu chatList;
    private Vector chatItems;
    private Alert confirm;
    private Chat doomed;
    private Menu settingsMenu;
    private Menu models;
    private TextBox editor;
    /** The setting that is in the editor. */
    private int editing;

    /** The request in progress, or null. Guarded by this. */
    private Net active;
    /** The question that the status and the bar at the top are about; null after Stop. */
    private volatile Request current;

    protected void startApp() {
        if (display != null) {
            return;
        }
        display = Display.getDisplay(this);
        cfg = Store.loadConfig();
        if (cfg == null) {
            cfg = new Config();
            // Lets the key be typed into the .jad on a PC instead of on the keypad.
            cfg.apiKey = property("Gemini-Key", "");
            String model = property("Gemini-Model", "");
            if (model.length() > 0) {
                cfg.model = model;
                cfg.auto = false;
            }
        }
        warm = new Warm(cfg);
        canvas = new ChatCanvas(this, cfg);
        canvas.setCommandListener(this);
        canvas.addCommand(send);
        canvas.addCommand(write);
        canvas.addCommand(attach);
        canvas.addCommand(newChat);
        canvas.addCommand(chats);
        canvas.addCommand(copy);
        canvas.addCommand(settings);
        setChat(chat);
        display.setCurrent(canvas);
        if (cfg.apiKey.length() == 0) {
            changeSetting(KEY);
        }
        loadWords();
        connectSoon();
        new Timer().schedule(new TimerTask() {
            public void run() {
                Displayable d = display.getCurrent();
                if (d instanceof Screen) {
                    ((Screen) d).repaintClock();
                }
            }
        }, 5000, 5000);
    }

    /** Loads the T9 dictionary in the background, unless they are there. */
    private void loadWords() {
        if (Words.ready()) {
            return;
        }
        Thread t = new Thread() {
            public void run() {
                Words.load(GeminiMidlet.this);
                Store.clean();
            }
        };
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private String property(String name, String fallback) {
        String v = getAppProperty(name);
        return v == null || v.trim().length() == 0 ? fallback : v.trim();
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        cancel();
        warm.drop();
    }

    private void setChat(Chat c) {
        chat = c;
        canvas.removeCommand(retry);
        canvas.setChat(c);
        setRightKey();
        Message last = c.last();
        if (last != null && last.user) {
            canvas.addCommand(retry);
        }
    }

    /** Back leads from a chat to a new one; there, the key leaves the app. */
    private void setRightKey() {
        boolean open = chat.size() > 0;
        canvas.removeCommand(open ? exit : back);
        canvas.addCommand(open ? back : exit);
    }

    private void alert(String title, String text, Displayable next) {
        Alert a = new Alert(title, text, null, AlertType.ERROR);
        a.setTimeout(Alert.FOREVER);
        display.setCurrent(a, next);
    }

    private synchronized boolean busy() {
        return active != null;
    }

    /** A question may follow soon, so be ready to send it. */
    void connectSoon() {
        if (!busy()) {
            warm.prepare();
        }
    }

    private void cancel() {
        Net n;
        synchronized (this) {
            n = active;
            active = null;
            current = null;
        }
        if (n != null) {
            n.close();
        }
    }

    // ---- writing and sending

    /** Opens the phone's own editor with the text of the box. */
    void write() {
        canvas.finishTyping();
        connectSoon();
        input = new TextBox("Message", null, Typing.MAX, TextField.ANY | TextField.INITIAL_CAPS_SENTENCE);
        String t = canvas.text();
        int most = input.getMaxSize();
        input.setString(t.length() > most ? t.substring(0, most) : t);
        input.addCommand(send);
        input.addCommand(back);
        input.setCommandListener(this);
        display.setCurrent(input);
    }

    private void setPhoto(Photo p) {
        photo = p;
        canvas.setPhoto(p != null, p == null || p.thumb == null ? null : Photo.decode(p.thumb));
        if (p == null) {
            canvas.removeCommand(detach);
        } else {
            canvas.addCommand(detach);
            connectSoon();
        }
    }

    void removePhoto() {
        setPhoto(null);
    }

    void sendBox() {
        canvas.finishTyping();
        send(canvas.text().trim());
    }

    private void send(String text) {
        if (text.length() == 0 && photo == null) {
            return;
        }
        if (busy()) {
            canvas.setStatus("Press Stop first");
            return;
        }
        if (cfg.apiKey.length() == 0) {
            changeSetting(KEY);
            return;
        }
        Message m = new Message(true, text);
        if (photo != null) {
            try {
                m.photo = Store.addPhoto(photo.data);
            } catch (RecordStoreException e) {
                alert("Photo", "There is not enough phone memory for the photo. Delete some chats"
                        + " and try again.", canvas);
                return;
            }
            m.photoIsPng = photo.png;
            m.thumb = photo.thumb;
            setPhoto(null);
        }
        canvas.setText("");
        Message last = chat.last();
        if (last != null && last.user) {
            // The previous question was never answered; the new one replaces it.
            chat.messages.removeElementAt(chat.size() - 1);
            if (last.photo != 0) {
                Store.deletePhoto(last.photo);
            }
        }
        chat.messages.addElement(m);
        // Saved now, so that a photo in the store always belongs to a saved chat.
        persist(chat);
        display.setCurrent(canvas);
        request();
    }

    // ---- choosing a photo

    private int startFileJob(String text) {
        fileWait = new Notice("Attach photo", text, null, cfg);
        fileWait.addCommand(back);
        fileWait.setCommandListener(this);
        display.setCurrent(fileWait);
        return ++fileJob;
    }

    private void openGallery() {
        final Gallery g = new Gallery(this, cfg.textSize, cfg.dark);
        gallery = g;
        picker = null;
        loadingPreview = false;
        g.addCommand(pick);
        g.addCommand(folders);
        g.addCommand(back);
        g.setCommandListener(this);
        display.setCurrent(g);
        new Thread() {
            public void run() {
                try {
                    g.setItems(Files.all());
                    loadPreviews(g);
                } catch (Files.Refused e) {
                    g.setStatus(e.getMessage());
                } catch (Throwable e) {
                    g.setStatus(Net.why(e));
                }
            }
        }.start();
    }

    /** Loads the previews on the screen, one after the other. */
    void loadPreviews(final Gallery g) {
        synchronized (g) {
            if (g != gallery || loadingPreview || g.wanted() == null) {
                return;
            }
            loadingPreview = true;
        }
        new Thread() {
            public void run() {
                while (true) {
                    Gallery.Item t;
                    synchronized (g) {
                        t = g == gallery ? g.wanted() : null;
                        if (t == null) {
                            if (g == gallery) {
                                loadingPreview = false;
                            }
                            return;
                        }
                    }
                    Image i = null;
                    try {
                        i = Files.tile(t.path, g.tileWidth(), g.tileHeight(), Files.TILE_PIXELS);
                    } catch (Files.Refused e) {
                        // Stop here, or the phone asks for every photo.
                        g.setStatus(e.getMessage());
                        return;
                    } catch (Throwable e) {
                        // This one has no preview.
                    }
                    g.loaded(t, i);
                }
            }
        }.start();
    }

    void choose(Gallery g) {
        Gallery.Item t = g.selected();
        if (t != null) {
            confirmPhoto(t.path, t.name);
        }
    }

    /** Goes back to the folder list or the gallery, whichever the user came from. */
    private void showPicker() {
        display.setCurrent(picker != null ? (Displayable) picker : gallery);
    }

    private void closePicker() {
        fileJob++;
        gallery = null;
        picker = null;
        confirmPhoto = null;
    }

    private static String fileProblem(Throwable e) {
        return e instanceof SecurityException || e instanceof Files.Refused
                ? "The phone did not let the app read your files. Allow it when asked, or in the"
                        + " App. manager's settings for Gemini."
                : "That did not work. " + Net.why(e);
    }

    private void fileError(Throwable e) {
        alert("Attach photo", fileProblem(e), picker != null ? (Displayable) picker : gallery);
    }

    private void browse(final String where) {
        final int job = startFileJob("Reading the folder...");
        new Thread() {
            public void run() {
                String opened = where;
                Vector names = null;
                Throwable error = null;
                try {
                    try {
                        names = Files.list(opened);
                    } catch (Files.Refused e) {
                        throw e;
                    } catch (IOException e) {
                        if (picker != null || opened.length() == 0) {
                            throw e;
                        }
                        // No folder of pictures: start at the drives.
                        opened = "";
                        names = Files.list(opened);
                    }
                } catch (Throwable e) {
                    error = e;
                }
                if (job != fileJob) {
                    return;
                }
                if (names == null) {
                    fileError(error);
                } else {
                    showFolder(opened, names);
                }
            }
        }.start();
    }

    private void showFolder(String opened, Vector names) {
        Menu l = new Menu("Choose a photo", open, cfg);
        if (opened.length() > 0) {
            l.add("..", "");
        }
        for (int i = 0; i < names.size(); i++) {
            l.add((String) names.elementAt(i), "");
        }
        l.addCommand(back);
        l.setCommandListener(this);
        folder = opened;
        picker = l;
        display.setCurrent(l);
    }

    private void pickFromFolder(String name) {
        if (name.equals("..")) {
            browse(Files.above(folder));
        } else if (name.endsWith("/")) {
            browse((folder.length() == 0 ? "file:///" : folder) + name);
        } else {
            confirmPhoto(folder + name, name);
        }
    }

    private void confirmPhoto(final String file, final String name) {
        final int job = startFileJob("Reading the photo...");
        final int side = Math.min(160, canvas.getWidth() - 20);
        new Thread() {
            public void run() {
                Image preview = null;
                Throwable error = null;
                try {
                    preview = Files.tile(file, side, side, Files.PREVIEW_PIXELS);
                } catch (Throwable e) {
                    error = e;
                }
                if (job != fileJob) {
                    return;
                }
                if (error != null) {
                    fileError(error);
                    return;
                }
                Notice f = new Notice("Use this photo?", name, preview, cfg);
                f.addCommand(use);
                f.addCommand(back);
                f.setCommandListener(GeminiMidlet.this);
                photoFile = file;
                confirmPhoto = f;
                display.setCurrent(f);
            }
        }.start();
    }

    private void loadPhoto(final String url) {
        final int job = startFileJob("Preparing the photo. A big one can take a while...");
        new Thread() {
            public void run() {
                Photo p = null;
                Throwable error = null;
                try {
                    p = Photo.load(url, cfg.photoLevel);
                } catch (Throwable e) {
                    error = e;
                }
                loadWords();
                if (job != fileJob) {
                    return;
                }
                if (p == null) {
                    fileError(error);
                } else {
                    setPhoto(p);
                    closePicker();
                    display.setCurrent(canvas);
                }
            }
        }.start();
    }

    /** Takes the connection for one job, so that Stop can end it. False when another job runs. */
    synchronized boolean begin(Net net) {
        if (active != null) {
            return false;
        }
        active = net;
        return true;
    }

    /** The job goes on with another connection, unless it was stopped. */
    synchronized boolean replace(Net old, Net net) {
        if (active != old) {
            return false;
        }
        active = net;
        return true;
    }

    /** False when the job was stopped. */
    synchronized boolean end(Net net) {
        if (active != net) {
            return false;
        }
        active = null;
        return true;
    }

    void status(Chat c, String s) {
        if (c == chat) {
            canvas.setStatus(s);
        }
    }

    private void request() {
        final Chat c = chat;
        final Request r = new Request(this, cfg, c);
        if (!begin(r.net)) {
            r.net.close();
            return;
        }
        current = r;
        canvas.removeCommand(send);
        canvas.removeCommand(retry);
        canvas.addCommand(stop);
        setRightKey();
        canvas.setError(null);
        canvas.showEnd();
        new Thread() {
            public void run() {
                showProgress(c, r);
            }
        }.start();
        new Thread() {
            public void run() {
                ask(c, r);
            }
        }.start();
    }

    private static final String[] STEPS = { "Connecting...", "Sending photo...", "Waiting for Gemini..." };

    /** Moves the bar at the top until the answer begins or the request ends. */
    private void showProgress(Chat c, Request r) {
        Progress last = null;
        int step = -1;
        while (!r.over && current == r) {
            Progress p = r.progress;
            if (p != last) {
                last = p;
                step = -1;
            }
            int now = p.step();
            if (now == Progress.DONE) {
                break;
            }
            if (now != step) {
                step = now;
                // The locks keep this from replacing a status that was set later.
                synchronized (r) {
                    synchronized (p) {
                        if (!r.over && current == r && p.step() == now) {
                            status(c, p.photo ? STEPS[now] : "Gemini is thinking...");
                        }
                    }
                }
            }
            canvas.setProgress(c == chat ? p.value() : -1);
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                break;
            }
        }
        if (current == r || current == null) {
            canvas.setProgress(-1);
        }
    }

    private void ask(final Chat c, Request r) {
        final StringBuffer answer = new StringBuffer();
        final Message reply = new Message(false, "");
        r.run(new Gemini.Listener() {
            private long shown;

            public void onText(String piece) {
                answer.append(piece);
                if (chat != c) {
                    return;
                }
                long now = System.currentTimeMillis();
                // Each update lays the whole answer out again, so do not do it too often.
                if (now - shown > 500) {
                    reply.text = answer.toString();
                    if (c.last() != reply) {
                        c.messages.addElement(reply);
                        canvas.setStatus("Answering...");
                    }
                    canvas.changed();
                    shown = System.currentTimeMillis();
                }
            }
        });
        synchronized (r) {
            r.over = true;
        }
        boolean stopped = !end(r.net);
        if (r.error == null) {
            warm.reached();
        }
        connectSoon();
        if (answer.length() > 0) {
            reply.text = answer.toString();
            if (c.last() != reply) {
                c.messages.addElement(reply);
            }
        }
        String saveError = persist(c);
        if (chat != c || current != r && current != null) {
            return;
        }
        canvas.removeCommand(stop);
        canvas.addCommand(send);
        if (answer.length() == 0) {
            canvas.addCommand(retry);
        }
        canvas.setStatus(null);
        canvas.setError(stopped ? null : r.error != null ? r.error : saveError);
        canvas.changed();
        Text.save();
    }

    private String persist(Chat c) {
        c.updated = System.currentTimeMillis();
        try {
            Store.saveChat(c);
            return null;
        } catch (RecordStoreException e) {
            return "This chat could not be saved. The phone's memory may be full.";
        } catch (IOException e) {
            return "This chat could not be saved.";
        }
    }

    // ---- other screens

    private void showChats() {
        chatItems = Store.loadChats();
        chatList = new Menu("Chats", open, cfg);
        for (int i = 0; i < chatItems.size(); i++) {
            chatList.add(((Chat) chatItems.elementAt(i)).title(), "");
        }
        chatList.addCommand(back);
        if (chatItems.size() > 0) {
            chatList.addCommand(delete);
        }
        chatList.setCommandListener(this);
        display.setCurrent(chatList);
    }

    private void confirmDelete(Chat c) {
        doomed = c;
        confirm = new Alert("Delete chat?", c.title(), null, AlertType.CONFIRMATION);
        confirm.setTimeout(Alert.FOREVER);
        confirm.addCommand(delete);
        confirm.addCommand(back);
        confirm.setCommandListener(this);
        display.setCurrent(confirm);
    }

    private void deleteDoomed() {
        try {
            Store.deleteChat(doomed);
        } catch (RecordStoreException e) {
            alert("Chats", "The chat could not be deleted.", chatList);
            return;
        }
        if (doomed.id == chat.id) {
            setChat(new Chat());
        }
        showChats();
    }

    /** The chosen message, or the last one, in a text box to copy from. */
    void showText() {
        Message m = canvas.chosen();
        if (m == null) {
            m = chat.last();
        }
        if (m == null) {
            return;
        }
        String t = m.text;
        textView = new TextBox(m.user ? "Your message" : "Answer", null, Math.max(1, t.length()), TextField.ANY);
        int max = textView.getMaxSize();
        textView.setString(t.length() > max ? t.substring(0, max) : t);
        textView.addCommand(back);
        textView.setCommandListener(this);
        display.setCurrent(textView);
    }

    private static final String[] SIZES = { "Small", "Medium", "Large" };
    private static final String[] ANSWER_KINDS = { "Fast", "Balanced", "Thorough" };
    private static final String[] PHOTOS = { "Full", "Medium", "Small" };

    private static final int KEY = 0;
    private static final int MODEL = 1;
    private static final int INSTRUCTIONS = 2;
    private static final int THEME = 3;
    private static final int TEXT_SIZE = 4;
    private static final int PHOTO_SIZE = 5;
    private static final int SEARCH = 6;
    private static final int ANSWERS = 7;

    private void showSettings(int selected) {
        Menu m = new Menu("Settings", change, cfg);
        m.add("API key", cfg.apiKey.length() == 0 ? "missing" : "saved");
        m.add("Model", cfg.auto ? "Automatic" : cfg.model);
        m.add("Instructions", cfg.instructions == null ? "Default" : "Own");
        m.add("Theme", cfg.dark ? "Dark" : "Light");
        m.add("Text size", SIZES[cfg.textSize]);
        m.add("Photo size", PHOTOS[cfg.photoLevel]);
        m.add("Google Search", cfg.search ? "On" : "Off");
        m.add("Answers", ANSWER_KINDS[cfg.answers]);
        m.select(selected);
        m.addCommand(back);
        m.setCommandListener(this);
        settingsMenu = m;
        display.setCurrent(m);
    }

    private void changeSetting(int i) {
        if (i == KEY) {
            edit(KEY, "Gemini API key", cfg.apiKey, 200, TextField.ANY | TextField.NON_PREDICTIVE);
            return;
        } else if (i == MODEL) {
            showModels(null);
            return;
        } else if (i == INSTRUCTIONS) {
            edit(INSTRUCTIONS, "Instructions", cfg.instructions(), 2000, TextField.ANY);
            editor.addCommand(standard);
            return;
        } else if (i == THEME) {
            cfg.dark = !cfg.dark;
        } else if (i == TEXT_SIZE) {
            cfg.textSize = (cfg.textSize + 1) % SIZES.length;
        } else if (i == PHOTO_SIZE) {
            cfg.photoLevel = (cfg.photoLevel + 1) % PHOTOS.length;
        } else if (i == SEARCH) {
            cfg.search = !cfg.search;
        } else if (i == ANSWERS) {
            cfg.answers = (cfg.answers + 1) % ANSWER_KINDS.length;
        }
        canvas.setLook(cfg.textSize, cfg.dark);
        saveConfig();
        showSettings(i);
    }

    private void edit(int what, String title, String text, int max, int constraints) {
        editing = what;
        editor = new TextBox(title, null, max, constraints);
        int most = editor.getMaxSize();
        editor.setString(text.length() > most ? text.substring(0, most) : text);
        editor.addCommand(save);
        editor.addCommand(back);
        editor.setCommandListener(this);
        display.setCurrent(editor);
    }

    private void saveEdited() {
        String s = editor.getString().trim();
        if (editing == KEY) {
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) <= ' ' || s.charAt(i) > '~') {
                    alert("Settings", "The API key has a space or a special character in it.", editor);
                    return;
                }
            }
            if (s.length() == 0) {
                alert("Settings", "Enter your Gemini API key first. You get one at"
                        + " aistudio.google.com.", editor);
                return;
            }
            boolean had = cfg.apiKey.length() > 0;
            cfg.apiKey = s;
            saveConfig();
            if (!had) {
                display.setCurrent(canvas);
                return;
            }
        } else {
            cfg.instructions = s.equals(Config.INSTRUCTIONS) ? null : s;
            saveConfig();
        }
        showSettings(editing);
    }

    void saveConfig() {
        try {
            Store.saveConfig(cfg);
        } catch (Exception e) {
            canvas.setError("The settings could not be saved. The phone's memory may be full.");
        }
    }

    /** The automatic choice and the model in use, or all of Google's list. */
    private void showModels(Vector all) {
        Menu m = new Menu("Model", choose, cfg);
        m.add("Automatic", cfg.auto ? "in use" : "");
        if (all == null) {
            for (int i = 0; i < cfg.models().length; i++) {
                addModel(m, cfg.models()[i]);
            }
            boolean listed = false;
            for (int i = 0; i < m.size(); i++) {
                listed |= m.label(i).equals(cfg.model);
            }
            if (!listed) {
                addModel(m, cfg.model);
            }
            m.addCommand(modelList);
        } else {
            for (int i = 0; i < all.size(); i++) {
                addModel(m, (String) all.elementAt(i));
            }
        }
        m.addCommand(back);
        m.setCommandListener(this);
        models = m;
        display.setCurrent(m);
    }

    private void addModel(Menu m, String name) {
        boolean used = !cfg.auto && name.equals(cfg.model);
        m.add(name, used ? "in use" : "");
        if (used) {
            m.select(m.size() - 1);
        }
    }

    private void loadModels() {
        if (cfg.apiKey.length() == 0) {
            alert("Model", "Enter your API key first.", models);
            return;
        }
        final Net net = new Net();
        if (!begin(net)) {
            return;
        }
        Notice wait = new Notice("Model", "Asking Google which models your key can use...", null, cfg);
        wait.addCommand(stop);
        wait.setCommandListener(this);
        display.setCurrent(wait);
        new Thread() {
            public void run() {
                Vector v = null;
                String error = null;
                try {
                    v = Gemini.models(net, cfg);
                } catch (Throwable e) {
                    error = Request.describe(e, net);
                }
                if (!end(net)) {
                    return;
                }
                if (error != null || v.size() == 0) {
                    alert("Model", error != null ? error : "No models found.", models);
                } else {
                    showModels(v);
                }
            }
        }.start();
    }

    public void commandAction(Command c, Displayable d) {
        if (d == canvas) {
            if (c == send) {
                sendBox();
            } else if (c == write) {
                write();
            } else if (c == detach) {
                removePhoto();
            } else if (c == stop) {
                cancel();
            } else if (c == retry) {
                request();
            } else if (c == copy) {
                showText();
            } else if (c == exit) {
                cancel();
                notifyDestroyed();
            } else if (busy()) {
                canvas.setStatus("Press Stop first");
            } else if (c == attach) {
                openGallery();
            } else if (c == newChat || c == back) {
                removePhoto();
                setChat(new Chat());
            } else if (c == chats) {
                showChats();
            } else if (c == settings) {
                showSettings(MODEL);
            }
        } else if (d == input) {
            canvas.setText(input.getString());
            display.setCurrent(canvas);
            if (c == send) {
                sendBox();
            }
        } else if (d == chatList) {
            int i = chatList.selected();
            if (c == back) {
                display.setCurrent(canvas);
            } else if (c == delete) {
                confirmDelete((Chat) chatItems.elementAt(i));
            } else {
                setChat((Chat) chatItems.elementAt(i));
                display.setCurrent(canvas);
            }
        } else if (d == fileWait) {
            fileJob++;
            showPicker();
        } else if (d == gallery) {
            if (c == pick) {
                choose(gallery);
            } else if (c == folders) {
                browse(Files.gallery());
            } else {
                // Frees the previews.
                closePicker();
                display.setCurrent(canvas);
            }
        } else if (d == picker) {
            if (c == back) {
                picker = null;
                display.setCurrent(gallery);
            } else {
                pickFromFolder(picker.label(picker.selected()));
            }
        } else if (d == confirmPhoto) {
            if (c == use) {
                loadPhoto(photoFile);
            } else {
                showPicker();
            }
        } else if (d == confirm) {
            if (c == delete) {
                deleteDoomed();
            } else {
                display.setCurrent(chatList);
            }
        } else if (d == settingsMenu) {
            if (c == change) {
                changeSetting(settingsMenu.selected());
            } else {
                display.setCurrent(canvas);
            }
        } else if (d == editor) {
            if (c == save) {
                saveEdited();
            } else if (c == standard) {
                editor.setString(Config.INSTRUCTIONS);
            } else if (cfg.apiKey.length() == 0) {
                display.setCurrent(canvas);
            } else {
                showSettings(editing);
            }
        } else if (d == models) {
            if (c == modelList) {
                loadModels();
                return;
            }
            if (c == choose) {
                cfg.auto = models.selected() == 0;
                if (!cfg.auto) {
                    cfg.model = models.label(models.selected());
                }
                saveConfig();
            }
            showSettings(MODEL);
        } else if (d == textView) {
            display.setCurrent(canvas);
        } else if (c == stop) {
            cancel();
            display.setCurrent(models);
        }
    }
}
