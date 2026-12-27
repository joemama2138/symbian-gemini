package gem;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Vector;

/** The T9 dictionary, and the words the user taught. tools/makedict.py explains the file. */
final class Words {
    private static final String ALPHA = "abcdefghijklmnopqrstuvwxyz'";
    private static final String KEYS = "22233344455566677778889999";
    private static final int APOSTROPHE = 26;   // has no key: "dont" gives "don't"
    private static final String STORE = "words";
    private static final int STEP = 32;      // words per index entry
    private static final int MOST = 12;      // choices offered for one word
    private static final int LEARNED = 300;
    private static final int COMPLETIONS = 3;   // longer words offered after those
    private static final int USUAL = 90;     // lowest rank of a word worth completing

    private static Words active;
    private static Vector learned = new Vector();   // of String, newest first

    private final byte[] data;
    private final int[] index;               // where every STEP-th word starts
    private final int[] pairs;               // sorted hashes, see before()

    private Words(byte[] data, int[] pairs) {
        this.data = data;
        this.pairs = pairs;
        int n = 0;
        for (int p = 0; p < data.length; p += (data[p] & 31) + 2) {
            n++;
        }
        index = new int[(n + STEP - 1) / STEP];
        n = 0;
        for (int p = 0; p < data.length; p += (data[p] & 31) + 2) {
            if (n % STEP == 0) {
                index[n / STEP] = p;
            }
            n++;
        }
    }

    /** Loads the dictionary. Takes a moment, so not on the UI thread. */
    static void load(Object app) {
        try {
            byte[] b = Store.readSingle(STORE);
            Vector v = new Vector();
            String[] s = b == null ? new String[0] : Store.strings(b);
            for (int i = 0; i < s.length; i++) {
                v.addElement(s[i]);
            }
            learned = v;
        } catch (Exception e) {
            learned = new Vector();
        }
        try {
            active = read(app, "/en.dic");
        } catch (Throwable t) {
            active = null;           // typing works without T9
        }
    }

    private static Words read(Object app, String name) throws IOException {
        InputStream raw = app.getClass().getResourceAsStream(name);
        DataInputStream in = new DataInputStream(raw);
        try {
            byte[] b = new byte[in.readInt()];
            for (int i = 0; i < b.length; i += 8192) {
                in.readFully(b, i, Math.min(8192, b.length - i));
                Thread.yield();              // let the screen go on
            }
            int[] pairs = new int[in.readInt()];
            for (int i = 0; i < pairs.length; i++) {
                pairs[i] = in.readInt();
            }
            return new Words(b, pairs);
        } finally {
            in.close();
        }
    }

    static boolean ready() {
        return active != null;
    }

    static boolean isLetter(char c) {
        c = Character.toLowerCase(c);
        return c >= 'a' && c <= 'z';
    }

    /** The word without apostrophes, which have no key. */
    static String letters(String word) {
        if (word.indexOf('\'') < 0) {
            return word;
        }
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < word.length(); i++) {
            if (word.charAt(i) != '\'') {
                b.append(word.charAt(i));
            }
        }
        return b.toString();
    }

    // ---------------------------------------------------------- search

    /**
     * Words typed with these keys, best first: learned ones, then the one that usually follows the
     * word before, then by how common they are. After them come longer words that start the same.
     * If there is no word of this length, the beginning of a longer one comes first, so that the
     * text looks right while a long word is typed.
     */
    static Vector find(String keys, String before) {
        Vector found = new Vector();
        Words w = active;
        if (w == null) {
            return found;
        }
        Vector more = new Vector();
        for (int i = 0; i < learned.size(); i++) {
            String s = (String) learned.elementAt(i);
            String l = letters(s);
            if (l.length() >= keys.length() && matches(l, keys)) {
                (l.length() == keys.length() ? found : more).addElement(s);
            }
        }
        int own = found.size();
        Top exact = new Top(MOST);
        Top start = new Top(1);
        Top longer = new Top(COMPLETIONS);
        w.search(keys, exact, start, longer);
        exact.addTo(found);
        for (int i = own + 1; i < found.size(); i++) {
            if (w.follows(before, (String) found.elementAt(i))) {
                Object s = found.elementAt(i);
                found.removeElementAt(i);
                found.insertElementAt(s, own);
                break;
            }
        }
        if (found.size() == 0) {
            if (more.size() > 0) {
                found.addElement(letters((String) more.elementAt(0)).substring(0, keys.length()));
            } else {
                start.addTo(found);
            }
        }
        if (keys.length() >= 3) {
            for (int i = 0; i < more.size() && i < COMPLETIONS; i++) {
                found.addElement(more.elementAt(i));
            }
            longer.addTo(found);
        }
        return found;
    }

    /** Whether this word is more usual after the word before than others with the same keys. */
    private boolean follows(String before, String word) {
        int h = (before + " " + word).toLowerCase().hashCode();
        int low = 0;
        int high = pairs.length - 1;
        while (low <= high) {
            int mid = low + high >> 1;
            if (pairs[mid] == h) {
                return true;
            }
            if (pairs[mid] < h) {
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return false;
    }

    /** Whether the word, given without apostrophes, starts with these keys. */
    private static boolean matches(String word, String keys) {
        for (int i = 0; i < keys.length(); i++) {
            int c = ALPHA.indexOf(Character.toLowerCase(word.charAt(i)));
            if (c < 0 || c == APOSTROPHE || KEYS.charAt(c) != keys.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private void search(String keys, Top exact, Top start, Top longer) {
        int low = 0;
        int high = index.length - 1;
        while (low < high) {                 // last entry that is before the keys
            int mid = (low + high + 1) / 2;
            if (compare(index[mid], keys) < 0) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        for (int p = index[low]; p < data.length; p += (data[p] & 31) + 2) {
            int c = compare(p, keys);
            if (c > 0) {
                break;
            }
            if (c < 0) {
                continue;
            }
            int rank = data[p + 1] & 255;
            if (codes(p, keys.length()) == (data[p] & 31)) {
                exact.add(this, p, 32, rank);
            } else {
                if (keys.length() < 3 && exact.size > 0) {
                    break;                   // too many words start with these
                }
                start.add(this, p, keys.length(), rank);
                if (rank >= USUAL) {
                    longer.add(this, p, 32, rank);
                }
            }
        }
    }

    /** How many codes of the word at p belong to its first n keys. */
    private int codes(int p, int n) {
        int len = data[p] & 31;
        int i = 0;
        while (i < len && (n > 0 || data[p + 2 + i] == APOSTROPHE)) {
            if (data[p + 2 + i] != APOSTROPHE) {
                n--;
            }
            i++;
        }
        return i;
    }

    /** Compares the keys of the word at p with keys; 0 if the word starts with them. */
    private int compare(int p, String keys) {
        int len = data[p] & 31;
        int at = p + 2;
        int end = at + len;
        for (int i = 0; i < keys.length(); i++, at++) {
            if (at < end && data[at] == APOSTROPHE) {
                at++;
            }
            if (at >= end) {
                return -1;
            }
            int d = KEYS.charAt(data[at]) - keys.charAt(i);
            if (d != 0) {
                return d;
            }
        }
        return 0;
    }

    /** The word at p, or its beginning, with its capitals. */
    private String word(int p, int keys) {
        int n = codes(p, keys);
        boolean whole = n == (data[p] & 31);
        StringBuffer b = new StringBuffer();
        for (int i = 0; i < n; i++) {
            char c = ALPHA.charAt(data[p + 2 + i]);
            if (whole || c != '\'') {
                b.append((data[p] & 64) != 0 || (data[p] & 32) != 0 && i == 0
                        ? Character.toUpperCase(c) : c);
            }
        }
        return b.toString();
    }

    /** The best few results of a search. */
    private static final class Top {
        private final String[] words;
        private final int[] ranks;
        int size;

        Top(int most) {
            words = new String[most];
            ranks = new int[most];
        }

        void add(Words w, int p, int keys, int rank) {
            if (size == words.length && rank <= ranks[size - 1]) {
                return;
            }
            String s = w.word(p, keys);
            for (int i = 0; i < size; i++) {
                if (words[i].equals(s)) {
                    if (ranks[i] >= rank) {
                        return;
                    }
                    size--;                  // take it out and insert it higher up
                    for (int k = i; k < size; k++) {
                        words[k] = words[k + 1];
                        ranks[k] = ranks[k + 1];
                    }
                    break;
                }
            }
            int i = size < words.length ? size++ : size - 1;
            while (i > 0 && ranks[i - 1] < rank) {
                words[i] = words[i - 1];
                ranks[i] = ranks[i - 1];
                i--;
            }
            words[i] = s;
            ranks[i] = rank;
        }

        void addTo(Vector v) {
            for (int i = 0; i < size && v.size() < MOST + COMPLETIONS; i++) {
                if (!v.contains(words[i])) {
                    v.addElement(words[i]);
                }
            }
        }
    }

    // ---------------------------------------------------------- learning

    /** Remembers a word that T9 did not offer first, so that it does next time. */
    static void learn(String word) {
        String l = letters(word);
        if (l.length() < 2 || l.length() > 24 || !ready()) {
            return;
        }
        StringBuffer keys = new StringBuffer();
        for (int i = 0; i < l.length(); i++) {
            if (!isLetter(l.charAt(i))) {
                return;
            }
            keys.append(KEYS.charAt(Character.toLowerCase(l.charAt(i)) - 'a'));
        }
        Vector now = find(keys.toString(), "");
        for (int i = 0; i < now.size(); i++) {
            if (((String) now.elementAt(i)).equalsIgnoreCase(word)) {
                if (i == 0) {
                    return;
                }
                word = (String) now.elementAt(i);   // with the capitals of the dictionary
            }
        }
        Vector v = new Vector();
        v.addElement(word);
        for (int i = 0; i < learned.size() && v.size() < LEARNED; i++) {
            if (!learned.elementAt(i).equals(word)) {
                v.addElement(learned.elementAt(i));
            }
        }
        learned = v;
        final String[] s = new String[v.size()];
        v.copyInto(s);
        new Thread() {
            public void run() {
                try {
                    synchronized (STORE) {
                        Store.writeSingle(STORE, Store.strings(s));
                    }
                } catch (Exception e) {
                    // kept until the app is closed
                }
            }
        }.start();
    }

    /** Frees over 600 KB, for decoding a photo. Typing goes on letter by letter until load(). */
    static void unload() {
        active = null;
    }
}
