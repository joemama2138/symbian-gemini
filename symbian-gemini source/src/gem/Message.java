package gem;

import javax.microedition.lcdui.Image;

public final class Message {
    public final boolean user;
    public String text;

    /** Record id of the attached photo in Store, or 0. */
    public int photo;
    public boolean photoIsPng;
    /** Small JPEG for the screen; may be null. */
    public byte[] thumb;
    private Image thumbImage;

    /** Google keeps an uploaded file for 48 hours. */
    private static final long KEPT = 47L * 3600 * 1000;
    /** Address of the photo at Google after it was sent, or null. */
    public String fileUri;
    public String fileType;
    public long fileTime;

    /** Whether Gemini can still look at the photo without getting it again. */
    boolean uploaded() {
        long age = System.currentTimeMillis() - fileTime;
        return fileUri != null && age >= 0 && age < KEPT;
    }

    public Message(boolean user, String text) {
        this.user = user;
        this.text = text;
    }

    /** Decoded on first use, or null. */
    Image thumbnail() {
        if (thumbImage == null && thumb != null) {
            thumbImage = Photo.decode(thumb);
            if (thumbImage == null) {
                thumb = null;
            }
        }
        return thumbImage;
    }
}
