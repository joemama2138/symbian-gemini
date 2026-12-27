package gem;

import java.io.IOException;
import java.util.Hashtable;
import javax.microedition.io.ConnectionNotFoundException;
import javax.microedition.pki.CertificateException;

/** One question, with the further attempts it may need: another model, or a smaller photo. */
final class Request {
    /** How long the automatic choice leaves a model alone that was busy. */
    private static final long AVOID = 10 * 60 * 1000;
    private static final Hashtable AVOIDED = new Hashtable();   // model name to Long, the end

    private final GeminiMidlet app;
    private final Config cfg;
    private final Chat chat;
    private int level;
    /** The photo goes along with the question, because Google did not take it as a file. */
    private boolean inline;
    /** Until the app closes: Google took no files, so do not send each photo twice. */
    private static boolean noFiles;
    /** How far it is, for the bar at the top. */
    volatile Progress progress;
    /** Set when nothing more will happen. */
    volatile boolean over;
    /** The models to try, best first; null to use only one. */
    private final String[] models;
    private final boolean[] tried;

    /** The attempt in progress. */
    Net net = new Net();
    String model;
    /** Null after success. */
    String error;
    /** Whether a part of the answer is there. */
    private boolean answering;

    Request(GeminiMidlet app, Config cfg, Chat chat) {
        this.app = app;
        this.cfg = cfg;
        this.chat = chat;
        level = cfg.photoLevel;
        inline = noFiles && chat.last().photo != 0 && !chat.last().uploaded();
        models = cfg.auto ? cfg.models() : null;
        tried = models == null ? null : new boolean[models.length];
        model = models != null ? nextModel(models, tried) : cfg.model;
        progress = new Progress(uploads() || inline);
    }

    /** A photo is sent once. After that, questions only name its address at Google. */
    private boolean uploads() {
        Message last = chat.last();
        return last.photo != 0 && !last.uploaded() && !inline;
    }

    /** The model that a question would use now. */
    static String firstModel(Config cfg) {
        return cfg.auto ? nextModel(cfg.models(), new boolean[cfg.models().length]) : cfg.model;
    }

    /** The best model that was not tried yet, avoided ones last. Null when none is left. */
    private static String nextModel(String[] models, boolean[] tried) {
        long now = System.currentTimeMillis();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < tried.length; i++) {
                Long until = (Long) AVOIDED.get(models[i]);
                if (!tried[i] && (pass == 1 || until == null || until.longValue() < now)) {
                    tried[i] = true;
                    return models[i];
                }
            }
        }
        return null;
    }

    private static boolean modelFailed(Throwable e) {
        if (!(e instanceof Gemini.ApiException)) {
            return false;
        }
        int s = ((Gemini.ApiException) e).status;
        return s == 429 || s == 404 || s >= 500;
    }

    /** Whether a smaller photo may help: the connection broke, or the photo arrived damaged. */
    private boolean photoFailed(Throwable e) {
        if (net.timedOut() || e instanceof SecurityException || e instanceof CertificateException
                || e instanceof ConnectionNotFoundException) {
            return false;
        }
        if (e instanceof Gemini.ApiException) {
            // A damaged request gets no reason. With one, the file storage itself said no.
            Gemini.ApiException a = (Gemini.ApiException) e;
            return a.status == Gemini.DAMAGED || a.status == 400 && !keyRefused(e)
                    && (inline || !Gemini.gaveReason(a));
        }
        return e instanceof IOException && net.sent > 0 && (net.status <= 0 || net.status == 400);
    }

    private static boolean keyRefused(Throwable e) {
        return e.getMessage().indexOf("API key") >= 0;
    }

    /** Whether Google does not have, or does not show, a photo that was sent before. */
    private boolean filesRefused(Gemini.ApiException e) {
        if (e.status != 400 && e.status != 403 || !Gemini.about(e, "file")) {
            return false;
        }
        boolean any = false;
        for (int i = 0; i < chat.size(); i++) {
            any |= chat.get(i).fileUri != null;
            chat.get(i).fileUri = null;
        }
        // Another upload would only be refused again.
        inline = any && chat.last().photo != 0;
        return any;
    }

    private boolean levelRefused(Gemini.ApiException e) {
        return e.status == 400 && Gemini.about(e, "thinking") && Gemini.dropLevel(cfg, model);
    }

    /** Blocks until the answer is complete or nothing is left to try. The listener may be null. */
    void run(final Gemini.Listener listener) {
        final Message last = chat.last();
        while (true) {
            boolean upload = uploads();
            boolean carries = upload || inline;
            net.progress = progress;
            String next = null;
            String note = null;
            try {
                if (upload) {
                    Gemini.upload(net, cfg, last, level);
                    next = model;
                } else {
                    Gemini.ask(net, cfg, model, chat, inline, level, new Gemini.Listener() {
                        public void onText(String piece) {
                            if (!answering) {
                                answering = true;
                                progress.step(Progress.DONE);
                            }
                            if (listener != null) {
                                listener.onText(piece);
                            }
                        }
                    });
                }
                if (carries && level != cfg.photoLevel) {
                    cfg.photoLevel = level;
                    app.saveConfig();
                }
                if (!upload) {
                    return;
                }
            } catch (Throwable e) {
                error = describe(e, net);
                boolean api = e instanceof Gemini.ApiException;
                if (answering) {
                    // Part of the answer is there already.
                } else if (api && !upload && !keyRefused(e)
                        && (levelRefused((Gemini.ApiException) e)
                        || filesRefused((Gemini.ApiException) e))) {
                    next = model;
                } else if (carries && net.hurried && photoFailed(e)) {
                    // Once more in the same size, but with the pause.
                    Net.careful = true;
                    next = model;
                } else if (carries && level < Photo.SMALLEST && photoFailed(e)) {
                    next = model;
                    level++;
                    note = "Failed, trying a smaller photo...";
                } else if (upload && api && ((Gemini.ApiException) e).status > 0 && !keyRefused(e)) {
                    next = model;
                    inline = true;
                    noFiles = ((Gemini.ApiException) e).status != 429
                            && ((Gemini.ApiException) e).status != 500
                            && ((Gemini.ApiException) e).status != 503;
                    note = "Sending the photo another way...";
                } else if (models != null && !upload && modelFailed(e)) {
                    AVOIDED.put(model, new Long(System.currentTimeMillis() + AVOID));
                    next = nextModel(models, tried);
                    note = "Busy, trying " + next + "...";
                }
                if (next == null && carries && !api) {
                    error += " (photo size " + (level + 1) + ", " + net.sent + " bytes)";
                }
            }
            Net fresh = new Net();
            if (next == null || !app.replace(net, fresh)) {
                return;
            }
            net = fresh;
            model = next;
            if (uploads() || inline) {
                progress = new Progress(true);
            }
            error = null;
            if (note != null) {
                app.status(chat, note);
            }
        }
    }

    static String describe(Throwable e, Net net) {
        if (net.timedOut()) {
            return "No answer for two minutes. Check the connection and try again.";
        }
        if (e instanceof Gemini.ApiException) {
            return e.getMessage();
        }
        if (e instanceof SecurityException) {
            return "The phone refused the connection. " + Net.why(e);
        }
        if (e instanceof OutOfMemoryError) {
            return "The phone ran out of memory. Start a new chat.";
        }
        if (e instanceof ConnectionNotFoundException) {
            return "Cannot connect. " + Net.why(e);
        }
        if (e instanceof CertificateException) {
            return "Google's certificate was refused. Check the phone's date and time. "
                    + Net.why(e);
        }
        return "Connection failed. " + Net.why(e);
    }
}
