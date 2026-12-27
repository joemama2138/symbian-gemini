package gem;

/**
 * Wakes the network before there is a question, with a small request to Google whose answer is not
 * needed. Its connection then stays open, so that the phone does not switch Wi-Fi off again.
 */
final class Warm {
    /** Without a key press for this long the network may sleep, to save the battery. */
    private static final int UNUSED = 150000;
    /** Google may have hung up after this long without a request. */
    private static final int STALE = 100000;

    private final Config cfg;
    private Net net;
    private long made;
    private long used;
    /** After the phone or its user refused. */
    private boolean off;

    Warm(Config cfg) {
        this.cfg = cfg;
    }

    /** Wakes the network unless it is awake. Returns at once. */
    synchronized void prepare() {
        long now = System.currentTimeMillis();
        used = now;
        if (off || cfg.apiKey.length() == 0 || net != null && now - made < STALE) {
            return;
        }
        final Net old = net;
        final Net n = new Net();
        net = n;
        made = now;
        final String model = Request.firstModel(cfg);
        new Thread() {
            public void run() {
                try {
                    Gemini.touch(n, cfg, model);
                } catch (SecurityException e) {
                    off = true;
                } catch (Throwable e) {
                    // A question will show what is wrong. Until then, do not try with every key.
                }
                if (old != null) {
                    old.close();
                }
                hold(n);
            }
        }.start();
    }

    /** Closes the connection when it was not needed for a while or another one took its place. */
    private void hold(Net n) {
        synchronized (this) {
            long left;
            while (net == n && (left = used + UNUSED - System.currentTimeMillis()) > 0) {
                try {
                    wait(left);
                } catch (InterruptedException e) {
                    break;
                }
            }
            if (net == n) {
                net = null;
            } else if (net != null) {
                // The newer one closes this one, once it is there itself.
                return;
            }
        }
        n.close();
    }

    /** Google was just reached in another way. */
    synchronized void reached() {
        made = System.currentTimeMillis();
    }

    synchronized void drop() {
        net = null;
        notifyAll();
    }
}
