package gem;

/**
 * How far a question is, for the bar at the top. The bytes of a photo are counted. For everything
 * else the phone does not tell how far it is, so the bar follows the time it took before.
 */
final class Progress {
    static final int CONNECT = 0;
    static final int SEND = 1;
    static final int WAIT = 2;
    static final int DONE = 3;

    /** Milliseconds that the steps took lately, for a photo and for text, which is one step. */
    private static final int[] PHOTO = { 8000, 8000, 12000 };
    private static final int[] TEXT = { 0, 0, 12000 };

    private final int[] usual;
    private final int[] share = new int[3];
    final boolean photo;
    private int step;
    private long since = System.currentTimeMillis();
    private int sent;
    private int total;
    private int shown;

    Progress(boolean photo) {
        this.photo = photo;
        usual = photo ? PHOTO : TEXT;
        System.arraycopy(usual, 0, share, 0, 3);
        step = photo ? CONNECT : WAIT;
    }

    /** Steps only go forward: the question after an upload belongs to the waiting. */
    synchronized void step(int next) {
        if (next <= step) {
            return;
        }
        long now = System.currentTimeMillis();
        int took = (int) Math.max(100, Math.min(60000, now - since));
        if (next == step + 1) {
            usual[step] = (usual[step] + took) / 2;
        }
        step = next;
        since = now;
    }

    synchronized int step() {
        return step;
    }

    synchronized void sent(int bytes, int of) {
        sent = bytes;
        total = of;
    }

    /** From 0 to 1000; never goes back. */
    synchronized int value() {
        if (step == DONE) {
            return 1000;
        }
        int done = 0;
        for (int i = 0; i < step; i++) {
            done += share[i];
        }
        long part;
        if (step == SEND && total > 0) {
            part = (long) share[SEND] * Math.min(sent, total) / total;
        } else {
            // Slows down towards the end of its part, and so never stands still.
            long t = System.currentTimeMillis() - since;
            long s = share[step];
            part = t * 10 < s * 7 ? t : s - s * s * 9 / 100 / Math.max(1, t - s * 4 / 10);
        }
        shown = Math.max(shown, (int) ((done + part) * 1000 / (share[0] + share[1] + share[2])));
        return shown;
    }
}
