package gem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Vector;

/** The Gemini REST calls the app uses. */
public final class Gemini {
    /** Older messages beyond this many characters are not sent, to save data and time. */
    private static final int MAX_CONTEXT = 24000;
    /** Gemini looks only at the newest photos of a chat again. */
    private static final int MAX_PHOTOS = 4;
    /** With the smallest photos the whole request has to stay small, so little else is sent. */
    private static final int SMALL_CONTEXT = 1000;

    public interface Listener {
        void onText(String piece);
    }

    public static final class ApiException extends IOException {
        public final int status;

        ApiException(int status, String m) {
            super(m);
            this.status = status;
        }
    }

    /** Status of an ApiException for a photo that did not arrive as it was sent. */
    static final int DAMAGED = -1;

    private Gemini() {
    }

    private static void ascii(OutputStream out, StringBuffer b) throws IOException {
        out.write(Utf8.encode(b.toString()));
        b.setLength(0);
    }

    /** Index of the first message that is sent. */
    private static int first(Chat chat, int limit) {
        int first = chat.size() - 1;
        int total = chat.get(first).text.length();
        while (first > 0 && total + chat.get(first - 1).text.length() <= limit) {
            total += chat.get(--first).text.length();
        }
        // A conversation has to open with the user's turn.
        while (!chat.get(first).user) {
            first++;
        }
        return first;
    }

    /**
     * Photos are named by their address at Google. With inline, the one of the last message goes
     * along itself, in the size of the level.
     */
    static void writeRequest(OutputStream out, Config cfg, String model, Chat chat, boolean inline,
            int level) throws IOException {
        int first = first(chat, inline && level == Photo.SMALLEST ? SMALL_CONTEXT : MAX_CONTEXT);
        int firstPhoto = chat.size();
        for (int photos = 0; firstPhoto > first && photos < MAX_PHOTOS;) {
            if (chat.get(--firstPhoto).photo != 0) {
                photos++;
            }
        }
        StringBuffer b = new StringBuffer();
        b.append('{');
        if (cfg.instructions().length() > 0) {
            b.append("\"systemInstruction\":{\"parts\":[{\"text\":");
            Json.quote(b, cfg.instructions());
            b.append("}]},");
        }
        if (cfg.search) {
            b.append("\"tools\":[{\"google_search\":{}}],");
        }
        if (cfg.answers != Config.THOROUGH && thinks(model)) {
            // The newer 3.8 has no level below LOW.
            b.append("\"generationConfig\":{\"thinkingConfig\":{\"thinkingLevel\":\"")
                    .append(cfg.answers == Config.FAST && modelId(model).equals("gemini-3.6-flash")
                            ? "MINIMAL" : "LOW").append("\"}},");
        }
        b.append("\"contents\":[");
        for (int i = first; i < chat.size(); i++) {
            Message m = chat.get(i);
            if (i > first) {
                b.append(',');
            }
            b.append("{\"role\":\"").append(m.user ? "user" : "model").append("\",\"parts\":[");
            String text = m.text;
            byte[] photo = inline && m.photo != 0 && i == chat.size() - 1
                    ? photo(m.photo, level) : null;
            boolean file = photo == null && m.photo != 0 && i >= firstPhoto && m.uploaded();
            if (photo != null) {
                b.append("{\"inline_data\":{\"mime_type\":\"image/")
                        .append(isPng(photo) ? "png" : "jpeg").append("\",\"data\":\"");
                ascii(out, b);
                Base64Out.write(out, photo);
                b.append("\"}}");
            } else if (file) {
                b.append("{\"file_data\":{\"mime_type\":");
                Json.quote(b, m.fileType);
                b.append(",\"file_uri\":");
                Json.quote(b, m.fileUri);
                b.append("}}");
            } else if (m.photo != 0) {
                text = "[A photo was here that you cannot see any more.] " + text;
            }
            if (text.length() > 0) {
                if (photo != null || file) {
                    b.append(',');
                }
                b.append("{\"text\":");
                Json.quote(b, text);
                b.append('}');
            }
            b.append("]}");
            ascii(out, b);
        }
        b.append("]}");
        ascii(out, b);
    }

    /** Models that answered that they do not know the thinking level. */
    private static final Vector NO_LEVEL = new Vector();

    /** Whether to ask for little thinking. The lite models do even less by themselves. */
    private static boolean thinks(String model) {
        String m = modelId(model);
        return !NO_LEVEL.contains(m) && !m.startsWith("gemini-1") && !m.startsWith("gemini-2")
                && m.startsWith("gemini-") && m.indexOf("-lite") < 0;
    }

    /** Remembers that this model takes no thinking level. False when it got none. */
    static boolean dropLevel(Config cfg, String model) {
        if (cfg.answers == Config.THOROUGH || !thinks(model)) {
            return false;
        }
        NO_LEVEL.addElement(modelId(model));
        return true;
    }

    /** Sends the photo of a message to Google, which keeps it for the questions about it. */
    static void upload(Net net, Config cfg, Message m, int level) throws IOException {
        try {
            final byte[] b = photo(m.photo, level);
            if (b == null) {
                throw new ApiException(0, "The photo is gone from the phone's memory.");
            }
            String type = isPng(b) ? "image/png" : "image/jpeg";
            net.open(cfg.apiKey, "/upload/v1beta/files?uploadType=media", type, new Net.Body() {
                public void writeTo(OutputStream o) throws IOException {
                    o.write(b, 0, b.length);
                }
            }, true);
            checkStatus(net);
            Object file = Json.get(parse(net.readAll()), "file");
            String uri = Json.str(file, "uri");
            if (uri == null || "FAILED".equals(Json.str(file, "state"))) {
                throw new ApiException(500, "Google did not keep the photo.");
            }
            if (!sameHash(Json.str(file, "sha256Hash"), Sha256.of(b))) {
                throw new ApiException(DAMAGED, "The photo was damaged on the way.");
            }
            m.fileUri = uri;
            m.fileType = type;
            m.fileTime = System.currentTimeMillis();
        } finally {
            net.close();
        }
    }

    /** Google writes the hash as Base64 of its hex digits, or of its bytes. Others do not count. */
    static boolean sameHash(String theirs, byte[] hash) throws IOException {
        if (theirs == null || theirs.length() != 88 && theirs.length() != 44) {
            return true;
        }
        byte[] b = hash;
        if (theirs.length() == 88) {
            b = new byte[64];
            for (int i = 0; i < 64; i++) {
                b[i] = (byte) "0123456789abcdef".charAt(hash[i >> 1] >> 4 - 4 * (i & 1) & 15);
            }
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Base64Out.write(o, b);
        return theirs.equals(new String(o.toByteArray()));
    }

    private static boolean isPng(byte[] b) {
        return b.length > 1 && (b[0] & 255) == 0x89 && b[1] == 'P';
    }

    // The last shrunk photo: it is needed twice in a request, and again with each question.
    private static int shrunkId;
    private static int shrunkLevel;
    private static byte[] shrunk;

    private static synchronized byte[] photo(int id, int level) throws IOException {
        if (level > 0 && shrunkId == id && shrunkLevel == level) {
            return shrunk;
        }
        shrunk = null;
        shrunkId = 0;
        byte[] b = Store.loadPhoto(id);
        if (b == null || level == 0) {
            return b;
        }
        b = Photo.shrink(b, level);
        if (b == null) {
            throw new ApiException(0, "The connection did not take this photo, and the phone cannot"
                    + " make it smaller. Choose a smaller picture.");
        }
        shrunk = b;
        shrunkId = id;
        shrunkLevel = level;
        return b;
    }

    /** A request that costs nothing, only to reach Google. Leaves the connection open. */
    static void touch(Net net, Config cfg, String model) throws IOException {
        net.open(cfg.apiKey, "/v1beta/models/" + modelId(model) + "?fields=name", null, null, false);
        net.readAll();
        net.hold();
    }

    /**
     * Streams the answer to the last message into the listener. Net is passed in so it can be
     * closed. For inline and level see writeRequest.
     */
    public static void ask(Net net, final Config cfg, final String model, final Chat chat,
            final boolean inline, final int level, Listener out)
            throws IOException {
        try {
            net.open(cfg.apiKey, "/v1beta/models/" + modelId(model)
                    + ":streamGenerateContent?alt=sse", "application/json", new Net.Body() {
                        public void writeTo(OutputStream o) throws IOException {
                            writeRequest(o, cfg, model, chat, inline, level);
                        }
                    }, inline);
            checkStatus(net);
            boolean any = false;
            String reason = null;
            String line;
            while ((line = net.readLine()) != null) {
                if (!line.startsWith("data:")) {
                    continue;
                }
                Object o = parse(line.substring(5));
                if (Json.get(o, "error") != null) {
                    throw new ApiException(0, errorText(0, o));
                }
                String blocked = Json.str(Json.get(o, "promptFeedback"), "blockReason");
                if (blocked != null) {
                    reason = blocked;
                }
                Object cand = Json.at(Json.get(o, "candidates"), 0);
                String finish = Json.str(cand, "finishReason");
                if (finish != null) {
                    reason = finish;
                }
                Object parts = Json.get(Json.get(cand, "content"), "parts");
                for (int i = 0; Json.at(parts, i) != null; i++) {
                    Object part = Json.at(parts, i);
                    String t = Json.str(part, "text");
                    if (t != null && t.length() > 0 && Json.get(part, "thought") != Boolean.TRUE) {
                        any = true;
                        out.onText(t);
                    }
                }
            }
            if (!any) {
                throw new ApiException(0, "Gemini sent no text"
                        + (reason == null ? "." : " (" + reason + ")."));
            }
            if (reason == null) {
                throw new IOException("The connection was cut off");
            }
            if (!reason.equals("STOP")) {
                out.onText("\n[Stopped early: " + reason + "]");
            }
        } finally {
            net.close();
        }
    }

    /** Names of the models this key can chat with. */
    public static Vector models(Net net, Config cfg) throws IOException {
        try {
            net.open(cfg.apiKey, "/v1beta/models?pageSize=200"
                    + "&fields=models(name,supportedGenerationMethods)", null, null, false);
            checkStatus(net);
            Object list = Json.get(parse(net.readAll()), "models");
            Vector v = new Vector();
            for (int i = 0; Json.at(list, i) != null; i++) {
                Object m = Json.at(list, i);
                Object methods = Json.get(m, "supportedGenerationMethods");
                String name = Json.str(m, "name");
                if (name != null && methods instanceof Vector
                        && ((Vector) methods).contains("generateContent")) {
                    v.addElement(modelId(name));
                }
            }
            return v;
        } finally {
            net.close();
        }
    }

    private static String modelId(String m) {
        m = m.trim();
        return m.startsWith("models/") ? m.substring(7) : m;
    }

    private static Object parse(String s) throws IOException {
        try {
            return Json.parse(s);
        } catch (IllegalArgumentException e) {
            throw new IOException("Unexpected answer from the server");
        }
    }

    private static void checkStatus(Net net) throws IOException {
        if (net.status == 200) {
            return;
        }
        Object o = null;
        try {
            o = Json.parse(net.readAll());
        } catch (IllegalArgumentException notJson) {
            // Fall through to the plain status text.
        }
        throw new ApiException(net.status, errorText(net.status, o));
    }

    private static final String REFUSED = "The server refused the request.";

    static boolean gaveReason(ApiException e) {
        return !e.getMessage().startsWith(REFUSED);
    }

    /** Whether the server complained about this, or gave no reason at all. */
    static boolean about(ApiException e, String word) {
        String m = e.getMessage();
        return m.toLowerCase().indexOf(word) >= 0 || !gaveReason(e);
    }

    private static String errorText(int status, Object o) {
        Object err = Json.get(o instanceof Vector ? Json.at(o, 0) : o, "error");
        String m = Json.str(err, "message");
        String text = m == null ? REFUSED : m;
        if (status == 429) {
            text = "Usage limit reached. Wait a little or pick another model.\n" + text;
        } else if (status == 404) {
            text = "Model not found. Pick one in Settings > Model.\n" + text;
        } else if (status == 503) {
            text = "Gemini is busy. Try again soon.\n" + text;
        }
        return status == 0 ? text : text + " (" + status + ")";
    }
}
