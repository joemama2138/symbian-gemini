package gem;

import java.util.Hashtable;
import java.util.Vector;

/** Small JSON reader: objects are Hashtable, arrays are Vector, numbers stay as String. */
public final class Json {
    public static final Object NULL = new Object();

    private final String s;
    private int p;

    private Json(String s) {
        this.s = s;
    }

    public static Object parse(String text) {
        Json j = new Json(text);
        Object v = j.value(0);
        j.ws();
        if (j.p != text.length()) {
            throw new IllegalArgumentException("JSON: trailing data");
        }
        return v;
    }

    /** Child of an object by name, or null when o is not an object or has no such child. */
    public static Object get(Object o, String key) {
        return o instanceof Hashtable ? ((Hashtable) o).get(key) : null;
    }

    public static Object at(Object o, int i) {
        return o instanceof Vector && i < ((Vector) o).size() ? ((Vector) o).elementAt(i) : null;
    }

    public static String str(Object o, String key) {
        Object v = get(o, key);
        return v instanceof String ? (String) v : null;
    }

    public static void quote(StringBuffer b, String t) {
        b.append('"');
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c < 0x20 || c > 0x7e) {
                // Escaping everything outside ASCII keeps the request body one byte per char.
                String h = Integer.toHexString(c);
                b.append("\\u");
                for (int k = h.length(); k < 4; k++) {
                    b.append('0');
                }
                b.append(h);
            } else {
                b.append(c);
            }
        }
        b.append('"');
    }

    private char next() {
        if (p >= s.length()) {
            throw new IllegalArgumentException("JSON: unexpected end");
        }
        return s.charAt(p++);
    }

    private void ws() {
        while (p < s.length() && s.charAt(p) <= ' ') {
            p++;
        }
    }

    private void expect(char c) {
        ws();
        if (next() != c) {
            throw new IllegalArgumentException("JSON: expected " + c + " at " + (p - 1));
        }
    }

    private boolean accept(char c) {
        ws();
        if (p < s.length() && s.charAt(p) == c) {
            p++;
            return true;
        }
        return false;
    }

    private Object value(int depth) {
        if (depth > 40) {
            throw new IllegalArgumentException("JSON: too deep");
        }
        ws();
        char c = next();
        if (c == '{') {
            Hashtable h = new Hashtable();
            if (accept('}')) {
                return h;
            }
            do {
                expect('"');
                String k = string();
                expect(':');
                h.put(k, value(depth + 1));
            } while (accept(','));
            expect('}');
            return h;
        }
        if (c == '[') {
            Vector v = new Vector();
            if (accept(']')) {
                return v;
            }
            do {
                v.addElement(value(depth + 1));
            } while (accept(','));
            expect(']');
            return v;
        }
        if (c == '"') {
            return string();
        }
        int start = p - 1;
        while (p < s.length() && ",]} \t\r\n".indexOf(s.charAt(p)) < 0) {
            p++;
        }
        String w = s.substring(start, p);
        if (w.equals("true")) {
            return Boolean.TRUE;
        }
        if (w.equals("false")) {
            return Boolean.FALSE;
        }
        if (w.equals("null")) {
            return NULL;
        }
        if (c != '-' && (c < '0' || c > '9')) {
            throw new IllegalArgumentException("JSON: bad token");
        }
        return w;
    }

    private String string() {
        StringBuffer b = new StringBuffer();
        while (true) {
            char c = next();
            if (c == '"') {
                return b.toString();
            }
            if (c != '\\') {
                b.append(c);
                continue;
            }
            c = next();
            switch (c) {
            case 'n': b.append('\n'); break;
            case 't': b.append('\t'); break;
            case 'r': b.append('\r'); break;
            case 'b': b.append('\b'); break;
            case 'f': b.append('\f'); break;
            case 'u':
                int n = 0;
                for (int i = 0; i < 4; i++) {
                    int d = Character.digit(next(), 16);
                    if (d < 0) {
                        throw new IllegalArgumentException("JSON: bad escape");
                    }
                    n = n << 4 | d;
                }
                b.append((char) n);
                break;
            default: b.append(c);
            }
        }
    }
}
