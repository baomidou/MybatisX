package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Pure snapshot of a MyBatis XML statement extracted from a Mapper XML file.
 */
public final class SqlStatementSource {

    @FunctionalInterface
    public interface SqlFragmentResolver {
        @NotNull Optional<String> resolve(@NotNull String refid);

        static SqlFragmentResolver fromMap(@Nullable Map<String, String> fragments) {
            if (fragments == null || fragments.isEmpty()) {
                return refid -> Optional.empty();
            }
            return refid -> Optional.ofNullable(fragments.get(refid));
        }
    }

    private final String statementKey;
    private final String namespace;
    private final String statementId;
    private final String tagName;
    private final String rawXmlBody;
    private final Map<String, String> sqlFragments;
    private final Map<String, SqlVariableType> javaTypeHints;
    private final Map<String, SqlVariableType> collectionElementHints;
    private final Map<String, String> javaTypeDisplayNames;
    private final @Nullable String filePath;

    public SqlStatementSource(@NotNull String statementKey,
                              @NotNull String namespace,
                              @NotNull String statementId,
                              @NotNull String tagName,
                              @NotNull String rawXmlBody,
                              @Nullable Map<String, String> sqlFragments,
                              @Nullable Map<String, SqlVariableType> javaTypeHints,
                              @Nullable Map<String, SqlVariableType> collectionElementHints,
                              @Nullable Map<String, String> javaTypeDisplayNames,
                              @Nullable String filePath) {
        this.statementKey = statementKey;
        this.namespace = namespace;
        this.statementId = statementId;
        this.tagName = tagName;
        this.rawXmlBody = rawXmlBody;
        this.sqlFragments = sqlFragments == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(sqlFragments));
        this.javaTypeHints = javaTypeHints == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(javaTypeHints));
        this.collectionElementHints = collectionElementHints == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(collectionElementHints));
        this.javaTypeDisplayNames = javaTypeDisplayNames == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(javaTypeDisplayNames));
        this.filePath = filePath;
    }

    public @NotNull String getStatementKey() {
        return statementKey;
    }

    public @NotNull String getNamespace() {
        return namespace;
    }

    public @NotNull String getStatementId() {
        return statementId;
    }

    public @NotNull String getTagName() {
        return tagName;
    }

    public @NotNull String getRawXmlBody() {
        return rawXmlBody;
    }

    public @NotNull Map<String, String> getSqlFragments() {
        return sqlFragments;
    }

    public @NotNull SqlFragmentResolver getFragmentResolver() {
        return SqlFragmentResolver.fromMap(sqlFragments);
    }

    public @NotNull Map<String, SqlVariableType> getJavaTypeHints() {
        return javaTypeHints;
    }

    public @NotNull Map<String, SqlVariableType> getCollectionElementHints() {
        return collectionElementHints;
    }

    public @NotNull Map<String, String> getJavaTypeDisplayNames() {
        return javaTypeDisplayNames;
    }

    public @Nullable String getFilePath() {
        return filePath;
    }

    public @NotNull String getDisplayTitle() {
        String shortNs = namespace;
        int dot = namespace.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < namespace.length()) {
            shortNs = namespace.substring(dot + 1);
        }
        String name = shortNs.isBlank() ? statementId : (statementId.isBlank() ? shortNs : shortNs + "." + statementId);
        return name.isBlank() ? "<" + tagName + ">" : name + " (<" + tagName + ">)";
    }
}
