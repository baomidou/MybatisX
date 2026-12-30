package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Pure snapshot of a MyBatis SQL statement extracted from a Mapper XML tag,
 * a Java/Kotlin statement annotation ({@code @Select}/{@code @Insert}/{@code @Update}/{@code @Delete}),
 * or a MyBatis-Plus {@code default} Wrapper method.
 */
public final class SqlStatementSource {

    public enum SourceKind {
        XML,
        ANNOTATION,
        DEFAULT_WRAPPER,
        CALLER_MP
    }

    public record RenderedVariant(
        @NotNull String tagName,
        @NotNull String rawXmlBody,
        @NotNull List<String> warnings
    ) {
    }

    @FunctionalInterface
    public interface LogicDeleteVariantRenderer {
        @NotNull RenderedVariant render(@NotNull LogicDeleteMode mode);
    }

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
    private final SourceKind sourceKind;
    private final List<String> extractionWarnings;
    private final @Nullable LogicDeleteMode logicDeleteMode;
    private final @Nullable LogicDeleteVariantRenderer logicDeleteVariantRenderer;
    private final Map<String, String> initialVariableDefaults;
    private final Set<String> extraDsHints;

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
        this(
            statementKey,
            namespace,
            statementId,
            tagName,
            rawXmlBody,
            sqlFragments,
            javaTypeHints,
            collectionElementHints,
            javaTypeDisplayNames,
            filePath,
            SourceKind.XML,
            List.of(),
            null,
            null
        );
    }

    public SqlStatementSource(@NotNull String statementKey,
                              @NotNull String namespace,
                              @NotNull String statementId,
                              @NotNull String tagName,
                              @NotNull String rawXmlBody,
                              @Nullable Map<String, String> sqlFragments,
                              @Nullable Map<String, SqlVariableType> javaTypeHints,
                              @Nullable Map<String, SqlVariableType> collectionElementHints,
                              @Nullable Map<String, String> javaTypeDisplayNames,
                              @Nullable String filePath,
                              @NotNull SourceKind sourceKind,
                              @Nullable List<String> extractionWarnings,
                              @Nullable LogicDeleteMode logicDeleteMode,
                              @Nullable LogicDeleteVariantRenderer logicDeleteVariantRenderer) {
        this(
            statementKey,
            namespace,
            statementId,
            tagName,
            rawXmlBody,
            sqlFragments,
            javaTypeHints,
            collectionElementHints,
            javaTypeDisplayNames,
            filePath,
            sourceKind,
            extractionWarnings,
            logicDeleteMode,
            logicDeleteVariantRenderer,
            null,
            null
        );
    }

    public SqlStatementSource(@NotNull String statementKey,
                              @NotNull String namespace,
                              @NotNull String statementId,
                              @NotNull String tagName,
                              @NotNull String rawXmlBody,
                              @Nullable Map<String, String> sqlFragments,
                              @Nullable Map<String, SqlVariableType> javaTypeHints,
                              @Nullable Map<String, SqlVariableType> collectionElementHints,
                              @Nullable Map<String, String> javaTypeDisplayNames,
                              @Nullable String filePath,
                              @NotNull SourceKind sourceKind,
                              @Nullable List<String> extractionWarnings,
                              @Nullable LogicDeleteMode logicDeleteMode,
                              @Nullable LogicDeleteVariantRenderer logicDeleteVariantRenderer,
                              @Nullable Map<String, String> initialVariableDefaults,
                              @Nullable Set<String> extraDsHints) {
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
        this.sourceKind = sourceKind;
        this.extractionWarnings = extractionWarnings == null ? List.of() : List.copyOf(extractionWarnings);
        this.logicDeleteMode = logicDeleteMode;
        this.logicDeleteVariantRenderer = logicDeleteVariantRenderer;
        this.initialVariableDefaults = initialVariableDefaults == null || initialVariableDefaults.isEmpty()
            ? Collections.emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<>(initialVariableDefaults));
        this.extraDsHints = extraDsHints == null || extraDsHints.isEmpty()
            ? Collections.emptySet()
            : Collections.unmodifiableSet(new LinkedHashSet<>(extraDsHints));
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

    public @NotNull SourceKind getSourceKind() {
        return sourceKind;
    }

    public @NotNull List<String> getExtractionWarnings() {
        return extractionWarnings;
    }

    public @Nullable LogicDeleteMode getLogicDeleteMode() {
        return logicDeleteMode;
    }

    public boolean supportsLogicDeleteSwitching() {
        return logicDeleteVariantRenderer != null;
    }

    public @NotNull Map<String, String> getInitialVariableDefaults() {
        return initialVariableDefaults;
    }

    public @NotNull Set<String> getExtraDsHints() {
        return extraDsHints;
    }

    public @NotNull SqlStatementSource withCallerContext(@Nullable String overrideStatementKey,
                                                         @Nullable Map<String, String> callerDefaults,
                                                         @Nullable Set<String> callerDsHints) {
        Map<String, String> mergedDefaults = new LinkedHashMap<>(this.initialVariableDefaults);
        if (callerDefaults != null) {
            mergedDefaults.putAll(callerDefaults);
        }
        Set<String> mergedDs = new LinkedHashSet<>(this.extraDsHints);
        if (callerDsHints != null) {
            mergedDs.addAll(callerDsHints);
        }
        return new SqlStatementSource(
            overrideStatementKey != null && !overrideStatementKey.isBlank() ? overrideStatementKey : statementKey,
            namespace,
            statementId,
            tagName,
            rawXmlBody,
            sqlFragments,
            javaTypeHints,
            collectionElementHints,
            javaTypeDisplayNames,
            filePath,
            sourceKind,
            extractionWarnings,
            logicDeleteMode,
            logicDeleteVariantRenderer,
            mergedDefaults,
            mergedDs
        );
    }

    public @NotNull SqlStatementSource withLogicDeleteMode(@NotNull LogicDeleteMode mode) {
        if (logicDeleteVariantRenderer == null) {
            return this;
        }
        RenderedVariant variant = logicDeleteVariantRenderer.render(mode);
        return new SqlStatementSource(
            statementKey,
            namespace,
            statementId,
            variant.tagName(),
            variant.rawXmlBody(),
            sqlFragments,
            javaTypeHints,
            collectionElementHints,
            javaTypeDisplayNames,
            filePath,
            sourceKind,
            variant.warnings(),
            mode,
            logicDeleteVariantRenderer,
            initialVariableDefaults,
            extraDsHints
        );
    }

    public @NotNull String getDisplayTitle() {
        String shortNs = namespace;
        int dot = namespace.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < namespace.length()) {
            shortNs = namespace.substring(dot + 1);
        }
        String name = shortNs.isBlank() ? statementId : (statementId.isBlank() ? shortNs : shortNs + "." + statementId);
        String badge = switch (sourceKind) {
            case ANNOTATION -> "@" + capitalize(tagName);
            case DEFAULT_WRAPPER -> "default";
            case CALLER_MP -> "MP";
            case XML -> "<" + tagName + ">";
        };
        return name.isBlank() ? badge : name + " (" + badge + ")";
    }

    private static @NotNull String capitalize(@NotNull String value) {
        if (value.isBlank()) {
            return value;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
