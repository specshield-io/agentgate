package com.specshield.agentgate.mcp;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans end-user text before an agent sees it. In this order:
 *
 * <ol>
 *   <li>removes control characters (keeping new lines and tabs) and every Unicode format character: zero-width
 *       characters, bidirectional overrides and isolates, the byte-order mark, and the invisible tag characters used to
 *       smuggle instructions;
 *   <li>neutralises Markdown links and images, {@code [text](url)} and {@code ![alt](url)} become
 *       {@code text (link: url)}, so a client never renders a clickable or auto-loading link from ticket text;
 *   <li>masks email addresses and phone numbers (agents always get masked text; people see it via REST);
 *   <li>caps the text at {@link #MAX_CHARS} characters followed by {@link #TRUNCATED}.
 * </ol>
 */
public final class OutputHygiene {

    public static final int MAX_CHARS = 2_000;
    public static final String TRUNCATED = "[truncated]";
    public static final String EMAIL_MASK = "[email hidden]";
    public static final String PHONE_MASK = "[phone hidden]";

    private static final Pattern MARKDOWN_LINK = Pattern.compile(
            "!?\\[([^\\]\\n]{0,200})\\]\\(\\s*<?([^()\\s>]{1,2048})>?(?:\\s+\"[^\"\\n]{0,200}\")?\\s*\\)");
    private static final Pattern AUTOLINK = Pattern.compile("<((?:https?|ftp|mailto):[^<>\\s]{1,2048})>");
    private static final Pattern EMAIL = Pattern.compile(
            "(?i)(?<![A-Z0-9._%+-])[A-Z0-9._%+-]{1,64}@[A-Z0-9-]{1,63}(?:\\.[A-Z0-9-]{1,63})*\\.[A-Z]{2,24}");
    /** North American numbers in the usual forms, optionally with +1: 555-555-0100, (555) 555 0100, 555.555.0100. */
    private static final Pattern PHONE =
            Pattern.compile("(?<![\\w+])(?:\\+?1[\\s.-]?)?(?:\\(\\d{3}\\)|\\d{3})[\\s.-]?\\d{3}[\\s.-]?\\d{4}(?!\\w)");

    private OutputHygiene() {}

    /** All four steps: what agents receive. */
    public static String forAgent(String text) {
        return text == null ? null : truncate(mask(neutraliseLinks(strip(text))));
    }

    /** Control and format characters removed; CR LF and the Unicode line separators become LF. */
    public static String strip(String text) {
        StringBuilder out = new StringBuilder(text.length());
        String normalised = text.replace("\r\n", "\n");
        for (int i = 0; i < normalised.length(); ) {
            int cp = normalised.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (cp == '\n' || cp == '\t') {
                out.append((char) cp);
            } else if (cp == '\r' || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
                out.append('\n');
            } else if (type == Character.CONTROL
                    || type == Character.FORMAT
                    || type == Character.SURROGATE
                    || type == Character.UNASSIGNED && cp >= 0xE0000) {
                // dropped: invisible to people, visible to models
            } else {
                out.appendCodePoint(cp);
            }
        }
        return out.toString();
    }

    public static String neutraliseLinks(String text) {
        String links = MARKDOWN_LINK
                .matcher(text)
                .replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " (link: " + m.group(2) + ")"));
        return AUTOLINK.matcher(links).replaceAll(m -> Matcher.quoteReplacement(m.group(1)));
    }

    public static String mask(String text) {
        String emails = EMAIL.matcher(text).replaceAll(Matcher.quoteReplacement(EMAIL_MASK));
        return PHONE.matcher(emails).replaceAll(Matcher.quoteReplacement(PHONE_MASK));
    }

    /** At most {@link #MAX_CHARS} characters, never splitting a surrogate pair, then the marker. */
    public static String truncate(String text) {
        if (text.length() <= MAX_CHARS) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(MAX_CHARS - 1)) ? MAX_CHARS - 1 : MAX_CHARS;
        return text.substring(0, end) + TRUNCATED;
    }
}
