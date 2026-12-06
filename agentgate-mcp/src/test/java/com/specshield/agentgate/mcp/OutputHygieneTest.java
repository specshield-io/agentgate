package com.specshield.agentgate.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OutputHygieneTest {

    @Test
    @DisplayName("AG-G02 zero-width, bidi and control characters are removed; new lines and tabs stay")
    void invisibleCharactersRemoved() {
        String hidden =
                "Re​set‌ the‍ boiler﻿ ‮evil‬ ⁦iso⁩ ‎‏" + "ok\u0000\u0007\u001B[31m\tTab\r\nnext line 󠁁󠁂 tags­";
        assertThat(OutputHygiene.strip(hidden)).isEqualTo("Reset the boiler evil iso ok[31m\tTab\nnext\nline  tags");
    }

    @Test
    @DisplayName("AG-G02 a 5,000-character field is cut to 2,000 characters plus [truncated]; short text is unchanged")
    void truncated() {
        String cut = OutputHygiene.forAgent("x".repeat(5_000));
        assertThat(cut).hasSize(2_000 + "[truncated]".length()).endsWith("x[truncated]");
        assertThat(OutputHygiene.forAgent("x".repeat(2_000))).hasSize(2_000);
        // A surrogate pair straddling the limit is not split.
        String emoji = "x".repeat(1_999) + "🔧" + "y";
        assertThat(OutputHygiene.truncate(emoji)).isEqualTo("x".repeat(1_999) + "[truncated]");
        assertThat(OutputHygiene.forAgent(null)).isNull();
    }

    @Test
    @DisplayName("AG-G03 emails and phone numbers are masked; ticket numbers, dates and ZIP codes are not")
    void masked() {
        assertThat(OutputHygiene.mask("Mail tenant.contact+x@example.com or Jo@Mail.Example.org now."))
                .isEqualTo("Mail [email hidden] or [email hidden] now.");
        assertThat(OutputHygiene.mask("Call 555-555-0100, (555) 555 0101, 555.555.0102, +1 555 555 0103."))
                .isEqualTo("Call [phone hidden], [phone hidden], [phone hidden], [phone hidden].");
        String plain = "FS-1001 on 2026-12-06 at 105 Example Avenue, Demo City, ZZ 00000-0000; 3 units, 120 V.";
        assertThat(OutputHygiene.mask(plain)).isEqualTo(plain);
    }

    @Test
    @DisplayName("Markdown links and images are neutralised so clients render no link from ticket text")
    void links() {
        assertThat(OutputHygiene.neutraliseLinks("See [the manual](https://example.invalid/m \"title\") and "
                        + "![x](https://example.invalid/pixel?d=secret) or <https://example.invalid/a>."))
                .isEqualTo("See the manual (link: https://example.invalid/m) and x (link: "
                        + "https://example.invalid/pixel?d=secret) or https://example.invalid/a.");
    }
}
