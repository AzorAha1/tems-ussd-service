package com.example.tems.Tems.cbm;

/**
 * Makes a USSD screen safe to show on every phone and gateway. Ampersands, apostrophes and fancy punctuation showed up
 * as strange characters on the phones, so every City Boy screen goes through here on its way out. The fixed wording of
 * the screens is already written without them; this is the safety net for text that comes from the database or from
 * INEC's lists (a polling unit called ST. CHARLE'S SCHOOL, an activity called "Food & Farming", and so on).
 */
public final class UssdText {
    private UssdText() {}

    /**
     * "&" becomes "and", apostrophes are dropped, and dashes, ellipses and non-breaking spaces become plain ones.
     * Line breaks, digits and letters are never touched. Null stays null.
     */
    public static String plain(String screen) {
        if (screen == null) return null;
        String s = screen
            .replace('\u00A0', ' ')
            .replace("\u2013", "-").replace("\u2014", "-")
            .replace("\u2026", "...")
            .replace("\u2018", "").replace("\u2019", "").replace("'", "");
        return s.replaceAll("[ \\t]*&[ \\t]*", " and ");
    }
}
