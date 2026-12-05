package com.specshield.agentgate.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CsvTest {

    @ParameterizedTest(name = "a cell starting with {0} gets a leading quote")
    @ValueSource(strings = {"=1+1", "+1", "-1", "@SUM(A1)", "\tx", "\rx"})
    @DisplayName("formula injection: = + - @ tab CR are neutralised")
    void formulasNeutralised(String cell) {
        assertThat(Csv.neutralise(cell)).isEqualTo("'" + cell);
    }

    @ParameterizedTest(name = "{0} stays as is")
    @ValueSource(strings = {"", "plain", "FS-1001", "a=b", "x+y", "'quoted"})
    void harmlessCellsUnchanged(String cell) {
        assertThat(Csv.neutralise(cell)).isEqualTo(cell);
    }

    @ParameterizedTest(name = "[{0}] -> [{1}]")
    @CsvSource(
            delimiter = '|',
            value = {
                "plain|plain",
                "a,b|\"a,b\"",
                "say \"hi\"|\"say \"\"hi\"\"\"",
                "=HYPERLINK(\"x\")|\"'=HYPERLINK(\"\"x\"\")\""
            })
    @DisplayName("RFC 4180 quoting")
    void quoting(String in, String out) {
        assertThat(Csv.field(in)).isEqualTo(out);
    }

    @Test
    @DisplayName("line breaks are quoted, records end with CRLF, null is empty")
    void rows() {
        assertThat(Csv.row(List.of("a", "line\nbreak", "cr\rx"))).isEqualTo("a,\"line\nbreak\",\"cr\rx\"\r\n");
        assertThat(Csv.field(null)).isEmpty();
    }
}
