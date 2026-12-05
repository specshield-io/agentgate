package com.specshield.agentgate.web;

import java.util.List;

/**
 * RFC 4180 CSV: CRLF line ends; a field containing a comma, double quote, CR or LF is enclosed in double quotes with
 * inner quotes doubled.
 *
 * <p>Formula injection (CWE-1236): a cell starting with {@code = + - @}, tab or carriage return could run as a formula
 * when the file is opened in a spreadsheet. Such cells get a leading single quote, so they display as text (OWASP CSV
 * Injection guidance).
 */
final class Csv {

    static final String CRLF = "\r\n";

    private Csv() {}

    static String row(List<String> cells) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(field(cells.get(i)));
        }
        return line.append(CRLF).toString();
    }

    static String field(String value) {
        String cell = neutralise(value == null ? "" : value);
        if (cell.indexOf(',') >= 0 || cell.indexOf('"') >= 0 || cell.indexOf('\r') >= 0 || cell.indexOf('\n') >= 0) {
            return '"' + cell.replace("\"", "\"\"") + '"';
        }
        return cell;
    }

    static String neutralise(String cell) {
        if (cell.isEmpty()) {
            return cell;
        }
        return switch (cell.charAt(0)) {
            case '=', '+', '-', '@', '\t', '\r' -> "'" + cell;
            default -> cell;
        };
    }
}
