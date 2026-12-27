package gem;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.lcdui.Image;

/** A picture ready to send: a JPEG of the chosen size, plus a thumbnail. */
public final class Photo {
    private static final int MAX_SIDE = 1024;
    private static final int THUMB_SIDE = 110;
    private static final int SMALL_FILE = 200 * 1024;
    /** Largest file sent as it is when the phone has too little memory to shrink it. */
    private static final int MAX_FILE = 3 * 1024 * 1024;

    static final int SMALLEST = 2;
    private static final int MEDIUM_SIDE = 640;
    private static final int MEDIUM_BYTES = 40 * 1024;
    /** 14 KB as Base64, which leaves 2 KB of a 16 KB record for text. */
    private static final int SMALL_BYTES = 10500;
    private static final int[] SMALL_SIDES = { 400, 320, 256, 200, 150 };

    public final byte[] data;
    public final boolean png;
    /** Small JPEG, or null when the picture could not be decoded. */
    public final byte[] thumb;

    private Photo(byte[] data, boolean png, byte[] thumb) {
        this.data = data;
        this.png = png;
        this.thumb = thumb;
    }

    /** Slow: reads the picture, and shrinks it for the level, see encode. */
    public static Photo load(String url, int level) throws IOException {
        FileConnection f = (FileConnection) Connector.open(url, Connector.READ);
        try {
            long size = f.fileSize();
            if (size <= 0) {
                throw new IOException("The file is empty");
            }
            Image image = open(f);
            if (image == null && Words.ready()) {
                // Usually out of memory, so try again without the T9 dictionary.
                Words.unload();
                System.gc();
                image = open(f);
            }
            byte[] thumb = null;
            if (image != null) {
                try {
                    if (level > 0 || size > SMALL_FILE
                            || Math.max(image.getWidth(), image.getHeight()) > MAX_SIDE) {
                        byte[][] two = encodeTwo(image, level);
                        return new Photo(two[0], false, two[1]);
                    }
                    thumb = Jpeg.encode(image, THUMB_SIDE, 70);
                } catch (OutOfMemoryError e) {
                    // The file itself can still be sent.
                    image = null;
                }
            }
            if (size > MAX_FILE) {
                throw new IOException("The picture is too big for the phone's memory");
            }
            byte[] b = new byte[(int) size];
            InputStream in = f.openInputStream();
            try {
                int off = 0;
                while (off < b.length) {
                    int n = in.read(b, off, b.length - off);
                    if (n < 0) {
                        throw new IOException("The file could not be read to the end");
                    }
                    off += n;
                }
            } finally {
                in.close();
            }
            boolean png = b.length > 4 && (b[0] & 255) == 0x89 && b[1] == 'P';
            boolean jpeg = b.length > 4 && (b[0] & 255) == 0xff && (b[1] & 255) == 0xd8;
            if (!png && !jpeg) {
                throw new IOException("This is not a JPEG or PNG picture");
            }
            return new Photo(b, png, thumb);
        } finally {
            f.close();
        }
    }

    /** The decoded picture, or null; the file itself can still be sent then. */
    private static Image open(FileConnection f) {
        try {
            InputStream in = f.openInputStream();
            try {
                return Image.createImage(in);
            } finally {
                in.close();
            }
        } catch (SecurityException e) {
            throw e;
        } catch (Throwable tooBigOrOdd) {
            return null;
        }
    }

    /**
     * The picture as a JPEG for a level: 0 is large, 1 is medium, and SMALLEST fits into one TLS
     * record together with a short question.
     */
    static byte[] encode(Image image, int level) {
        return encodeTwo(image, level)[0];
    }

    /** The same with a thumbnail at [1]. */
    static byte[][] encodeTwo(Image image, int level) {
        if (level == 0) {
            return Jpeg.encodeTwo(image, MAX_SIDE, 78, THUMB_SIDE);
        }
        if (level == 1) {
            return Jpeg.encodeTwo(image, MEDIUM_SIDE, 60, THUMB_SIDE);
        }
        byte[][] b = Jpeg.encodeTwo(image, SMALL_SIDES[0], 50, THUMB_SIDE);
        for (int i = 1; i < SMALL_SIDES.length && b[0].length > SMALL_BYTES; i++) {
            b[0] = Jpeg.encode(image, SMALL_SIDES[i], 50);
        }
        return b;
    }

    /** A stored photo made smaller for a level, if it is not yet. Null when it cannot be decoded. */
    static byte[] shrink(byte[] photo, int level) {
        if (level == 0 || photo.length <= SMALL_BYTES
                || level == 1 && (photo.length <= MEDIUM_BYTES || Files.side(photo) <= MEDIUM_SIDE)) {
            return photo;
        }
        Image image = decode(photo);
        return image == null ? null : encode(image, level);
    }

    static Image decode(byte[] jpeg) {
        try {
            return Image.createImage(new ByteArrayInputStream(jpeg));
        } catch (Throwable e) {
            return null;
        }
    }
}
