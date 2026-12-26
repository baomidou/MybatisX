package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A configurable {@code <foreach>} attribute template used by smart MyBatis XML completion.
 */
public class ForeachTemplateConfig implements Serializable {

    public static final String BUILTIN_IN = "in";
    public static final String BUILTIN_UNION_ALL = "union_all";
    public static final String BUILTIN_VALUES = "values";

    private @Nullable String id;
    private @Nullable String name;
    private boolean enabled = true;
    private @Nullable String open;
    private @Nullable String separator;
    private @Nullable String close;
    private boolean insertItemBody;
    private @Nullable String contextTrigger;
    private boolean wrapWithIf;

    public ForeachTemplateConfig() {
    }

    public ForeachTemplateConfig(@Nullable String id,
                                 @Nullable String name,
                                 boolean enabled,
                                 @Nullable String open,
                                 @Nullable String separator,
                                 @Nullable String close,
                                 boolean insertItemBody) {
        this(id, name, enabled, open, separator, close, insertItemBody, defaultContextTriggerForId(id), false);
    }

    public ForeachTemplateConfig(@Nullable String id,
                                 @Nullable String name,
                                 boolean enabled,
                                 @Nullable String open,
                                 @Nullable String separator,
                                 @Nullable String close,
                                 boolean insertItemBody,
                                 @Nullable String contextTrigger,
                                 boolean wrapWithIf) {
        this.id = id;
        this.name = name;
        this.enabled = enabled;
        this.open = normalizeAttr(open);
        this.separator = normalizeAttr(separator);
        this.close = normalizeAttr(close);
        this.insertItemBody = insertItemBody;
        this.contextTrigger = contextTrigger == null ? null : contextTrigger.trim();
        this.wrapWithIf = wrapWithIf;
    }

    public static @NotNull List<ForeachTemplateConfig> defaultTemplates() {
        List<ForeachTemplateConfig> defaults = new ArrayList<>(3);
        defaults.add(new ForeachTemplateConfig(BUILTIN_IN, "", true, "(", ",", ")", true, "IN", false));
        defaults.add(new ForeachTemplateConfig(BUILTIN_UNION_ALL, "", true, "", "UNION ALL", "", false, "UNION ALL, WITH", false));
        defaults.add(new ForeachTemplateConfig(BUILTIN_VALUES, "", true, "", ",", "", false, "VALUES", false));
        return defaults;
    }

    public static @NotNull String defaultContextTriggerForId(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return "";
        }
        return switch (id.trim()) {
            case BUILTIN_IN -> "IN";
            case BUILTIN_UNION_ALL -> "UNION ALL, WITH";
            case BUILTIN_VALUES -> "VALUES";
            default -> "";
        };
    }

    public @Nullable String getId() {
        return id;
    }

    public void setId(@Nullable String id) {
        this.id = id;
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = name;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public @Nullable String getOpen() {
        return open;
    }

    public void setOpen(@Nullable String open) {
        this.open = normalizeAttr(open);
    }

    public @Nullable String getSeparator() {
        return separator;
    }

    public void setSeparator(@Nullable String separator) {
        this.separator = normalizeAttr(separator);
    }

    public @Nullable String getClose() {
        return close;
    }

    public void setClose(@Nullable String close) {
        this.close = normalizeAttr(close);
    }

    public boolean isInsertItemBody() {
        return insertItemBody;
    }

    public void setInsertItemBody(boolean insertItemBody) {
        this.insertItemBody = insertItemBody;
    }

    public @Nullable String getContextTrigger() {
        return contextTrigger;
    }

    public void setContextTrigger(@Nullable String contextTrigger) {
        this.contextTrigger = contextTrigger == null ? null : contextTrigger.trim();
    }

    public @NotNull String resolveEffectiveContextTrigger() {
        if (contextTrigger == null) {
            return defaultContextTriggerForId(id);
        }
        return contextTrigger.trim();
    }

    public boolean isWrapWithIf() {
        return wrapWithIf;
    }

    public void setWrapWithIf(boolean wrapWithIf) {
        this.wrapWithIf = wrapWithIf;
    }

    public @NotNull String resolveDisplayName() {
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        if (id != null && !id.isBlank()) {
            return switch (id.trim()) {
                case BUILTIN_IN -> MybatisXBundle.message("foreachCompletion.template.in");
                case BUILTIN_UNION_ALL -> MybatisXBundle.message("foreachCompletion.template.unionAll");
                case BUILTIN_VALUES -> MybatisXBundle.message("foreachCompletion.template.values");
                default -> id.trim();
            };
        }
        return formatAttributesPreview();
    }

    public @NotNull String formatAttributesPreview() {
        StringBuilder sb = new StringBuilder();
        appendAttr(sb, "open", open);
        appendAttr(sb, "separator", separator);
        appendAttr(sb, "close", close);
        return sb.length() == 0 ? "(default)" : sb.toString().trim();
    }

    public @NotNull ForeachTemplateConfig copy() {
        return new ForeachTemplateConfig(
            id, name, enabled, open, separator, close, insertItemBody, resolveEffectiveContextTrigger(), wrapWithIf
        );
    }

    private static @NotNull String normalizeAttr(@Nullable String value) {
        return value == null ? "" : value;
    }

    private static void appendAttr(@NotNull StringBuilder sb, @NotNull String attrName, @Nullable String value) {
        if (value != null && !value.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(attrName).append("=\"").append(value).append('"');
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ForeachTemplateConfig that)) return false;
        return enabled == that.enabled
            && insertItemBody == that.insertItemBody
            && wrapWithIf == that.wrapWithIf
            && Objects.equals(id, that.id)
            && Objects.equals(normalizeAttr(name), normalizeAttr(that.name))
            && Objects.equals(normalizeAttr(open), normalizeAttr(that.open))
            && Objects.equals(normalizeAttr(separator), normalizeAttr(that.separator))
            && Objects.equals(normalizeAttr(close), normalizeAttr(that.close))
            && Objects.equals(resolveEffectiveContextTrigger(), that.resolveEffectiveContextTrigger());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            id, normalizeAttr(name), enabled, normalizeAttr(open), normalizeAttr(separator),
            normalizeAttr(close), insertItemBody, resolveEffectiveContextTrigger(), wrapWithIf
        );
    }
}
