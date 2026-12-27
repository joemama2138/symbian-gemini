package gem;

/** UTF-8 conversion that never throws; bad sequences become '?'. */
public final class Utf8 {
    private Utf8() {
    }

    public static byte[] encode(String s) {
        int n = s.length();
        byte[] b = new byte[n * 3];
        int o = 0;
        for (int i = 0; i < n; i++) {
            int c = s.charAt(i);
            if (c < 0x80) {
                b[o++] = (byte) c;
            } else if (c < 0x800) {
                b[o++] = (byte) (0xc0 | c >> 6);
                b[o++] = (byte) (0x80 | c & 63);
            } else if (c >= 0xd800 && c < 0xdc00 && i + 1 < n
                    && s.charAt(i + 1) >= 0xdc00 && s.charAt(i + 1) < 0xe000) {
                c = 0x10000 + ((c - 0xd800) << 10) + (s.charAt(++i) - 0xdc00);
                b[o++] = (byte) (0xf0 | c >> 18);
                b[o++] = (byte) (0x80 | c >> 12 & 63);
                b[o++] = (byte) (0x80 | c >> 6 & 63);
                b[o++] = (byte) (0x80 | c & 63);
            } else if (c >= 0xd800 && c < 0xe000) {
                b[o++] = (byte) '?';
            } else {
                b[o++] = (byte) (0xe0 | c >> 12);
                b[o++] = (byte) (0x80 | c >> 6 & 63);
                b[o++] = (byte) (0x80 | c & 63);
            }
        }
        byte[] r = new byte[o];
        System.arraycopy(b, 0, r, 0, o);
        return r;
    }

    public static String decode(byte[] b, int off, int len) {
        StringBuffer s = new StringBuffer(len);
        int end = off + len;
        while (off < end) {
            int c = b[off++] & 255;
            int more = c < 0x80 ? 0 : c >= 0xc2 && c < 0xe0 ? 1 : c >= 0xe0 && c < 0xf0 ? 2
                    : c >= 0xf0 && c < 0xf5 ? 3 : -1;
            if (more == 0) {
                s.append((char) c);
                continue;
            }
            int v = more < 0 ? 0 : c & (0x3f >> more);
            int k = 0;
            while (k < more && off + k < end && (b[off + k] & 0xc0) == 0x80) {
                v = v << 6 | b[off + k] & 63;
                k++;
            }
            if (more < 0 || k < more) {
                s.append('?');
                off += k;
                continue;
            }
            off += more;
            if (v >= 0x10000) {
                v -= 0x10000;
                s.append((char) (0xd800 + (v >> 10))).append((char) (0xdc00 + (v & 1023)));
            } else {
                s.append((char) v);
            }
        }
        return s.toString();
    }
}
