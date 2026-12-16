package com.jobradar.profile.domain.validation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the numeric claims in a CV line: "40%", "15+", "1,200", "2x", "10k", "$1.2M".
 *
 * <p>Two mentions are the same claim when they have the same value and unit, so "1,000" equals "1000"
 * and "10k" equals "10000", but "40" and "40%" differ (a count is not a percentage). Digits glued to
 * letters ("S3", "EC2", "Web3") are part of a name, not a number, and are ignored.
 */
public final class NumberTokens {

    private static final Pattern NUMBER = Pattern.compile(
            "(?<![\\p{L}\\p{N}.,])"
                    + "(\\d{1,3}+(?:,\\d{3})++|\\d++(?:\\.\\d++)?)"
                    + "(?:\\s?(%|percent\\b)|([kKmM])(?![\\p{L}\\p{N}])|([xX×])(?![\\p{L}\\p{N}])|(\\+))?"
                    + "(?![\\p{L}\\p{N}])");

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1_000);
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    private NumberTokens() {}

    /** A number as written and its comparable identity. */
    public record NumberToken(String written, String identity) {}

    public static List<NumberToken> find(String text) {
        List<NumberToken> tokens = new ArrayList<>();
        if (text == null) {
            return tokens;
        }
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            BigDecimal value = new BigDecimal(m.group(1).replace(",", ""));
            String unit = "";
            if (m.group(2) != null) {
                unit = "%";
            } else if (m.group(3) != null) {
                value = value.multiply(m.group(3).equalsIgnoreCase("k") ? THOUSAND : MILLION);
            } else if (m.group(4) != null) {
                unit = "x";
            }
            String identity = value.stripTrailingZeros().toPlainString() + unit;
            tokens.add(new NumberToken(m.group().strip(), identity));
        }
        return tokens;
    }

    /** The identities of every number in the text. */
    public static Set<String> identities(String text) {
        Map<String, Boolean> ids = new LinkedHashMap<>();
        find(text).forEach(t -> ids.put(t.identity(), true));
        return ids.keySet();
    }

    /** Metrics to store on a bullet: each distinct number as the user wrote it, "+" signs included. */
    public static List<String> metrics(String text) {
        Map<String, String> byIdentity = new LinkedHashMap<>();
        find(text).forEach(t -> byIdentity.putIfAbsent(t.identity(), t.written()));
        return List.copyOf(byIdentity.values());
    }
}
