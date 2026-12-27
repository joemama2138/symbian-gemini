package gem;

import java.util.Calendar;

/** The time of day for the top bar. */
final class Clock {
    private static long minute = -1;
    private static String text = "";

    private Clock() {
    }

    static synchronized String now() {
        long m = System.currentTimeMillis() / 60000;
        if (m != minute) {
            // Calendar is slow on the phone, so it is asked once a minute.
            Calendar c = Calendar.getInstance();
            text = two(c.get(Calendar.HOUR_OF_DAY)) + ":" + two(c.get(Calendar.MINUTE));
            minute = m;
        }
        return text;
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }
}
