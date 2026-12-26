package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persistent global settings for smart {@code <foreach>} completion in {@link MybatisXSettings}.
 */
public class ForeachCompletionSettingsState implements Serializable {

    private @Nullable Boolean prioritizeCollections;
    private @Nullable Boolean expandTemplatesInCollection;
    private @Nullable Boolean autoIndexForMap;
    private @Nullable String itemNamingStrategy;
    private @Nullable List<ForeachTemplateConfig> templates;

    public ForeachCompletionSettingsState() {
    }

    public @Nullable Boolean getPrioritizeCollections() {
        return prioritizeCollections;
    }

    public void setPrioritizeCollections(@Nullable Boolean prioritizeCollections) {
        this.prioritizeCollections = prioritizeCollections;
    }

    public boolean isPrioritizeCollectionsEnabled() {
        return !Boolean.FALSE.equals(prioritizeCollections);
    }

    public @Nullable Boolean getExpandTemplatesInCollection() {
        return expandTemplatesInCollection;
    }

    public void setExpandTemplatesInCollection(@Nullable Boolean expandTemplatesInCollection) {
        this.expandTemplatesInCollection = expandTemplatesInCollection;
    }

    public boolean isExpandTemplatesInCollectionEnabled() {
        return !Boolean.FALSE.equals(expandTemplatesInCollection);
    }

    public @Nullable Boolean getAutoIndexForMap() {
        return autoIndexForMap;
    }

    public void setAutoIndexForMap(@Nullable Boolean autoIndexForMap) {
        this.autoIndexForMap = autoIndexForMap;
    }

    public boolean isAutoIndexForMapEnabled() {
        return !Boolean.FALSE.equals(autoIndexForMap);
    }

    public @Nullable String getItemNamingStrategy() {
        return itemNamingStrategy;
    }

    public void setItemNamingStrategy(@Nullable String itemNamingStrategy) {
        this.itemNamingStrategy = itemNamingStrategy;
    }

    public @NotNull ForeachItemNamingStrategy resolveItemNamingStrategy() {
        return ForeachItemNamingStrategy.fromCode(itemNamingStrategy);
    }

    public void setItemNamingStrategyOption(@Nullable ForeachItemNamingStrategy strategy) {
        this.itemNamingStrategy = (strategy == null ? ForeachItemNamingStrategy.SMART_SINGULAR : strategy).name();
    }

    public @Nullable List<ForeachTemplateConfig> getTemplates() {
        return templates;
    }

    public void setTemplates(@Nullable List<ForeachTemplateConfig> templates) {
        if (templates == null) {
            this.templates = null;
            return;
        }
        List<ForeachTemplateConfig> copy = new ArrayList<>(templates.size());
        for (ForeachTemplateConfig tpl : templates) {
            if (tpl != null) {
                copy.add(tpl.copy());
            }
        }
        this.templates = copy;
    }

    public @NotNull List<ForeachTemplateConfig> resolveTemplates() {
        if (templates == null) {
            return ForeachTemplateConfig.defaultTemplates();
        }
        List<ForeachTemplateConfig> copy = new ArrayList<>(templates.size());
        for (ForeachTemplateConfig tpl : templates) {
            if (tpl != null) {
                copy.add(tpl.copy());
            }
        }
        return copy;
    }

    public @NotNull List<ForeachTemplateConfig> resolveEnabledTemplates() {
        List<ForeachTemplateConfig> enabled = new ArrayList<>();
        for (ForeachTemplateConfig tpl : resolveTemplates()) {
            if (tpl.isEnabled()) {
                enabled.add(tpl);
            }
        }
        return enabled;
    }

    public @NotNull ForeachCompletionSettingsState copy() {
        ForeachCompletionSettingsState copy = new ForeachCompletionSettingsState();
        copy.prioritizeCollections = this.prioritizeCollections;
        copy.expandTemplatesInCollection = this.expandTemplatesInCollection;
        copy.autoIndexForMap = this.autoIndexForMap;
        copy.itemNamingStrategy = this.itemNamingStrategy;
        copy.setTemplates(this.templates);
        return copy;
    }

    public @NotNull ForeachCompletionSettingsState normalized() {
        ForeachCompletionSettingsState copy = new ForeachCompletionSettingsState();
        copy.prioritizeCollections = isPrioritizeCollectionsEnabled();
        copy.expandTemplatesInCollection = isExpandTemplatesInCollectionEnabled();
        copy.autoIndexForMap = isAutoIndexForMapEnabled();
        copy.itemNamingStrategy = resolveItemNamingStrategy().name();
        copy.setTemplates(resolveTemplates());
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ForeachCompletionSettingsState that)) return false;
        return isPrioritizeCollectionsEnabled() == that.isPrioritizeCollectionsEnabled()
            && isExpandTemplatesInCollectionEnabled() == that.isExpandTemplatesInCollectionEnabled()
            && isAutoIndexForMapEnabled() == that.isAutoIndexForMapEnabled()
            && resolveItemNamingStrategy() == that.resolveItemNamingStrategy()
            && Objects.equals(resolveTemplates(), that.resolveTemplates());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            isPrioritizeCollectionsEnabled(),
            isExpandTemplatesInCollectionEnabled(),
            isAutoIndexForMapEnabled(),
            resolveItemNamingStrategy(),
            resolveTemplates()
        );
    }
}
