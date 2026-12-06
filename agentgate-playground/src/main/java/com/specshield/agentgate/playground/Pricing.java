package com.specshield.agentgate.playground;

import com.specshield.agentgate.playground.PlaygroundProperties.Price;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The cost estimate: tokens from the API's usage times list prices from configuration. An estimate, labelled as such
 * in the UI: the Anthropic Console is the bill. A model without a configured price is charged at the highest configured
 * rate of each kind, so an unknown fallback model never makes the budget look roomier than it is.
 */
final class Pricing {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    private final Map<String, Price> prices;
    private final Price ceiling;

    Pricing(Map<String, Price> prices) {
        if (prices.isEmpty()) {
            throw new IllegalArgumentException("agentgate.playground.prices: configure at least one model");
        }
        this.prices = Map.copyOf(prices);
        this.ceiling = new Price(
                max(Price::inputPerMtok),
                max(Price::outputPerMtok),
                max(Price::cacheWritePerMtok),
                max(Price::cacheReadPerMtok));
    }

    /** One sampling pass of one model, as {@code usage} or one entry of {@code usage.iterations} reports it. */
    record Tokens(String model, long input, long output, long cacheWrite, long cacheRead) {}

    BigDecimal cost(List<Tokens> passes) {
        BigDecimal total = BigDecimal.ZERO;
        for (Tokens t : passes) {
            Price p = prices.getOrDefault(t.model(), ceiling);
            total = total.add(per(t.input(), p.inputPerMtok()))
                    .add(per(t.output(), p.outputPerMtok()))
                    .add(per(t.cacheWrite(), p.cacheWritePerMtok()))
                    .add(per(t.cacheRead(), p.cacheReadPerMtok()));
        }
        return total.setScale(6, RoundingMode.HALF_UP);
    }

    boolean knows(String model) {
        return prices.containsKey(model);
    }

    private static BigDecimal per(long tokens, BigDecimal perMillion) {
        return perMillion == null
                ? BigDecimal.ZERO
                : perMillion.multiply(BigDecimal.valueOf(tokens)).divide(MILLION);
    }

    private BigDecimal max(Function<Price, BigDecimal> rate) {
        return prices.values().stream()
                .map(rate)
                .filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);
    }
}
