package gem;

import javax.microedition.lcdui.Image;

/** Shrinks an Image and writes it as a baseline JPEG (4:2:0). MIDP has no encoder of its own. */
public final class Jpeg {
    private static final int[] ZIGZAG = {
        0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27,
        20, 13, 6, 7, 14, 21, 28, 35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51,
        58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63 };
    private static final int[] LUMA = {
        16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55, 14, 13, 16, 24, 40, 57, 69,
        56, 14, 17, 22, 29, 51, 87, 80, 62, 18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81,
        104, 113, 92, 49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99 };
    private static final int[] CHROMA = {
        17, 18, 24, 47, 99, 99, 99, 99, 18, 21, 26, 66, 99, 99, 99, 99, 24, 26, 56, 99, 99, 99, 99,
        99, 47, 66, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99,
        99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99, 99 };
    // The standard Huffman tables: 16 counts per code length, then the symbols, in hex.
    private static final String DC_Y = "00010501010101010100000000000000" + "000102030405060708090a0b";
    private static final String DC_C = "00030101010101010101010000000000" + "000102030405060708090a0b";
    private static final String AC_Y = "0002010303020403050504040000017d"
        + "01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25"
        + "262728292a3435363738393a434445464748494a535455565758595a636465666768696a737475767778797a83"
        + "8485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3"
        + "d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa";
    private static final String AC_C = "00020102040403040705040400010277"
        + "0001020311040521310612415107617113223281081442" + "91a1b1c109233352f0156272d10a162434e125f1"
        + "1718191a262728292a35363738393a434445464748494a535455565758595a636465666768696a737475767778"
        + "797a82838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8"
        + "c9cad2d3d4d5d6d7d8d9dae2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9fa";

    /** Scale of the results of the fast transform for each row and column, times 2^14. */
    private static final int[] AAN = { 16384, 22725, 21407, 19266, 16384, 12873, 8867, 4520 };

    private byte[] out = new byte[65536];
    private int size;
    /** Factors that divide by the quantisation, the scale of the transform and 2^18. */
    private final int[][] quant = new int[2][64];
    private final int[][] codes = new int[4][256];
    private final int[][] sizes = new int[4][256];
    private int thumbSide;                  // 0 for no thumbnail
    private Image thumb;
    private int bits;
    private int bitCount;
    private final int[] lastDc = new int[3];
    private final int[] block = new int[64];

    private Jpeg() {
    }

    public static byte[] encode(Image image, int maxSide, int quality) {
        return new Jpeg().run(image, maxSide, quality);
    }

    /**
     * The same, and at [1] a second JPEG with a longer side of thumbSide. It is made from the pixels
     * of the first, because reading them from a large Image again is slow.
     */
    public static byte[][] encodeTwo(Image image, int maxSide, int quality, int thumbSide) {
        Jpeg j = new Jpeg();
        j.thumbSide = thumbSide;
        byte[] b = j.run(image, maxSide, quality);
        return new byte[][] { b, encode(j.thumb, thumbSide, 70) };
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    private void write(int b) {
        if (size == out.length) {
            byte[] more = new byte[size * 2];
            System.arraycopy(out, 0, more, 0, size);
            out = more;
        }
        out[size++] = (byte) b;
    }

    private byte[] result() {
        byte[] b = new byte[size];
        System.arraycopy(out, 0, b, 0, size);
        return b;
    }

    private void u16(int v) {
        write(v >> 8);
        write(v);
    }

    private void huffman(int slot, int id, String table) {
        byte[] t = hex(table);
        u16(0xffc4);
        u16(3 + t.length);
        write(id);
        for (int i = 0; i < t.length; i++) {
            write(t[i]);
        }
        int code = 0;
        int k = 16;
        for (int len = 1; len <= 16; len++) {
            for (int i = 0; i < (t[len - 1] & 255); i++) {
                int symbol = t[k++] & 255;
                codes[slot][symbol] = code++;
                sizes[slot][symbol] = len;
            }
            code <<= 1;
        }
    }

    private byte[] run(Image image, int maxSide, int quality) {
        int sw = image.getWidth();
        int sh = image.getHeight();
        int w = sw;
        int h = sh;
        if (Math.max(sw, sh) > maxSide) {
            w = Math.max(1, sw >= sh ? maxSide : sw * maxSide / sh);
            h = Math.max(1, sh >= sw ? maxSide : sh * maxSide / sw);
        }

        u16(0xffd8);
        int scale = quality < 50 ? 5000 / quality : 200 - 2 * quality;
        for (int t = 0; t < 2; t++) {
            u16(0xffdb);
            u16(67);
            write(t);
            for (int i = 0; i < 64; i++) {
                int q = ((t == 0 ? LUMA : CHROMA)[ZIGZAG[i]] * scale + 50) / 100;
                q = Math.max(1, Math.min(255, q));
                int z = ZIGZAG[i];
                // The transform leaves its results 32 * AAN * AAN times too large.
                long d = (long) q * AAN[z >> 3] * AAN[z & 7];
                quant[t][z] = (int) (((1L << 41) + d / 2) / d);
                write(q);
            }
        }
        u16(0xffc0);
        u16(17);
        write(8);
        u16(h);
        u16(w);
        write(3);
        for (int i = 0; i < 3; i++) {
            write(i + 1);
            write(i == 0 ? 0x22 : 0x11);
            write(i == 0 ? 0 : 1);
        }
        huffman(0, 0x00, DC_Y);
        huffman(1, 0x10, AC_Y);
        huffman(2, 0x01, DC_C);
        huffman(3, 0x11, AC_C);
        u16(0xffda);
        u16(12);
        write(3);
        for (int i = 0; i < 3; i++) {
            write(i + 1);
            write(i == 0 ? 0x00 : 0x11);
        }
        write(0);
        write(63);
        write(0);

        // Rows are padded to whole 16-pixel units by repeating the last pixel.
        int pw = w + 15 & ~15;
        int hw = pw / 2;
        int[] yy = new int[pw * 16];
        int[] rgb = new int[pw * 16];
        int[] cb = new int[hw * 8];
        int[] cr = new int[hw * 8];
        // Each target pixel is the average of four source pixels in the area that it covers.
        boolean same = w == sw && h == sh;
        int[] xa = new int[w];
        int[] xb = new int[w];
        for (int x = 0; x < w; x++) {
            xa[x] = (4 * x + 1) * sw / (4 * w);
            xb[x] = (4 * x + 3) * sw / (4 * w);
        }
        // Rows that are close together are fetched at once: some phones are slow at each call.
        boolean band = sh < 4 * h;
        int[] src = new int[band ? sw * (16 * sh / h + 2) : 2 * sw];
        int side = Math.max(w, h);
        int tw = thumbSide == 0 ? 0 : Math.max(1, w * Math.min(thumbSide, side) / side);
        int th = thumbSide == 0 ? 0 : Math.max(1, h * Math.min(thumbSide, side) / side);
        int[] column = new int[tw > 0 ? w : 0];
        for (int x = 0; x < column.length; x++) {
            column[x] = 4 * (x * tw / w);
        }
        int[] sum = new int[4 * tw * th];    // red, green, blue and count for each pixel
        for (int top = 0; top < h; top += 16) {
            int first = (4 * top + 1) * sh / (4 * h);
            if (band) {
                int last = (4 * Math.min(top + 15, h - 1) + 3) * sh / (4 * h);
                image.getRGB(src, 0, sw, 0, first, sw, last - first + 1);
            }
            for (int r = 0; r < 16; r++) {
                int o = r * pw;
                if (top + r >= h) {
                    System.arraycopy(rgb, o - pw, rgb, o, pw);
                    continue;
                }
                int ya = (4 * (top + r) + 1) * sh / (4 * h);
                int yb = (4 * (top + r) + 3) * sh / (4 * h);
                if (band) {
                    ya = (ya - first) * sw;
                    yb = (yb - first) * sw;
                } else {
                    image.getRGB(src, 0, sw, 0, ya, sw, 1);
                    image.getRGB(src, sw, sw, 0, yb, sw, 1);
                    ya = 0;
                    yb = sw;
                }
                row(src, ya, yb, xa, xb, same, rgb, o);
                if (tw > 0 && ((top + r & 1) == 0 || h < 2 * th)) {
                    int line = (top + r) * th / h * tw * 4;
                    for (int x = 0; x < w; x += w < 2 * tw ? 1 : 2) {
                        int at = line + column[x];
                        int p = rgb[o + x];
                        sum[at] += p >> 16 & 255;
                        sum[at + 1] += p >> 8 & 255;
                        sum[at + 2] += p & 255;
                        sum[at + 3]++;
                    }
                }
                int edge = rgb[o + w - 1];
                for (int x = w; x < pw; x++) {
                    rgb[o + x] = edge;
                }
            }
            colours(rgb, pw, yy, cb, cr);
            for (int left = 0; left < pw; left += 16) {
                emit(yy, left, pw, 0, 0);
                emit(yy, left + 8, pw, 0, 0);
                emit(yy, left + 8 * pw, pw, 0, 0);
                emit(yy, left + 8 * pw + 8, pw, 0, 0);
                emit(cb, left / 2, hw, 1, 2);
                emit(cr, left / 2, hw, 2, 2);
            }
            Thread.yield();
        }
        if (tw > 0) {
            int[] small = new int[tw * th];
            for (int i = 0; i < small.length; i++) {
                int n = Math.max(1, sum[4 * i + 3]);
                small[i] = 0xff000000 | sum[4 * i] / n << 16 | sum[4 * i + 1] / n << 8 | sum[4 * i + 2] / n;
            }
            thumb = Image.createRGBImage(small, tw, th, false);
        }
        if (bitCount > 0) {
            put(0x7f, 7);
        }
        u16(0xffd9);
        return result();
    }

    /** Makes one target row from the source rows that start at ya and yb. */
    private static void row(int[] src, int ya, int yb, int[] xa, int[] xb, boolean same, int[] rgb,
            int o) {
        for (int x = 0; x < xa.length; x++) {
            int p = src[ya + xa[x]];
            if (same) {
                rgb[o + x] = p >>> 24 == 255 ? p : onWhite(p);
                continue;
            }
            int q = src[ya + xb[x]];
            int s = src[yb + xa[x]];
            int t = src[yb + xb[x]];
            if ((p & q & s & t) >>> 24 != 255) {
                p = onWhite(p);
                q = onWhite(q);
                s = onWhite(s);
                t = onWhite(t);
            }
            // Red and blue are added up in one number.
            int rb = (p & 0xff00ff) + (q & 0xff00ff) + (s & 0xff00ff) + (t & 0xff00ff) + 0x20002;
            int g = (p & 0xff00) + (q & 0xff00) + (s & 0xff00) + (t & 0xff00) + 0x200;
            rgb[o + x] = rb >> 2 & 0xff00ff | g >> 2 & 0xff00;
        }
    }

    /** Transparent parts of a PNG become white. */
    private static int onWhite(int c) {
        int a = c >>> 24;
        int r = 255 + ((c >> 16 & 255) - 255) * a / 255;
        int g = 255 + ((c >> 8 & 255) - 255) * a / 255;
        int b = 255 + ((c & 255) - 255) * a / 255;
        return r << 16 | g << 8 | b;
    }

    /** Converts 16 rows to brightness, and to colour at half the size. */
    private static void colours(int[] rgb, int pw, int[] yy, int[] cb, int[] cr) {
        int c = 0;
        for (int y = 0; y < 16; y += 2) {
            int o = y * pw;
            for (int x = 0; x < pw; x += 2, o += 2, c++) {
                int r = 0;
                int g = 0;
                int b = 0;
                for (int i = 0; i < 4; i++) {
                    int at = o + (i & 1) + (i >> 1) * pw;
                    int p = rgb[at];
                    int pr = p >> 16 & 255;
                    int pg = p >> 8 & 255;
                    int pb = p & 255;
                    yy[at] = (19595 * pr + 38470 * pg + 7471 * pb + 32768 >> 16) - 128;
                    r += pr;
                    g += pg;
                    b += pb;
                }
                cb[c] = -11056 * r - 21712 * g + 32768 * b + 131072 >> 18;
                cr[c] = 32768 * r - 27440 * g - 5328 * b + 131072 >> 18;
            }
        }
    }

    /** The 8-point transform of Arai, Agui and Nakajima on 8 numbers of the block. */
    private static void transform(int[] d, int i, int s) {
        int a0 = d[i] + d[i + 7 * s];
        int a7 = d[i] - d[i + 7 * s];
        int a1 = d[i + s] + d[i + 6 * s];
        int a6 = d[i + s] - d[i + 6 * s];
        int a2 = d[i + 2 * s] + d[i + 5 * s];
        int a5 = d[i + 2 * s] - d[i + 5 * s];
        int a3 = d[i + 3 * s] + d[i + 4 * s];
        int a4 = d[i + 3 * s] - d[i + 4 * s];

        int b0 = a0 + a3;
        int b3 = a0 - a3;
        int b1 = a1 + a2;
        int b2 = a1 - a2;
        d[i] = b0 + b1;
        d[i + 4 * s] = b0 - b1;
        int z1 = (b2 + b3) * 2896 >> 12;
        d[i + 2 * s] = b3 + z1;
        d[i + 6 * s] = b3 - z1;

        b0 = a4 + a5;
        b1 = a5 + a6;
        b2 = a6 + a7;
        int z5 = (b0 - b2) * 1567;
        int z2 = b0 * 2217 + z5 >> 12;
        int z4 = b2 * 5352 + z5 >> 12;
        int z3 = b1 * 2896 >> 12;
        int z11 = a7 + z3;
        int z13 = a7 - z3;
        d[i + 5 * s] = z13 + z2;
        d[i + 3 * s] = z13 - z2;
        d[i + s] = z11 + z4;
        d[i + 7 * s] = z11 - z4;
    }

    private void emit(int[] from, int o, int pw, int component, int table) {
        int[] block = this.block;
        for (int y = 0, p = 0; y < 8; y++, o += pw - 8) {
            for (int x = 0; x < 8; x++) {
                block[p++] = from[o++] << 2;     // two more bits for exact results
            }
        }
        for (int i = 0; i < 8; i++) {
            transform(block, 8 * i, 1);
        }
        for (int i = 0; i < 8; i++) {
            transform(block, i, 8);
        }
        int[] q = quant[table >> 1];
        for (int i = 0; i < 64; i++) {
            int v = block[i];
            // Rounds half away from zero. No division: the phone has none in hardware.
            block[i] = v >= 0 ? v * q[i] + 131072 >> 18 : -(131072 - v * q[i] >> 18);
        }
        int diff = block[0] - lastDc[component];
        lastDc[component] = block[0];
        int n = length(diff);
        put(codes[table][n], sizes[table][n]);
        value(diff, n);
        int run = 0;
        for (int i = 1; i < 64; i++) {
            int c = block[ZIGZAG[i]];
            if (c == 0) {
                run++;
                continue;
            }
            while (run > 15) {
                put(codes[table + 1][0xf0], sizes[table + 1][0xf0]);
                run -= 16;
            }
            n = length(c);
            put(codes[table + 1][run << 4 | n], sizes[table + 1][run << 4 | n]);
            value(c, n);
            run = 0;
        }
        if (run > 0) {
            put(codes[table + 1][0], sizes[table + 1][0]);
        }
    }

    private static int length(int v) {
        v = Math.abs(v);
        int n = 0;
        while (v > 0) {
            n++;
            v >>= 1;
        }
        return n;
    }

    private void value(int v, int n) {
        if (n > 0) {
            put((v < 0 ? v - 1 : v) & (1 << n) - 1, n);
        }
    }

    private void put(int v, int n) {
        bits = bits << n | v;
        bitCount += n;
        while (bitCount >= 8) {
            int b = bits >> bitCount - 8 & 255;
            write(b);
            if (b == 255) {
                write(0);
            }
            bitCount -= 8;
        }
        bits &= (1 << bitCount) - 1;
    }
}
