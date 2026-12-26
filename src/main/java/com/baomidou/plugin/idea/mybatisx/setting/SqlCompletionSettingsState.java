package com.baomidou.plugin.idea.mybatisx.setting;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistent global settings for smart MyBatis XML &amp; SQL completion under
 * {@code Settings -> Tools -> MybatisX -> SQL Language & Editing -> SQL Smart Completion}.
 */
public class SqlCompletionSettingsState implements Serializable {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private @Nullable Boolean enableSmartTagCompletion;
    private @Nullable Boolean expandTemplatesInTestAttribute;
    private @Nullable Boolean autoAddContextClauseInIf;
    private @Nullable Boolean enableIncludeSqlCompletion;
    private @Nullable List<IfTestRuleConfig> ifTestRules;
    private @Nullable List<SqlSnippetTemplateConfig> snippetTemplates;

    public SqlCompletionSettingsState() {
    }

    public @Nullable Boolean getEnableSmartTagCompletion() {
        return enableSmartTagCompletion;
    }

    public void setEnableSmartTagCompletion(@Nullable Boolean enableSmartTagCompletion) {
        this.enableSmartTagCompletion = enableSmartTagCompletion;
    }

    public boolean isSmartTagCompletionEnabled() {
        return !Boolean.FALSE.equals(enableSmartTagCompletion);
    }

    public @Nullable Boolean getExpandTemplatesInTestAttribute() {
        return expandTemplatesInTestAttribute;
    }

    public void setExpandTemplatesInTestAttribute(@Nullable Boolean expandTemplatesInTestAttribute) {
        this.expandTemplatesInTestAttribute = expandTemplatesInTestAttribute;
    }

    public boolean isExpandTemplatesInTestAttributeEnabled() {
        return !Boolean.FALSE.equals(expandTemplatesInTestAttribute);
    }

    public @Nullable Boolean getAutoAddContextClauseInIf() {
        return autoAddContextClauseInIf;
    }

    public void setAutoAddContextClauseInIf(@Nullable Boolean autoAddContextClauseInIf) {
        this.autoAddContextClauseInIf = autoAddContextClauseInIf;
    }

    public boolean isAutoAddContextClauseInIfEnabled() {
        return !Boolean.FALSE.equals(autoAddContextClauseInIf);
    }

    public @Nullable Boolean getEnableIncludeSqlCompletion() {
        return enableIncludeSqlCompletion;
    }

    public void setEnableIncludeSqlCompletion(@Nullable Boolean enableIncludeSqlCompletion) {
        this.enableIncludeSqlCompletion = enableIncludeSqlCompletion;
    }

    public boolean isIncludeSqlCompletionEnabled() {
        return !Boolean.FALSE.equals(enableIncludeSqlCompletion);
    }

    public @Nullable List<IfTestRuleConfig> getIfTestRules() {
        return ifTestRules;
    }

    public void setIfTestRules(@Nullable List<IfTestRuleConfig> ifTestRules) {
        if (ifTestRules == null) {
            this.ifTestRules = null;
            return;
        }
        List<IfTestRuleConfig> copy = new ArrayList<>(ifTestRules.size());
        for (IfTestRuleConfig rule : ifTestRules) {
            if (rule != null) {
                copy.add(rule.copy());
            }
        }
        this.ifTestRules = copy;
    }

    /**
     * Resolves all five type-category rules in canonical enum order, backfilling any missing
     * categories with built-in defaults.
     */
    public @NotNull List<IfTestRuleConfig> resolveIfTestRules() {
        Map<IfTestTypeCategory, IfTestRuleConfig> byCat = new EnumMap<>(IfTestTypeCategory.class);
        if (ifTestRules != null) {
            for (IfTestRuleConfig rule : ifTestRules) {
                if (rule != null) {
                    byCat.put(rule.resolveCategory(), rule.copy());
                }
            }
        }
        List<IfTestRuleConfig> result = new ArrayList<>(IfTestTypeCategory.values().length);
        for (IfTestTypeCategory cat : IfTestTypeCategory.values()) {
            IfTestRuleConfig existing = byCat.get(cat);
            result.add(existing != null ? existing : new IfTestRuleConfig(cat, true, cat.defaultExpressionTemplate()));
        }
        return result;
    }

    public @NotNull IfTestRuleConfig resolveIfTestRule(@NotNull IfTestTypeCategory category) {
        for (IfTestRuleConfig rule : resolveIfTestRules()) {
            if (rule.resolveCategory() == category) {
                return rule;
            }
        }
        return new IfTestRuleConfig(category, true, category.defaultExpressionTemplate());
    }

    public @Nullable List<SqlSnippetTemplateConfig> getSnippetTemplates() {
        return snippetTemplates;
    }

    public void setSnippetTemplates(@Nullable List<SqlSnippetTemplateConfig> snippetTemplates) {
        if (snippetTemplates == null) {
            this.snippetTemplates = null;
            return;
        }
        List<SqlSnippetTemplateConfig> copy = new ArrayList<>(snippetTemplates.size());
        for (SqlSnippetTemplateConfig tpl : snippetTemplates) {
            if (tpl != null) {
                copy.add(tpl.copy());
            }
        }
        this.snippetTemplates = copy;
    }

    public @NotNull List<SqlSnippetTemplateConfig> resolveSnippetTemplates() {
        if (snippetTemplates == null) {
            return SqlSnippetTemplateConfig.defaultTemplates();
        }
        List<SqlSnippetTemplateConfig> copy = new ArrayList<>(snippetTemplates.size());
        for (SqlSnippetTemplateConfig tpl : snippetTemplates) {
            if (tpl != null) {
                copy.add(tpl.copy());
            }
        }
        return copy;
    }

    public @NotNull List<SqlSnippetTemplateConfig> resolveEnabledSnippetTemplates() {
        List<SqlSnippetTemplateConfig> enabled = new ArrayList<>();
        for (SqlSnippetTemplateConfig tpl : resolveSnippetTemplates()) {
            if (tpl.isEnabled()) {
                enabled.add(tpl);
            }
        }
        return enabled;
    }

    public @NotNull SqlCompletionSettingsState copy() {
        SqlCompletionSettingsState copy = new SqlCompletionSettingsState();
        copy.enableSmartTagCompletion = this.enableSmartTagCompletion;
        copy.expandTemplatesInTestAttribute = this.expandTemplatesInTestAttribute;
        copy.autoAddContextClauseInIf = this.autoAddContextClauseInIf;
        copy.enableIncludeSqlCompletion = this.enableIncludeSqlCompletion;
        copy.setIfTestRules(this.ifTestRules);
        copy.setSnippetTemplates(this.snippetTemplates);
        return copy;
    }

    public @NotNull SqlCompletionSettingsState normalized() {
        SqlCompletionSettingsState copy = new SqlCompletionSettingsState();
        copy.enableSmartTagCompletion = isSmartTagCompletionEnabled();
        copy.expandTemplatesInTestAttribute = isExpandTemplatesInTestAttributeEnabled();
        copy.autoAddContextClauseInIf = isAutoAddContextClauseInIfEnabled();
        copy.enableIncludeSqlCompletion = isIncludeSqlCompletionEnabled();
        copy.setIfTestRules(resolveIfTestRules());
        copy.setSnippetTemplates(resolveSnippetTemplates());
        return copy;
    }

    /**
     * Serializes a complete completion configuration bundle (general, {@code <if>} rules,
     * {@code <foreach>} settings, and tag/syntax templates) to formatted JSON for sharing.
     */
    public static @NotNull String exportBundleToJson(@NotNull SqlCompletionSettingsState completionState,
                                                     @NotNull ForeachCompletionSettingsState foreachState) {
        CompletionConfigBundle bundle = new CompletionConfigBundle();
        bundle.version = 1;
        bundle.sqlCompletion = completionState.normalized();
        bundle.foreachCompletion = foreachState.normalized();
        return GSON.toJson(bundle);
    }

    /**
     * Parses a completion configuration bundle JSON exported by {@link #exportBundleToJson}.
     */
    public static @NotNull CompletionConfigBundle importBundleFromJson(@NotNull String json) {
        if (json.isBlank()) {
            throw new IllegalArgumentException("Empty JSON");
        }
        final CompletionConfigBundle parsed;
        try {
            parsed = GSON.fromJson(json, CompletionConfigBundle.class);
        } catch (JsonSyntaxException ex) {
            throw new IllegalArgumentException(ex.getMessage(), ex);
        }
        if (parsed == null || (parsed.sqlCompletion == null && parsed.foreachCompletion == null)) {
            throw new IllegalArgumentException("JSON must contain sqlCompletion or foreachCompletion");
        }
        CompletionConfigBundle sanitized = new CompletionConfigBundle();
        sanitized.version = parsed.version <= 0 ? 1 : parsed.version;
        sanitized.sqlCompletion = parsed.sqlCompletion == null ? null : parsed.sqlCompletion.normalized();
        sanitized.foreachCompletion = parsed.foreachCompletion == null ? null : parsed.foreachCompletion.normalized();
        return sanitized;
    }

    public static final class CompletionConfigBundle {
        public int version = 1;
        public @Nullable SqlCompletionSettingsState sqlCompletion;
        public @Nullable ForeachCompletionSettingsState foreachCompletion;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SqlCompletionSettingsState that)) return false;
        return isSmartTagCompletionEnabled() == that.isSmartTagCompletionEnabled()
            && isExpandTemplatesInTestAttributeEnabled() == that.isExpandTemplatesInTestAttributeEnabled()
            && isAutoAddContextClauseInIfEnabled() == that.isAutoAddContextClauseInIfEnabled()
            && isIncludeSqlCompletionEnabled() == that.isIncludeSqlCompletionEnabled()
            && Objects.equals(resolveIfTestRules(), that.resolveIfTestRules())
            && Objects.equals(resolveSnippetTemplates(), that.resolveSnippetTemplates());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            isSmartTagCompletionEnabled(),
            isExpandTemplatesInTestAttributeEnabled(),
            isAutoAddContextClauseInIfEnabled(),
            isIncludeSqlCompletionEnabled(),
            resolveIfTestRules(),
            resolveSnippetTemplates()
        );
    }
}
