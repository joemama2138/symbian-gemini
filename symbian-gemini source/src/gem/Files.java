package gem;

import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.Image;

/** Finds and reads pictures on the phone. The phone may ask for permission on each call. */
final class Files {
    /** Largest file that is read whole for its preview. */
    private static final int MAX = 8 << 20;
    private static final int THUMB_AREA = 65536;

    private Files() {
    }

    /** The phone's folder of pictures, or "" for the list of drives. */
    static String gallery() {
        String s = System.getProperty("fileconn.dir.photos");
        return s == null || s.length() == 0 ? "" : s.endsWith("/") ? s : s + "/";
    }

    /** The folder above, or "" for the list of drives. */
    static String above(String folder) {
        int i = folder.lastIndexOf('/', folder.length() - 2);
        return i < "file:///".length() ? "" : folder.substring(0, i + 1);
    }

    private static boolean isPicture(String name) {
        String s = name.toLowerCase();
        return s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png");
    }

    /** Folders (ending in "/") and files, each group with the highest name first. */
    static Vector list(String folder) throws IOException {
        Enumeration e;
        FileConnection c = null;
        try {
            if (folder.length() == 0) {
                e = FileSystemRegistry.listRoots();
            } else {
                c = (FileConnection) Connector.open(folder, Connector.READ);
                e = c.list();
            }
            Vector folders = new Vector();
            Vector files = new Vector();
            while (e.hasMoreElements()) {
                String name = (String) e.nextElement();
                if (folder.length() == 0 && !name.endsWith("/")) {
                    name += "/";
                }
                if (name.endsWith("/")) {
                    insert(folders, name);
                } else if (isPicture(name)) {
                    insert(files, name);
                }
            }
            for (int i = 0; i < files.size(); i++) {
                folders.addElement(files.elementAt(i));
            }
            return folders;
        } catch (SecurityException x) {
            throw new Refused();
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private static void insert(Vector v, String s) {
        int i = 0;
        while (i < v.size() && ((String) v.elementAt(i)).compareTo(s) > 0) {
            i++;
        }
        v.insertElementAt(s, i);
    }

    /** All pictures in the usual folders of the phone memory and the memory card. */
    static Vector all() throws IOException {
        Vector folders = new Vector();
        String card = System.getProperty("fileconn.dir.memorycard");
        candidate(folders, gallery());
        candidate(folders, (card == null ? "file:///E:/" : card.endsWith("/") ? card : card + "/")
                + "Images/");
        candidate(folders, "file:///C:/Data/Images/");
        Vector items = new Vector();
        IOException problem = null;
        for (int i = 0; i < folders.size(); i++) {
            try {
                collect(items, (String) folders.elementAt(i), 3);
            } catch (Refused e) {
                problem = e;
            } catch (IOException e) {
                // this folder or the memory card is not there
            }
        }
        if (items.size() == 0 && problem != null) {
            throw problem;
        }
        return items;
    }

    private static void candidate(Vector folders, String f) {
        for (int i = 0; i < folders.size(); i++) {
            if (((String) folders.elementAt(i)).toLowerCase().equals(f.toLowerCase())) {
                return;
            }
        }
        if (f.length() > 0) {
            folders.addElement(f);
        }
    }

    private static void collect(Vector items, String folder, int depth) throws IOException {
        Vector names = list(folder);
        for (int i = 0; i < names.size(); i++) {
            String name = (String) names.elementAt(i);
            if (!name.endsWith("/")) {
                Gallery.Item t = new Gallery.Item(folder, name);
                int k = items.size();
                while (k > 0 && ((Gallery.Item) items.elementAt(k - 1)).order.compareTo(t.order) < 0) {
                    k--;
                }
                items.insertElementAt(t, k);
            } else if (depth > 1) {
                try {
                    collect(items, folder + name, depth - 1);
                } catch (Refused e) {
                    throw e;
                } catch (IOException e) {
                    // skip a folder that can't be read
                }
            }
        }
    }

    static final class Refused extends IOException {
        Refused() {
            super("The phone refused to read files");
        }
    }

    /** Reads up to max bytes from the start of a file. */
    private static byte[] read(String file, int max) throws IOException {
        FileConnection c = null;
        InputStream in = null;
        try {
            c = (FileConnection) Connector.open(file, Connector.READ);
            byte[] b = new byte[(int) Math.max(0, Math.min(c.fileSize(), max))];
            in = c.openInputStream();
            int have = 0;
            while (have < b.length) {
                int n = in.read(b, have, Math.min(4096, b.length - have));
                if (n < 0) {
                    throw new IOException("The photo could not be read to the end");
                }
                have += n;
                Thread.yield();
            }
            return b;
        } catch (SecurityException x) {
            throw new Refused();
        } finally {
            close(in, c);
        }
    }

    private static void close(InputStream in, FileConnection c) throws IOException {
        if (in != null) {
            in.close();
        }
        if (c != null) {
            c.close();
        }
    }

    /** Pictures with more pixels stop the phone for too long while they are decoded. */
    static final int TILE_PIXELS = 500000;
    static final int PREVIEW_PIXELS = 800000;

    /** A small picture of a file, or null if there is none without decoding a large one. */
    static Image tile(String file, int w, int h, int maxPixels) throws IOException {
        byte[] b = read(file, THUMB_AREA);
        Image i = embedded(b);
        if (i == null) {
            long pixels = pixels(b);
            if (pixels > 0 && pixels <= maxPixels) {
                i = decode(b.length < THUMB_AREA ? b : read(file, MAX));
            }
        }
        i = i == null ? null : Gallery.fit(i, w, h);
        return i;
    }

    private static Image decode(byte[] b) {
        try {
            return Image.createImage(b, 0, b.length);
        } catch (Throwable t) {
            return null;                     // not a picture, or not enough memory
        }
    }

    /** Width times height of a JPEG or PNG file, 0 for anything else. */
    private static long pixels(byte[] b) {
        int[] s = size(b);
        return (long) s[0] * s[1];
    }

    /** The longer side of a JPEG or PNG file. */
    static int side(byte[] b) {
        int[] s = size(b);
        return s[0] == 0 ? Integer.MAX_VALUE : Math.max(s[0], s[1]);
    }

    private static int[] size(byte[] b) {
        int[] s = new int[2];
        if (b.length > 24 && (b[0] & 255) == 0x89 && b[1] == 'P') {
            s[0] = two(b, 16) != 0 ? 65535 : two(b, 18);
            s[1] = two(b, 20) != 0 ? 65535 : two(b, 22);
        } else if (b.length > 4 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8) {
            int i = 2;
            while (i + 9 < b.length && (b[i] & 255) == 0xFF && s[0] == 0) {
                int mark = b[i + 1] & 255;
                if (mark >= 0xC0 && mark <= 0xCF && mark != 0xC4 && mark != 0xC8 && mark != 0xCC) {
                    s[0] = two(b, i + 5);
                    s[1] = two(b, i + 7);
                }
                i += mark == 0xFF ? 1 : 2 + two(b, i + 2);
            }
        }
        return s;
    }

    private static int two(byte[] b, int i) {
        return (b[i] & 255) << 8 | b[i + 1] & 255;
    }

    /** The small preview that cameras store inside a JPEG, or null. */
    private static Image embedded(byte[] b) {
        int end = Math.min(b.length, THUMB_AREA) - 1;
        int start = -1;
        for (int i = 4; i < end; i++) {
            if ((b[i] & 255) != 0xFF) {
                continue;
            }
            int mark = b[i + 1] & 255;
            if (mark == 0xD8 && start < 0) {
                start = i;
            } else if (mark == 0xD9 && start >= 0) {
                try {
                    return Image.createImage(b, start, i + 2 - start);
                } catch (Throwable t) {
                    return null;
                }
            }
        }
        return null;
    }
}
