package com.specshield.agentgate.domain;

import java.util.regex.Pattern;

/** The human-facing ticket number, unique per tenant: {@code FS-1042}. */
public record TicketNumber(long value) {

    public static final String PREFIX = "FS-";
    private static final Pattern FORMAT = Pattern.compile("^FS-([0-9]{1,6})$");

    public TicketNumber {
        if (value < 1 || value > 999_999) {
            throw new IllegalArgumentException("ticket number must be 1 to 999999");
        }
    }

    public static TicketNumber parse(String text) {
        var matcher = text == null ? null : FORMAT.matcher(text);
        if (matcher == null || !matcher.matches()) {
            throw new InvalidInputException("ticket number must look like FS-1042");
        }
        try {
            return new TicketNumber(Long.parseLong(matcher.group(1)));
        } catch (NumberFormatException e) { // unreachable: at most six digits
            throw new InvalidInputException("ticket number must look like FS-1042");
        }
    }

    @Override
    public String toString() {
        return PREFIX + value;
    }
}
