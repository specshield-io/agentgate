package com.specshield.agentgate.playground;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.specshield.agentgate.playground.PlaygroundProperties.Price;
import com.specshield.agentgate.playground.Pricing.Tokens;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PricingTest {

    static final Pricing PRICING = new Pricing(Map.of(
            "claude-opus-5-5", price("4.00", "20.00", "5.00", "0.20"),
            "claude-opus-4-8", price("5.00", "25.00", "6.25", "0.50")));

    @Test
    @DisplayName("each token kind at its own rate, per million tokens")
    void perKind() {
        assertThat(PRICING.cost(List.of(new Tokens("claude-opus-5-5", 1_000_000, 0, 0, 0))))
                .isEqualByComparingTo("4");
        assertThat(PRICING.cost(List.of(new Tokens("claude-opus-5-5", 1200, 250, 100, 1000))))
                // 1200*4 + 250*20 + 100*5 + 1000*0.2 = 4800 + 5000 + 500 + 200 = 10500 per million
                .isEqualByComparingTo("0.010500");
    }

    @Test
    @DisplayName("a fallback pass is charged at the fallback model's price; an unknown model at the highest rates")
    void perModel() {
        assertThat(PRICING.cost(List.of(
                        new Tokens("claude-opus-5-5", 1000, 0, 0, 0), new Tokens("claude-opus-4-8", 1000, 0, 0, 0))))
                .isEqualByComparingTo("0.009");
        assertThat(PRICING.cost(List.of(new Tokens("claude-unknown", 0, 1_000_000, 0, 1_000_000))))
                .isEqualByComparingTo("25.50");
        assertThat(PRICING.knows("claude-unknown")).isFalse();
    }

    @Test
    @DisplayName("no prices at all is a configuration error")
    void empty() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Pricing(Map.of()));
    }

    static Price price(String in, String out, String write, String read) {
        return new Price(new BigDecimal(in), new BigDecimal(out), new BigDecimal(write), new BigDecimal(read));
    }
}
