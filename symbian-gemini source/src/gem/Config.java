package gem;

public final class Config {
    /** The models that the automatic choice tries, best first. The last name always exists. */
    static final String[] AUTO = { "gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite", "gemini-flash-latest" };
    /** The same for fast answers. The lite models hardly think before they answer. */
    private static final String[] AUTO_FAST = { "gemini-3.5-flash-lite", "gemini-3.1-flash-lite",
        "gemini-3.6-flash", "gemini-3.8-flash", "gemini-flash-latest" };
    public static final String DEFAULT_MODEL = AUTO[0];
    static final String INSTRUCTIONS = "You are chatting with someone on a small phone"
            + " screen (240x320). Keep answers short and clear. Use plain text or simple lists."
            + " Do not use tables, LaTeX or emoji.";

    public String apiKey = "";
    /** Change to another model when one is busy, over its limit or gone. */
    public boolean auto = true;
    /** Used when auto is off. */
    public String model = DEFAULT_MODEL;
    /** What Gemini is told before each chat; null for INSTRUCTIONS, "" for nothing. */
    public String instructions;
    public boolean search;
    static final int FAST = 0;
    static final int BALANCED = 1;
    static final int THOROUGH = 2;
    /** How long an answer may take: which models come first, and how much they think. */
    public int answers = FAST;
    public boolean dark;
    /** 0 small, 1 medium, 2 large. */
    public int textSize;
    /** Size of sent photos, see Photo.shrink. Goes up when the connection cannot take a larger one. */
    public int photoLevel;

    String[] models() {
        return answers == FAST ? AUTO_FAST : AUTO;
    }

    String instructions() {
        return instructions == null ? INSTRUCTIONS : instructions;
    }
}
