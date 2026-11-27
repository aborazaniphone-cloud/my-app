package com.aborazan.salla;

/** The app's running log (what the bubble and the WhatsApp sending did), for «📤 أرسل السجل للمطوّر». */
final class Pilot {
    private Pilot() {}

    static final StringBuilder LOG = new StringBuilder();

    static void note(String s) {
        if (LOG.length() > 80000) LOG.delete(0, 20000);
        LOG.append(s).append('\n');
    }

    static String lastLog(android.content.Context c) { return LOG.toString(); }
}
