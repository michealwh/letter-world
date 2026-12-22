package com.letterworld.game;

import java.util.Set;
import java.util.regex.Pattern;

public final class Validation {

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_-]{3,16}$");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}&&[^\\n]]");
    private static final Pattern MANY_NEWLINES = Pattern.compile("\\n{3,}");
    private static final Set<String> ANIMATIONS = Set.of("idle", "run", "jump", "fall");

    private Validation() {
    }

    public static boolean isValidUsername(String name) {
        return name != null && USERNAME.matcher(name).matches();
    }

    /**
     * Normalizes note text: unifies line endings, turns tabs into spaces, drops other
     * control characters, collapses long runs of blank lines and trims the ends.
     */
    public static String cleanNoteText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ');
        text = CONTROL_CHARS.matcher(text).replaceAll("");
        text = MANY_NEWLINES.matcher(text).replaceAll("\n\n");
        return text.strip();
    }

    public static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    public static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    public static String animation(String anim) {
        return ANIMATIONS.contains(anim) ? anim : "idle";
    }

    public static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
