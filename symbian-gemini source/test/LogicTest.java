package gem;

import java.io.ByteArrayOutputStream;
import java.util.Vector;

/** Runs on a normal JDK: JSON, UTF-8, Base64 and request building. */
public class LogicTest {
    static int failed;

    static void ok(String name, boolean b) {
        System.out.println((b ? "ok    " : "FAIL  ") + name);
        if (!b) {
            failed++;
        }
    }

    public static void main(String[] a) throws Exception {
        String s = "za\u017c\u00f3\u0142\u0107 \u4f60 \ud83d\ude00 \"q\" \\ \n\t";
        byte[] u = Utf8.encode(s);
        ok("utf8 encode", java.util.Arrays.equals(u, s.getBytes("UTF-8")));
        ok("utf8 decode", Utf8.decode(u, 0, u.length).equals(s));
        StringBuffer b = new StringBuffer();
        Json.quote(b, s);
        ok("json round trip", Json.parse(b.toString()).equals(s));
        for (int n : new int[] { 0, 1, 2, 3, 3071, 3072, 3073, 10000 }) {
            byte[] r = new byte[n];
            new java.util.Random(n).nextBytes(r);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            Base64Out.write(o, r);
            ok("base64 " + n, o.toString().equals(java.util.Base64.getEncoder()
                    .encodeToString(r)));
        }
        Chat c = new Chat();
        for (int i = 0; i < 40; i++) {
            c.messages.addElement(new Message(i % 2 == 0, i + "x".repeat(1500)));
        }
        c.messages.addElement(new Message(true, "last"));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Gemini.writeRequest(o, new Config(), Config.DEFAULT_MODEL, c, false, 0);
        Vector v = (Vector) Json.get(Json.parse(o.toString("UTF-8")), "contents");
        ok("long chats are trimmed, start with the user, keep the last message", v.size() < 20
                && Json.str(v.firstElement(), "role").equals("user")
                && Json.str(Json.at(Json.get(v.lastElement(), "parts"), 0), "text").equals("last"));
        ok("parent folder", "file:///E:/".equals(Files.above("file:///E:/Images/"))
                && Files.above("file:///E:/").equals(""));
        byte[] data = new byte[100000];
        new java.util.Random(1).nextBytes(data);
        boolean same = true;
        for (int n : new int[] {0, 3, 55, 56, 63, 64, 65, 100000}) {
            byte[] part = java.util.Arrays.copyOf(data, n);
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(part);
            same &= java.util.Arrays.equals(h, Sha256.of(part));
            String hex = String.format("%064x", new java.math.BigInteger(1, h));
            same &= Gemini.sameHash(java.util.Base64.getEncoder().encodeToString(hex.getBytes()), h)
                    && Gemini.sameHash(java.util.Base64.getEncoder().encodeToString(h), h);
            h[5]++;
            same &= !Gemini.sameHash(java.util.Base64.getEncoder().encodeToString(hex.getBytes()), h);
        }
        ok("photo hash", same);
        Words.load(new LogicTest());
        ok("T9 finds hello", Words.ready() && Words.find("43556", "").contains("hello"));
        Typing t = new Typing();
        for (char k : "4355609675#".toCharArray()) {
            t.press(k, 0);
        }
        ok("typing", t.toString().equals("Hello Work"));
        String[][] cases = { { "36680968", "Don't you" }, { "46046630669", "I'm good now" },
            { "40460466306669", "I go home Monday" }, { "4604663", "I'm good" }, { "866*", "Tomorrow" } };
        for (String[] x : cases) {
            t = new Typing();
            for (char k : x[0].toCharArray()) {
                t.press(k, 0);
            }
            System.out.println("      " + x[0] + " -> " + t + "   " + t.choices());
        }
        t = new Typing();
        for (char k : "3668999".toCharArray()) {
            t.press(k, 0);
        }
        ok("unknown word keeps one letter per key", t.toString().length() == 7);
        System.exit(failed);
    }
}
