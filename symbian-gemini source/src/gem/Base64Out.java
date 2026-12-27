package gem;

import java.io.IOException;
import java.io.OutputStream;

final class Base64Out {
    private static final String ABC =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    private Base64Out() {
    }

    static void write(OutputStream out, byte[] b) throws IOException {
        byte[] line = new byte[4096];
        int o = 0;
        for (int i = 0; i < b.length; i += 3) {
            int left = b.length - i;
            int v = (b[i] & 255) << 16 | (left > 1 ? (b[i + 1] & 255) << 8 : 0)
                    | (left > 2 ? b[i + 2] & 255 : 0);
            line[o++] = (byte) ABC.charAt(v >> 18);
            line[o++] = (byte) ABC.charAt(v >> 12 & 63);
            line[o++] = (byte) (left > 1 ? ABC.charAt(v >> 6 & 63) : '=');
            line[o++] = (byte) (left > 2 ? ABC.charAt(v & 63) : '=');
            if (o == line.length) {
                out.write(line, 0, o);
                o = 0;
            }
        }
        out.write(line, 0, o);
    }
}
