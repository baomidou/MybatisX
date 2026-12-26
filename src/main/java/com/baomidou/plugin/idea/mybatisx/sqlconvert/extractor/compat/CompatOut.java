package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import org.jetbrains.annotations.Nullable;

/**
 * DataGrip-compatible {@code OUT} sink exposed to custom Groovy and JavaScript extractor scripts.
 */
public class CompatOut implements Appendable {

    private final StringBuilder buffer = new StringBuilder(256);

    public CompatOut append(@Nullable Object value) {
        if (value != null) {
            buffer.append(value);
        }
        return this;
    }

    public CompatOut append(@Nullable String value) {
        if (value != null) {
            buffer.append(value);
        }
        return this;
    }

    @Override
    public CompatOut append(@Nullable CharSequence value) {
        if (value != null) {
            buffer.append(value);
        }
        return this;
    }

    @Override
    public CompatOut append(@Nullable CharSequence value, int start, int end) {
        if (value != null) {
            buffer.append(value, start, end);
        }
        return this;
    }

    @Override
    public CompatOut append(char c) {
        buffer.append(c);
        return this;
    }

    public CompatOut append(int i) {
        buffer.append(i);
        return this;
    }

    public CompatOut append(long l) {
        buffer.append(l);
        return this;
    }

    public CompatOut append(double d) {
        buffer.append(d);
        return this;
    }

    public CompatOut append(boolean b) {
        buffer.append(b);
        return this;
    }

    public CompatOut print(@Nullable Object value) {
        return append(value);
    }

    public CompatOut println() {
        buffer.append('\n');
        return this;
    }

    public CompatOut println(@Nullable Object value) {
        append(value);
        buffer.append('\n');
        return this;
    }

    public int length() {
        return buffer.length();
    }

    public String getText() {
        return buffer.toString();
    }

    @Override
    public String toString() {
        return buffer.toString();
    }
}
