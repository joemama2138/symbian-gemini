package gem;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Vector;
import javax.microedition.rms.RecordEnumeration;
import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;

/** Settings, chats and photos, kept in the MIDlet's record stores. */
public final class Store {
    private static final int MAX_CHATS = 30;
    private static final int VERSION = 3;
    private static final int CONFIG_VERSION = 6;

    private Store() {
    }

    private static void close(RecordStore s) {
        try {
            if (s != null) {
                s.closeRecordStore();
            }
        } catch (RecordStoreException ignored) {
            // Nothing useful to do.
        }
    }

    static byte[] readSingle(String name) {
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore(name, true);
            return s.getNumRecords() == 0 ? null : s.getRecord(1);
        } catch (RecordStoreException e) {
            return null;
        } finally {
            close(s);
        }
    }

    static void writeSingle(String name, byte[] b) throws RecordStoreException {
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore(name, true);
            if (s.getNumRecords() == 0) {
                s.addRecord(b, 0, b.length);
            } else {
                s.setRecord(1, b, 0, b.length);
            }
        } finally {
            close(s);
        }
    }

    // writeUTF stops at 64 KB, so strings carry their own length.
    private static void put(DataOutputStream o, String s) throws IOException {
        byte[] b = Utf8.encode(s);
        o.writeInt(b.length);
        o.write(b);
    }

    private static String take(DataInputStream i) throws IOException {
        int n = i.readInt();
        if (n < 0 || n > i.available()) {
            throw new IOException("Damaged record");
        }
        byte[] b = new byte[n];
        i.readFully(b);
        return Utf8.decode(b, 0, n);
    }

    /** Null when nothing was saved yet. */
    public static Config loadConfig() {
        byte[] b = readSingle("config");
        if (b == null) {
            return null;
        }
        try {
            DataInputStream i = new DataInputStream(new ByteArrayInputStream(b));
            int version = i.readInt();
            Config c = new Config();
            c.apiKey = take(i);
            c.model = take(i);
            if (version == 1) {
                // 1.0.2 also kept instructions and connection settings here.
                take(i);
                c.search = i.readBoolean();
                i.readInt();
                take(i);
                take(i);
                take(i);
                c.textSize = i.readInt();
            } else {
                c.search = i.readBoolean();
                c.textSize = i.readInt();
                c.dark = i.readBoolean();
                if (version >= 3) {
                    c.photoLevel = Math.max(0, Math.min(Photo.SMALLEST, i.readInt()));
                }
                if (version >= 4) {
                    c.auto = i.readBoolean();
                    Typing.multitap = i.readBoolean();
                    if (i.readBoolean()) {
                        c.instructions = take(i);
                    }
                    if (version == 5) {
                        c.answers = i.readBoolean() ? Config.THOROUGH : Config.FAST;
                    } else if (version > 5) {
                        c.answers = Math.max(0, Math.min(Config.THOROUGH, i.readInt()));
                    }
                }
            }
            if (version < 4) {
                // Whoever picked a model keeps it.
                c.auto = c.model.equals(Config.DEFAULT_MODEL);
            }
            return c;
        } catch (IOException e) {
            return null;
        }
    }

    public static void saveConfig(Config c) throws RecordStoreException, IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(b);
        o.writeInt(CONFIG_VERSION);
        put(o, c.apiKey);
        put(o, c.model);
        o.writeBoolean(c.search);
        o.writeInt(c.textSize);
        o.writeBoolean(c.dark);
        o.writeInt(c.photoLevel);
        o.writeBoolean(c.auto);
        o.writeBoolean(Typing.multitap);
        o.writeBoolean(c.instructions != null);
        if (c.instructions != null) {
            put(o, c.instructions);
        }
        o.writeInt(c.answers);
        writeSingle("config", b.toByteArray());
    }

    private static byte[] write(Chat c) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(b);
        o.writeInt(VERSION);
        o.writeLong(c.updated);
        o.writeInt(c.size());
        for (int i = 0; i < c.size(); i++) {
            Message m = c.get(i);
            o.writeBoolean(m.user);
            put(o, m.text);
            o.writeInt(m.photo);
            if (m.photo != 0) {
                o.writeBoolean(m.photoIsPng);
                o.writeInt(m.thumb == null ? 0 : m.thumb.length);
                if (m.thumb != null) {
                    o.write(m.thumb);
                }
                put(o, m.fileUri == null ? "" : m.fileUri);
                put(o, m.fileType == null ? "" : m.fileType);
                o.writeLong(m.fileTime);
            }
        }
        return b.toByteArray();
    }

    public static void saveChat(Chat c) throws RecordStoreException, IOException {
        byte[] a = write(c);
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore("chats", true);
            if (c.id == 0) {
                c.id = s.addRecord(a, 0, a.length);
            } else {
                s.setRecord(c.id, a, 0, a.length);
            }
        } finally {
            close(s);
        }
    }

    private static Chat read(int id, byte[] a) throws IOException {
        DataInputStream i = new DataInputStream(new ByteArrayInputStream(a));
        int version = i.readInt();
        if (version < 1 || version > VERSION) {
            throw new IOException("Unknown version");
        }
        Chat c = new Chat();
        c.id = id;
        c.updated = i.readLong();
        int n = i.readInt();
        for (int k = 0; k < n; k++) {
            boolean user = i.readBoolean();
            Message m = new Message(user, take(i));
            if (version >= 2) {
                m.photo = i.readInt();
            }
            if (m.photo != 0) {
                m.photoIsPng = i.readBoolean();
                int len = i.readInt();
                if (len < 0 || len > i.available()) {
                    throw new IOException("Damaged record");
                }
                if (len > 0) {
                    m.thumb = new byte[len];
                    i.readFully(m.thumb);
                }
                if (version >= 3) {
                    m.fileUri = take(i);
                    if (m.fileUri.length() == 0) {
                        m.fileUri = null;
                    }
                    m.fileType = take(i);
                    m.fileTime = i.readLong();
                }
            }
            c.messages.addElement(m);
        }
        return c;
    }

    /** Removes what the speed test of older versions left behind. */
    static void clean() {
        String[] old = { "speedtest", "sentphotos" };
        for (int k = 0; k < old.length; k++) {
            try {
                RecordStore.deleteRecordStore(old[k]);
            } catch (RecordStoreException e) {
                // It was not there.
            }
        }
    }

    static byte[] strings(String[] s) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream o = new DataOutputStream(b);
        o.writeInt(s.length);
        for (int i = 0; i < s.length; i++) {
            put(o, s[i]);
        }
        return b.toByteArray();
    }

    static String[] strings(byte[] b) throws IOException {
        DataInputStream i = new DataInputStream(new ByteArrayInputStream(b));
        String[] s = new String[i.readInt()];
        for (int k = 0; k < s.length; k++) {
            s[k] = take(i);
        }
        return s;
    }

    /** All chats, newest first. The oldest ones beyond the limit are deleted. */
    public static Vector loadChats() {
        Vector v = new Vector();
        RecordStore s = null;
        RecordEnumeration e = null;
        try {
            s = RecordStore.openRecordStore("chats", true);
            e = s.enumerateRecords(null, null, false);
            while (e.hasNextElement()) {
                int id = e.nextRecordId();
                Chat c;
                try {
                    c = read(id, s.getRecord(id));
                } catch (IOException bad) {
                    continue;
                }
                int k = 0;
                while (k < v.size() && ((Chat) v.elementAt(k)).updated >= c.updated) {
                    k++;
                }
                v.insertElementAt(c, k);
            }
            while (v.size() > MAX_CHATS) {
                Chat old = (Chat) v.lastElement();
                s.deleteRecord(old.id);
                deletePhotos(old);
                v.removeElementAt(v.size() - 1);
            }
        } catch (RecordStoreException ignored) {
            // Show whatever could be read.
        } finally {
            if (e != null) {
                e.destroy();
            }
            close(s);
        }
        return v;
    }

    /** Stores a photo and returns its id. */
    public static int addPhoto(byte[] b) throws RecordStoreException {
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore("photos", true);
            return s.addRecord(b, 0, b.length);
        } finally {
            close(s);
        }
    }

    /** Null when the photo is gone. */
    public static byte[] loadPhoto(int id) {
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore("photos", true);
            return s.getRecord(id);
        } catch (RecordStoreException e) {
            return null;
        } finally {
            close(s);
        }
    }

    public static void deletePhoto(int id) {
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore("photos", true);
            s.deleteRecord(id);
        } catch (RecordStoreException ignored) {
            // It then only takes up space.
        } finally {
            close(s);
        }
    }

    private static void deletePhotos(Chat c) {
        for (int i = 0; i < c.size(); i++) {
            if (c.get(i).photo != 0) {
                deletePhoto(c.get(i).photo);
            }
        }
    }

    public static void deleteChat(Chat c) throws RecordStoreException {
        RecordStore s = null;
        try {
            s = RecordStore.openRecordStore("chats", true);
            s.deleteRecord(c.id);
        } finally {
            close(s);
        }
        deletePhotos(c);
    }
}
