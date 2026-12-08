package com.example.tems.Tems.cbm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UssdTextTest {
    @Test void anAmpersandBecomesAnd() {
        assertEquals("Jobs and Empowerment", UssdText.plain("Jobs & Empowerment"));
        assertEquals("Radio and TV", UssdText.plain("Radio&TV"));
        assertEquals("Radio and TV", UssdText.plain("Radio   &   TV"));
        assertEquals("Food and Farming and Water", UssdText.plain("Food & Farming & Water"));
    }

    @Test void anAmpersandAtTheEdgeOfALineKeepsTheLineBreaks() {
        assertEquals("CON Health and Care\n1. Water and Food\n0. Back",
            UssdText.plain("CON Health & Care\n1. Water & Food\n0. Back"));
    }

    @Test void anAmpersandNextToALineBreakNeverJoinsTwoLines() {
        String reply = UssdText.plain("CON Health &\n1. Water");
        assertTrue(reply.contains("\n1. Water"), reply);
        assertTrue(reply.startsWith("CON Health and"), reply);
        assertEquals(2, reply.split("\n").length);
    }

    @Test void apostrophesAreDropped() {
        assertEquals("ST. CHARLES SCHOOL", UssdText.plain("ST. CHARLE'S SCHOOL"));
        assertEquals("Its done", UssdText.plain("It\u2019s done"));
        assertEquals("Its done", UssdText.plain("It\u2018s done"));
    }

    @Test void fancyPunctuationBecomesPlain() {
        assertEquals("A-B-C", UssdText.plain("A\u2013B\u2014C"));
        assertEquals("Wait...", UssdText.plain("Wait\u2026"));
        assertEquals("a b", UssdText.plain("a\u00A0b"));
    }

    @Test void plainTextLinesAndDigitsAreNeverTouched() {
        String screen = "CON ELECTION RESULTS\n1. Presidential\n2. Senatorial\n(1/3)\n0. Back";
        assertEquals(screen, UssdText.plain(screen));
        assertEquals("END Ref: CBM-RES1001", UssdText.plain("END Ref: CBM-RES1001"));
        assertEquals("@CBM_MENU", UssdText.plain("@CBM_MENU"));
    }

    @Test void nullAndEmptyStayAsTheyAre() {
        assertNull(UssdText.plain(null));
        assertEquals("", UssdText.plain(""));
    }
}
