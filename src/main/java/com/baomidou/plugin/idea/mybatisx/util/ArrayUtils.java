package com.baomidou.plugin.idea.mybatisx.util;

import java.util.Collection;

/**
 * commons-lang3.ArrayUtils 的极小化本地等价实现，仅覆盖插件实际调用的方法。
 */
public final class ArrayUtils {

    public static final String[] EMPTY_STRING_ARRAY = new String[0];
    public static final Object[] EMPTY_OBJECT_ARRAY = new Object[0];

    private ArrayUtils() {
    }

    public static boolean isEmpty(final Object[] array) {
        return array == null || array.length == 0;
    }

    public static boolean isEmpty(final char[] array) {
        return array == null || array.length == 0;
    }

    public static boolean isEmpty(final long[] array) {
        return array == null || array.length == 0;
    }

    public static boolean isEmpty(final Collection<?> collection) {
        return collection == null || collection.isEmpty();
    }

    public static boolean isEmpty(final CharSequence... array) {
        return array == null || array.length == 0;
    }
}
