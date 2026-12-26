package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Configurable {@code <if test="...">} expression template for a specific Java type category.
 * Uses {@code ${param}} as the variable placeholder (e.g. {@code ${param} != null and ${param} != ''}).
 */
public class IfTestRuleConfig implements Serializable {

    private @Nullable String category;
    private boolean enabled = true;
    private @Nullable String expressionTemplate;

    public IfTestRuleConfig() {
    }

    public IfTestRuleConfig(@NotNull IfTestTypeCategory category,
                            boolean enabled,
                            @NotNull String expressionTemplate) {
        this.category = category.name();
        this.enabled = enabled;
        this.expressionTemplate = expressionTemplate.trim();
    }

    public static @NotNull List<IfTestRuleConfig> defaultRules() {
        List<IfTestRuleConfig> rules = new ArrayList<>(IfTestTypeCategory.values().length);
        for (IfTestTypeCategory cat : IfTestTypeCategory.values()) {
            rules.add(new IfTestRuleConfig(cat, true, cat.defaultExpressionTemplate()));
        }
        return rules;
    }

    public @Nullable String getCategory() {
        return category;
    }

    public void setCategory(@Nullable String category) {
        this.category = category;
    }

    public @NotNull IfTestTypeCategory resolveCategory() {
        return IfTestTypeCategory.fromCode(category);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public @Nullable String getExpressionTemplate() {
        return expressionTemplate;
    }

    public void setExpressionTemplate(@Nullable String expressionTemplate) {
        this.expressionTemplate = expressionTemplate == null ? "" : expressionTemplate.trim();
    }

    public @NotNull String resolveExpressionTemplate() {
        if (expressionTemplate == null || expressionTemplate.isBlank()) {
            return resolveCategory().defaultExpressionTemplate();
        }
        return expressionTemplate.trim();
    }

    /**
     * Renders the OGNL test expression by replacing {@code ${param}} (and {@code $PARAM$})
     * with the target parameter name.
     */
    public @NotNull String render(@NotNull String paramName) {
        String tpl = resolveExpressionTemplate();
        return tpl.replace("${param}", paramName)
            .replace("$PARAM$", paramName);
    }

    public @NotNull IfTestRuleConfig copy() {
        return new IfTestRuleConfig(resolveCategory(), enabled, resolveExpressionTemplate());
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof IfTestRuleConfig that)) return false;
        return enabled == that.enabled
            && resolveCategory() == that.resolveCategory()
            && Objects.equals(resolveExpressionTemplate(), that.resolveExpressionTemplate());
    }

    @Override
    public int hashCode() {
        return Objects.hash(resolveCategory(), enabled, resolveExpressionTemplate());
    }
}
