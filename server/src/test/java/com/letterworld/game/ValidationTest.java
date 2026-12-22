package com.letterworld.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ValidationTest {

    @Test
    void usernames() {
        assertTrue(Validation.isValidUsername("ada"));
        assertTrue(Validation.isValidUsername("night_owl-42"));
        assertFalse(Validation.isValidUsername("ab"));
        assertFalse(Validation.isValidUsername("this_name_is_way_too_long"));
        assertFalse(Validation.isValidUsername("<script>"));
        assertFalse(Validation.isValidUsername("has space"));
        assertFalse(Validation.isValidUsername(null));
    }

    @Test
    void noteTextIsCleaned() {
        assertEquals("hello\nworld", Validation.cleanNoteText("  hello\r\nworld  "));
        assertEquals("a\n\nb", Validation.cleanNoteText("a\n\n\n\n\nb"));
        assertEquals("tab here", Validation.cleanNoteText("tab\there"));
        assertEquals("bell", Validation.cleanNoteText("be\u0007ll"));
        assertEquals("", Validation.cleanNoteText(null));
    }

    @Test
    void lengthCountsCharactersNotUtf16Units() {
        assertEquals(2, Validation.length("a😀"));
    }

    @Test
    void clamp() {
        assertEquals(0, Validation.clamp(-5, 0, 10));
        assertEquals(10, Validation.clamp(50, 0, 10));
        assertEquals(0, Validation.clamp(Double.NaN, 0, 10));
    }

    @Test
    void animation() {
        assertEquals("run", Validation.animation("run"));
        assertEquals("idle", Validation.animation("dance"));
    }
}
