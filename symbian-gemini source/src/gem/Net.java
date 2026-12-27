package gem;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.HttpConnection;
import javax.microedition.pki.CertificateException;

/** One request to the Gemini API over the phone's own HTTPS. */
public final class Net {
    static final String URL = "https://generativelanguage.googleapis.com";

    private static final int IDLE_LIMIT = 120000;
    private static final int PIECE = 2048;
    /** Length of the pause in slowStart. */
    static final int PAUSE = 3000;
    /** For this long after an answer the phone uses the same connection again. */
    private static final int REUSED = 60000;
    /** When Google last answered. */
    private static long answered;
    /** Set when a photo did not get through without the pause. */
    static boolean careful;
    /** Whether the pause was left out. */
    boolean hurried;

    /** Writes a request body piece by piece, so a photo is never held in memory as text. */
    public interface Body {
        void writeTo(OutputStream out) throws IOException;
    }

    private HttpConnection conn;
    private InputStream in;
    private boolean closed;
    private boolean timedOut;
    private long lastActivity;

    /** Stays open although nothing happens on it. */
    private boolean held;
    /** Is told how far the request is; may be null. */
    Progress progress;

    public int status;
    /** Bytes of the request body handed to the phone so far. */
    public int sent;

    private final byte[] buf = new byte[2048];
    private int pos;
    private int lim;

    /**
     * Sends the request and waits for the status; then use readLine or readAll. The type is
     * that of the body. A body with a photo is large, see slowStart.
     */
    public void open(String apiKey, String path, String type, Body body, final boolean large)
            throws IOException {
        touch();
        startWatchdog();
        HttpConnection h = (HttpConnection) Connector.open(URL + path);
        attach(h);
        h.setRequestMethod(body == null ? HttpConnection.GET : HttpConnection.POST);
        h.setRequestProperty("x-goog-api-key", apiKey);
        if (body != null) {
            h.setRequestProperty("Content-Type", type);
            if (large) {
                // Otherwise the phone may use chunked encoding.
                h.setRequestProperty("Content-Length", String.valueOf(length(body)));
            }
            send(h.openOutputStream(), body, large);
        }
        answer(h);
    }

    private void send(final OutputStream o, Body body, final boolean large) throws IOException {
        final int all = progress == null ? 0 : length(body);
        try {
            body.writeTo(new OutputStream() {
                public void write(int b) throws IOException {
                    write(new byte[] { (byte) b }, 0, 1);
                }

                public void write(byte[] b, int off, int len) throws IOException {
                    // A full 16 KB write becomes a record that servers refuse, see README.
                    while (len > 0) {
                        int n = Math.min(len, PIECE);
                        o.write(b, off, n);
                        off += n;
                        len -= n;
                        boolean first = sent < PIECE;
                        sent += n;
                        touch();
                        if (large && first) {
                            // The phone connects for the first piece.
                            step(Progress.SEND);
                        }
                        if (progress != null) {
                            progress.sent(sent, all);
                        }
                        if (large && first && sent >= PIECE) {
                            slowStart();
                        }
                    }
                }
            });
        } finally {
            o.close();
        }
    }

    private void step(int step) {
        if (progress != null) {
            progress.step(step);
        }
    }

    private void answer(HttpConnection h) throws IOException {
        step(Progress.WAIT);
        status = h.getResponseCode();
        touch();
        answered = System.currentTimeMillis();
        try {
            in = h.openInputStream();
        } catch (IOException e) {
            if (status < 400) {
                throw e;
            }
            // Some phones give no body with an error; the status is enough.
            in = new ByteArrayInputStream(new byte[0]);
        }
    }

    /**
     * Lets the server's session tickets arrive while nothing is being sent. The TLS mod repeats a
     * piece of the body when a ticket arrives in the middle of sending it, see README.
     */
    private synchronized void slowStart() throws IOException {
        long age = System.currentTimeMillis() - answered;
        if (!careful && age >= 0 && age < REUSED) {
            // The tickets came before that answer.
            hurried = true;
            return;
        }
        long end = System.currentTimeMillis() + PAUSE;
        long left;
        while (!closed && (left = end - System.currentTimeMillis()) > 0) {
            try {
                wait(left);
            } catch (InterruptedException e) {
                break;
            }
        }
        if (closed) {
            throw new IOException("Stopped");
        }
    }

    private static int length(Body body) throws IOException {
        final int[] n = new int[1];
        body.writeTo(new OutputStream() {
            public void write(int b) {
                n[0]++;
            }

            public void write(byte[] b, int off, int len) {
                n[0] += len;
            }
        });
        return n[0];
    }

    private int read() throws IOException {
        if (pos == lim) {
            // The phone may block until the whole buffer fills, which would hold back a streamed
            // answer, so ask only for what is already there.
            int n = in.read(buf, 0, Math.max(1, Math.min(buf.length, in.available())));
            if (n <= 0) {
                return -1;
            }
            touch();
            pos = 0;
            lim = n;
        }
        return buf[pos++] & 255;
    }

    /** Next line of the body without its line end, or null at the end. */
    public String readLine() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(512);
        int c;
        while ((c = read()) != '\n') {
            if (c < 0) {
                if (b.size() == 0) {
                    return null;
                }
                break;
            }
            if (c != '\r') {
                b.write(c);
            }
        }
        byte[] a = b.toByteArray();
        return Utf8.decode(a, 0, a.length);
    }

    public String readAll() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(1024);
        int c;
        while ((c = read()) >= 0) {
            b.write(c);
        }
        byte[] a = b.toByteArray();
        return Utf8.decode(a, 0, a.length);
    }

    /** Class and message of an exception, which is what tells the phone's refusals apart. */
    static String why(Throwable e) {
        String n = e.getClass().getName();
        n = n.substring(n.lastIndexOf('.') + 1);
        if (e instanceof CertificateException) {
            n += " " + ((CertificateException) e).getReason();
        }
        String m = e.getMessage();
        return m == null || m.length() == 0 ? n : n + ": " + m;
    }

    private synchronized void attach(HttpConnection c) throws IOException {
        conn = c;
        if (closed) {
            c.close();
            throw new IOException("Stopped");
        }
    }

    /** Ends the time limit, for a connection that is only kept open. */
    synchronized void hold() {
        held = true;
        notifyAll();
    }

    private synchronized void touch() {
        lastActivity = System.currentTimeMillis();
    }

    public boolean timedOut() {
        return timedOut;
    }

    /** Safe to call from any thread; a blocked read then fails, which is how Stop works. */
    public void close() {
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            notifyAll();
        }
        try {
            if (in != null) {
                in.close();
            }
        } catch (IOException ignored) {
            // Already going away.
        }
        try {
            if (conn != null) {
                conn.close();
            }
        } catch (IOException ignored) {
            // Already going away.
        }
    }

    private void startWatchdog() {
        new Thread() {
            public void run() {
                synchronized (Net.this) {
                    while (!closed) {
                        if (held) {
                            return;
                        }
                        long left = lastActivity + IDLE_LIMIT - System.currentTimeMillis();
                        if (left <= 0) {
                            timedOut = true;
                            break;
                        }
                        try {
                            Net.this.wait(left);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
                close();
            }
        }.start();
    }
}
