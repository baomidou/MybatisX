package com.baomidou.plugin.idea.mybatisx.format.dialect;

import java.util.Objects;

/**
 * Pair of opening and closing quote delimiters (e.g. {@code ""}, {@code ``}, {@code []}).
 */
public final class QuotePair {
    public static final QuotePair DOUBLE_QUOTE = new QuotePair('"', '"');
    public static final QuotePair BACKTICK = new QuotePair('`', '`');
    public static final QuotePair BRACKETS = new QuotePair('[', ']');
    public static final QuotePair SINGLE_QUOTE = new QuotePair('\'', '\'');

    private final char open;
    private final char close;

    public QuotePair(char open, char close) {
        this.open = open;
        this.close = close;
    }

    public char getOpen() {
        return open;
    }

    public char getClose() {
        return close;
    }

    public static QuotePair parse(String spec, QuotePair fallback) {
        if (spec == null || spec.isBlank()) {
            return fallback;
        }
        String trimmed = spec.trim();
        if ("[]".equals(trimmed) || "[".equals(trimmed) || "]".equals(trimmed)) {
            return BRACKETS;
        }
        if (trimmed.length() == 1) {
            char c = trimmed.charAt(0);
            return new QuotePair(c, c);
        }
        if (trimmed.length() == 2) {
            char first = trimmed.charAt(0);
            char second = trimmed.charAt(1);
            if (first == second) {
                return new QuotePair(first, first);
            }
            return new QuotePair(first, second);
        }
        return new QuotePair(trimmed.charAt(0), trimmed.charAt(trimmed.length() - 1));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof QuotePair)) return false;
        QuotePair other = (QuotePair) o;
        return open == other.open && close == other.close;
    }

    @Override
    public int hashCode() {
        return Objects.hash(open, close);
    }

    @Override
    public String toString() {
        return open == close ? String.valueOf(open) : "" + open + close;
    }
}
