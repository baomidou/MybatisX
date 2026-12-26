package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Row list wrapper providing DataGrip {@code JBIterable}-style helper methods ({@code transform},
 * {@code filter}, {@code eachWithIndex}) on top of {@link ArrayList} without requiring Groovy at compile time.
 */
public class CompatRowList extends ArrayList<CompatRow> {

    public CompatRowList() {
        super();
    }

    public CompatRowList(@NotNull List<CompatRow> items) {
        super(items);
    }

    public @NotNull List<Object> transform(@NotNull Object closure) {
        List<Object> out = new ArrayList<>(size());
        for (CompatRow row : this) {
            Object mapped = invokeClosure(closure, row);
            if (mapped != null) {
                out.add(mapped);
            }
        }
        return out;
    }

    public @NotNull CompatRowList filter(@NotNull Object predicate) {
        CompatRowList out = new CompatRowList();
        for (CompatRow row : this) {
            Object res = invokeClosure(predicate, row);
            if (Boolean.TRUE.equals(res)) {
                out.add(row);
            }
        }
        return out;
    }

    public @NotNull String join(@Nullable String separator) {
        String sep = separator == null ? "" : separator;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(get(i));
        }
        return sb.toString();
    }

    private static @Nullable Object invokeClosure(@NotNull Object closure, @NotNull CompatRow row) {
        try {
            Method call = closure.getClass().getMethod("call", Object.class);
            return call.invoke(closure, row);
        } catch (ReflectiveOperationException ignored) {
            try {
                Method callVar = closure.getClass().getMethod("call", Object[].class);
                return callVar.invoke(closure, new Object[]{new Object[]{row}});
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Failed to invoke row transform closure: " + ex.getMessage(), ex);
            }
        }
    }
}
