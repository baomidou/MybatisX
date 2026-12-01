package com.baomidou.plugin.idea.mybatisx.util;

/**
 * commons-lang3.ToStringBuilder 的极小化本地等价实现。
 * 输出形式：{simpleClassName}[{field}={value}, ...]，与 commons-lang3 默认行为一致。
 */
public final class ToStringBuilder {

    private final StringBuilder sb = new StringBuilder();
    private boolean first = true;

    public ToStringBuilder(Object obj, ToStringStyle style) {
        sb.append(obj.getClass().getSimpleName()).append('[');
    }

    public ToStringBuilder append(String fieldName, Object value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    public ToStringBuilder append(String fieldName, boolean value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    public ToStringBuilder append(String fieldName, char value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    public ToStringBuilder append(String fieldName, double value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    public ToStringBuilder append(String fieldName, float value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    public ToStringBuilder append(String fieldName, int value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    public ToStringBuilder append(String fieldName, long value) {
        appendField(fieldName, String.valueOf(value));
        return this;
    }

    private void appendField(String fieldName, String value) {
        if (first) {
            first = false;
        } else {
            sb.append(", ");
        }
        sb.append(fieldName).append('=').append(value);
    }

    @Override
    public String toString() {
        sb.append(']');
        return sb.toString();
    }
}
