package com.baomidou.plugin.idea.mybatisx.index;

import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * 单个 MyBatis Mapper XML 在 {@link MybatisMapperXmlIndex} 中的轻量索引值。
 * 仅保存直接子语句标签（select / insert / update / delete）的 id 集合，避免索引与查询期解析完整 XML AST/DOM。
 */
public final class MybatisMapperXmlIndexData {

    public static final MybatisMapperXmlIndexData EMPTY = new MybatisMapperXmlIndexData(Collections.emptySet());

    @NotNull
    private final Set<String> statementIds;

    public MybatisMapperXmlIndexData(@NotNull Collection<String> statementIds) {
        if (statementIds.isEmpty()) {
            this.statementIds = Collections.emptySet();
        } else {
            this.statementIds = Collections.unmodifiableSet(new LinkedHashSet<>(statementIds));
        }
    }

    @NotNull
    public Set<String> getStatementIds() {
        return statementIds;
    }

    public boolean containsStatementId(@NotNull String id) {
        return statementIds.contains(id);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MybatisMapperXmlIndexData that)) {
            return false;
        }
        return Objects.equals(statementIds, that.statementIds);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(statementIds);
    }

    @Override
    public String toString() {
        return "MybatisMapperXmlIndexData{statementIds=" + statementIds + '}';
    }
}
