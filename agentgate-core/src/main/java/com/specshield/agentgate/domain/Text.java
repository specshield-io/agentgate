package com.specshield.agentgate.domain;

import java.util.regex.Pattern;

/** Validation for text fields. Messages name the field and the limit, never the (untrusted) value. */
final class Text {

    /** A link: a scheme URL or a bare www. address. Counted, never echoed. */
    private static final Pattern LINK = Pattern.compile("(?i)(?:\\b[a-z][a-z0-9+.-]{1,15}://|\\bwww\\.)\\S+");

    private Text() {}

    /** At most {@code max} links: text stuffed with links is a spam and phishing vector for agents and people alike. */
    static String maxLinks(String value, String field, int max) {
        if (value != null && LINK.matcher(value).results().count() > max) {
            throw new InvalidInputException(field + " must contain at most " + max + " links");
        }
        return value;
    }

    /** Strips surrounding whitespace and checks the length of what remains. */
    static String required(String value, String field, int min, int max) {
        if (value == null) {
            throw new InvalidInputException(field + " is required");
        }
        String stripped = value.strip();
        if (stripped.length() < min || stripped.length() > max) {
            throw new InvalidInputException(field + " must be " + min + " to " + max + " characters");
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
            throw new InvalidInputException(field + " must be at most " + max + " characters");
        }
        return stripped;
    }
}
