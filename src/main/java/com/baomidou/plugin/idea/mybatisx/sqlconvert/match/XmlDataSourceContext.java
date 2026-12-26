package com.baomidou.plugin.idea.mybatisx.sqlconvert.match;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser.ParsedJdbcUrl;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor.SqlTableRef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java immutable snapshot of project/module/SQL clues extracted from a Mapper XML file
 * and its owning engineering project (module hierarchy, Spring/JDBC configs, SQL table references,
 * {@code @DS} hints, and domain tokens).
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class XmlDataSourceContext {

    public record JdbcEndpointHint(@NotNull ParsedJdbcUrl parsedUrl,
                                   @Nullable String configKey,
                                   @Nullable String profile,
                                   boolean activeProfileMatch,
                                   int moduleTier) {
    }

    private final String scopeKey;
    private final @Nullable String engineeringRootName;
    private final @Nullable String moduleName;
    private final @Nullable String relativeXmlPath;
    private final @NotNull String namespace;
    private final @NotNull Set<String> applicationNames;
    private final @NotNull Set<String> dsAnnotationHints;
    private final @NotNull List<SqlTableRef> referencedTables;
    private final @NotNull List<JdbcEndpointHint> jdbcEndpoints;
    private final @NotNull Set<String> nameTokens;

    public XmlDataSourceContext(@NotNull String scopeKey,
                                @Nullable String engineeringRootName,
                                @Nullable String moduleName,
                                @Nullable String relativeXmlPath,
                                @NotNull String namespace,
                                @NotNull Set<String> applicationNames,
                                @NotNull Set<String> dsAnnotationHints,
                                @NotNull List<SqlTableRef> referencedTables,
                                @NotNull List<JdbcEndpointHint> jdbcEndpoints,
                                @NotNull Set<String> nameTokens) {
        this.scopeKey = scopeKey;
        this.engineeringRootName = engineeringRootName;
        this.moduleName = moduleName;
        this.relativeXmlPath = relativeXmlPath;
        this.namespace = namespace;
        this.applicationNames = Collections.unmodifiableSet(new LinkedHashSet<>(applicationNames));
        this.dsAnnotationHints = Collections.unmodifiableSet(new LinkedHashSet<>(dsAnnotationHints));
        this.referencedTables = List.copyOf(referencedTables);
        this.jdbcEndpoints = List.copyOf(jdbcEndpoints);
        this.nameTokens = Collections.unmodifiableSet(new LinkedHashSet<>(nameTokens));
    }

    public @NotNull String getScopeKey() {
        return scopeKey;
    }

    public @Nullable String getEngineeringRootName() {
        return engineeringRootName;
    }

    public @Nullable String getModuleName() {
        return moduleName;
    }

    public @Nullable String getRelativeXmlPath() {
        return relativeXmlPath;
    }

    public @NotNull String getNamespace() {
        return namespace;
    }

    public @NotNull Set<String> getApplicationNames() {
        return applicationNames;
    }

    public @NotNull Set<String> getDsAnnotationHints() {
        return dsAnnotationHints;
    }

    public @NotNull List<SqlTableRef> getReferencedTables() {
        return referencedTables;
    }

    public @NotNull Set<String> getReferencedTableNames() {
        Set<String> names = new LinkedHashSet<>();
        for (SqlTableRef ref : referencedTables) {
            names.add(ref.tableName());
        }
        return names;
    }

    public @NotNull Set<String> getExplicitSqlSchemas() {
        Set<String> schemas = new LinkedHashSet<>();
        for (SqlTableRef ref : referencedTables) {
            String s = ref.normalizedSchema();
            if (s != null && !s.isBlank()) {
                schemas.add(s);
            }
        }
        return schemas;
    }

    public @NotNull List<JdbcEndpointHint> getJdbcEndpoints() {
        return jdbcEndpoints;
    }

    public @NotNull Set<String> getNameTokens() {
        return nameTokens;
    }

    public @NotNull Set<String> getTablePrefixTokens() {
        Set<String> prefixes = new LinkedHashSet<>();
        for (SqlTableRef ref : referencedTables) {
            String lower = ref.normalizedTableName();
            int idx = lower.indexOf('_');
            if (idx >= 2) {
                String prefix = lower.substring(0, idx);
                if (!prefix.equals("tb") && !prefix.equals("tbl") && !prefix.equals("sys") && !prefix.equals("base")) {
                    prefixes.add(prefix);
                }
            }
        }
        return prefixes;
    }

    public static @NotNull XmlDataSourceContext empty(@NotNull String scopeKey) {
        return new XmlDataSourceContext(
            scopeKey, null, null, null, "",
            Set.of(), Set.of(), List.of(), List.of(), Set.of()
        );
    }

    public static @NotNull Set<String> tokenizeIdentifier(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        // Split on non-alphanumeric boundaries and camelCase humps
        String spaced = raw.replaceAll("([a-z0-9])([A-Z])", "$1 $2");
        for (String part : spaced.split("[^a-zA-Z0-9]+")) {
            String lower = part.trim().toLowerCase(Locale.ROOT);
            if (lower.length() >= 2) {
                tokens.add(lower);
            }
        }
        return tokens;
    }
}
