package com.specshield.agentgate.domain;

/** Validation for text fields. Messages name the field and the limit, never the (untrusted) value. */
final class Text {

    private Text() {}

    /** Strips surrounding whitespace and checks the length of what remains. */
    static String required(String value, String field, int min, int max) {
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        String stripped = value.strip();
        if (stripped.length() < min || stripped.length() > max) {
            throw new IllegalArgumentException(field + " must be " + min + " to " + max + " characters");
        }
        return stripped;
    }

    /** Like {@link #required} but blank is allowed (stored as empty). */
    static String optional(String value, String field, int max) {
        if (value == null) {
            return "";
        }
        String stripped = value.strip();
        if (stripped.length() > max) {
            throw new IllegalArgumentException(field + " must be at most " + max + " characters");
        }
        return stripped;
    }
}
