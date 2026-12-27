package gem;

import java.util.Vector;

public final class Chat {
    /** RMS record id, 0 until first saved. */
    public int id;
    public long updated;
    public final Vector messages = new Vector();

    public Message get(int i) {
        return (Message) messages.elementAt(i);
    }

    public int size() {
        return messages.size();
    }

    public Message last() {
        return size() == 0 ? null : get(size() - 1);
    }

    public String title() {
        if (size() == 0) {
            return "New chat";
        }
        String t = get(0).text.replace('\n', ' ').trim();
        if (t.length() == 0) {
            return "Photo";
        }
        return t.length() > 40 ? t.substring(0, 40) + "..." : t;
    }
}
