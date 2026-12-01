package com.baomidou.plugin.idea.mybatisx.util;

/**
 * commons-lang3.Validate 的极小化本地等价实现，仅覆盖插件实际调用的方法。
 */
public final class Validate {

    private Validate() {
    }

    public static <T> T notNull(final T object, final String message, final Object... values) {
        if (object == null) {
            throw new IllegalArgumentException(String.format(message, values));
        }
        return object;
    }
}
