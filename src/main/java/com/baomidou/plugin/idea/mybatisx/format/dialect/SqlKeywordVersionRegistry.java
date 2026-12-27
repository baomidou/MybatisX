package com.baomidou.plugin.idea.mybatisx.format.dialect;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Registry of version-gated SQL keywords, functions, and data types for mainstream database
 * dialects ({@code mysql}, {@code postgresql}, {@code oracle}).
 * <p>
 * Universal SQL keywords stay always highlighted regardless of database version. Tokens listed in
 * {@code /dialects/versioned-keywords.json} (or overridden by user rules) are enabled only when
 * the effective database version (detected from the bound DataSource or fallen back to the user's
 * configured default version) is greater than or equal to {@code minVersion}.
 * <p>
 * Pure Java with zero IntelliJ Platform dependencies.
 */
public final class SqlKeywordVersionRegistry {

    public static final List<String> SUPPORTED_DIALECTS = List.of("mysql", "postgresql", "oracle");
    private static final String BUILTIN_RESOURCE = "/dialects/versioned-keywords.json";

    /**
     * Core universal SQL keywords that must never be stripped when excluding version-gated tokens.
     */
    private static final Set<String> CORE_UNIVERSAL_KEYWORDS = Set.of(
        "SELECT", "DISTINCT", "ALL", "FROM", "WHERE", "GROUP", "BY", "HAVING",
        "ORDER", "ASC", "DESC", "AS", "ON", "USING", "JOIN", "INNER", "LEFT",
        "RIGHT", "FULL", "OUTER", "CROSS", "NATURAL", "UNION", "INSERT", "INTO",
        "VALUES", "UPDATE", "SET", "DELETE", "CREATE", "ALTER", "DROP", "TABLE",
        "VIEW", "INDEX", "SCHEMA", "PRIMARY", "KEY", "FOREIGN", "REFERENCES",
        "CONSTRAINT", "UNIQUE", "CHECK", "DEFAULT", "NOT", "NULL", "AND", "OR",
        "IN", "EXISTS", "BETWEEN", "LIKE", "IS", "TRUE", "FALSE", "CASE", "THEN",
        "ELSE", "END", "CAST", "FOR", "WAIT", "TRUNCATE", "EXPLAIN", "WHEN", "IF"
    );

    public enum TokenKind {
        KEYWORD,
        FUNCTION,
        DATA_TYPE;

        public static @NotNull TokenKind fromString(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return KEYWORD;
            }
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            if ("FUNCTION".equals(norm) || "FUNC".equals(norm)) {
                return FUNCTION;
            }
            if ("DATA_TYPE".equals(norm) || "DATATYPE".equals(norm) || "TYPE".equals(norm)) {
                return DATA_TYPE;
            }
            return KEYWORD;
        }
    }

    public record KeywordVersionEntry(
        @NotNull String dialect,
        @NotNull TokenKind kind,
        @NotNull String token,
        @Nullable String minVersion,
        boolean enabled,
        boolean builtIn
    ) {
        public KeywordVersionEntry {
            dialect = normalizeDialectKey(dialect);
            kind = kind == null ? TokenKind.KEYWORD : kind;
            token = normalizeToken(token);
            minVersion = (minVersion == null || minVersion.isBlank()) ? null : minVersion.trim();
        }

        public @NotNull EntryKey key() {
            return new EntryKey(dialect, kind, token);
        }

        public @Nullable DbVersion parsedMinVersion() {
            return minVersion == null ? null : DbVersion.parse(minVersion);
        }
    }

    public record EntryKey(@NotNull String dialect, @NotNull TokenKind kind, @NotNull String token) {
    }

    public record UserKeywordVersionConfig(
        @NotNull Map<String, String> defaultVersions,
        @NotNull List<KeywordVersionEntry> customEntries
    ) {
        public static final UserKeywordVersionConfig EMPTY = new UserKeywordVersionConfig(Map.of(), List.of());

        public UserKeywordVersionConfig {
            Map<String, String> normalizedMap = new LinkedHashMap<>();
            if (defaultVersions != null) {
                for (Map.Entry<String, String> e : defaultVersions.entrySet()) {
                    if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null) {
                        normalizedMap.put(normalizeDialectKey(e.getKey()), e.getValue().trim());
                    }
                }
            }
            defaultVersions = Collections.unmodifiableMap(normalizedMap);
            customEntries = customEntries == null ? List.of() : List.copyOf(customEntries);
        }
    }

    private static final String BUILTIN_JSON;
    private static final Map<String, String> BUILTIN_DEFAULT_VERSIONS;
    private static final List<KeywordVersionEntry> BUILTIN_ENTRIES;
    private static final Map<String, List<KeywordVersionEntry>> BUILTIN_BY_DIALECT;

    private static volatile @Nullable Supplier<UserKeywordVersionConfig> userConfigSupplier;
    private static volatile @NotNull UserKeywordVersionConfig cachedUserConfig = UserKeywordVersionConfig.EMPTY;
    private static final Map<String, SqlDialect> APPLIED_CACHE = new ConcurrentHashMap<>();

    static {
        String loaded = loadBuiltInJson();
        BUILTIN_JSON = loaded;
        ParsedCatalog catalog = parseBuiltInCatalog(loaded);
        BUILTIN_DEFAULT_VERSIONS = Collections.unmodifiableMap(catalog.defaultVersions);
        BUILTIN_ENTRIES = Collections.unmodifiableList(catalog.entries);
        Map<String, List<KeywordVersionEntry>> grouped = new LinkedHashMap<>();
        for (KeywordVersionEntry entry : catalog.entries) {
            grouped.computeIfAbsent(entry.dialect(), k -> new ArrayList<>()).add(entry);
        }
        Map<String, List<KeywordVersionEntry>> immutableGrouped = new LinkedHashMap<>();
        for (Map.Entry<String, List<KeywordVersionEntry>> e : grouped.entrySet()) {
            immutableGrouped.put(e.getKey(), Collections.unmodifiableList(e.getValue()));
        }
        BUILTIN_BY_DIALECT = Collections.unmodifiableMap(immutableGrouped);
    }

    private SqlKeywordVersionRegistry() {
    }

    public static @NotNull String getBuiltInCatalogJson() {
        return BUILTIN_JSON;
    }

    public static @NotNull List<KeywordVersionEntry> getBuiltInEntries() {
        return BUILTIN_ENTRIES;
    }

    public static boolean isVersionedDialect(@Nullable String dialectName) {
        if (dialectName == null || dialectName.isBlank()) {
            return false;
        }
        String canonical = BuiltInDialects.canonicalName(dialectName);
        return SUPPORTED_DIALECTS.contains(canonical);
    }

    public static @Nullable String getBuiltInDefaultVersion(@Nullable String dialectName) {
        if (dialectName == null || dialectName.isBlank()) {
            return null;
        }
        String canonical = BuiltInDialects.canonicalName(dialectName);
        return BUILTIN_DEFAULT_VERSIONS.get(canonical);
    }

    public static void setUserConfigSupplier(@Nullable Supplier<UserKeywordVersionConfig> supplier) {
        if (userConfigSupplier != supplier) {
            userConfigSupplier = supplier;
            invalidateUserConfig();
        }
    }

    public static void invalidateUserConfig() {
        cachedUserConfig = UserKeywordVersionConfig.EMPTY;
        APPLIED_CACHE.clear();
    }

    /**
     * Resolves the configured fallback default version for {@code dialectName} when DataSource
     * detection is unavailable or denied.
     * <ul>
     *   <li>If user configured a non-blank default version -> returns parsed {@link DbVersion}.</li>
     *   <li>If user explicitly cleared the default version ({@code ""}) -> returns {@code null}
     *       (only universal/baseline keywords stay highlighted when undetected).</li>
     *   <li>If no user supplier is registered -> returns built-in default version for mainstream dialects.</li>
     * </ul>
     */
    public static @Nullable DbVersion resolveDefaultVersion(@Nullable String dialectName) {
        return resolveDefaultVersion(dialectName, loadCurrentUserConfig());
    }

    public static @Nullable DbVersion resolveDefaultVersion(@Nullable String dialectName,
                                                            @Nullable UserKeywordVersionConfig userConfig) {
        if (dialectName == null || dialectName.isBlank()) {
            return null;
        }
        String canonical = BuiltInDialects.canonicalName(dialectName);
        if (userConfig != null && userConfig.defaultVersions().containsKey(canonical)) {
            String raw = userConfig.defaultVersions().get(canonical);
            return (raw == null || raw.isBlank()) ? null : DbVersion.parse(raw);
        }
        String builtIn = BUILTIN_DEFAULT_VERSIONS.get(canonical);
        return builtIn == null ? null : DbVersion.parse(builtIn);
    }

    /**
     * Returns merged built-in and custom entries for UI table display.
     */
    public static @NotNull List<KeywordVersionEntry> getMergedEntries(@Nullable List<KeywordVersionEntry> customEntries) {
        Map<EntryKey, KeywordVersionEntry> merged = new LinkedHashMap<>();
        for (KeywordVersionEntry builtIn : BUILTIN_ENTRIES) {
            merged.put(builtIn.key(), builtIn);
        }
        if (customEntries != null) {
            for (KeywordVersionEntry custom : customEntries) {
                if (custom != null && !custom.token().isEmpty() && !custom.dialect().isEmpty()) {
                    merged.put(custom.key(), custom);
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    /**
     * Applies version-based keyword/function/dataType gating to {@code base} using built-in catalog
     * merged with the registered user configuration. Results are cached for hot highlighting paths.
     */
    public static @NotNull SqlDialect applyVersion(@Nullable SqlDialect base,
                                                   @Nullable DbVersion effectiveVersion) {
        SqlDialect resolvedBase = base != null ? base : BuiltInDialects.ansi();
        UserKeywordVersionConfig userConfig = loadCurrentUserConfig();
        String cacheKey = resolvedBase.getName()
            + "|" + System.identityHashCode(resolvedBase)
            + "|" + (effectiveVersion == null ? "<none>" : effectiveVersion.toShortString());
        SqlDialect cached = APPLIED_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        SqlDialect applied = applyVersion(resolvedBase, effectiveVersion, userConfig.customEntries());
        if (APPLIED_CACHE.size() > 256) {
            APPLIED_CACHE.clear();
        }
        APPLIED_CACHE.put(cacheKey, applied);
        return applied;
    }

    /**
     * Pure, uncached version-gating computation (used by unit tests and Settings live preview).
     */
    public static @NotNull SqlDialect applyVersion(@Nullable SqlDialect base,
                                                   @Nullable DbVersion effectiveVersion,
                                                   @Nullable List<KeywordVersionEntry> customEntries) {
        SqlDialect resolvedBase = base != null ? base : BuiltInDialects.ansi();
        String exactName = normalizeDialectKey(resolvedBase.getName());
        String canonical = BuiltInDialects.canonicalName(exactName);

        Map<EntryKey, KeywordVersionEntry> rules = collectEffectiveRules(exactName, canonical, customEntries);
        if (rules.isEmpty()) {
            return resolvedBase;
        }

        Set<String> keywords = new LinkedHashSet<>(resolvedBase.getKeywords());
        Set<String> compoundKeywords = new LinkedHashSet<>(resolvedBase.getCompoundKeywords());
        Set<String> functions = new LinkedHashSet<>(resolvedBase.getFunctions());
        Set<String> disabledFunctions = new LinkedHashSet<>(resolvedBase.getDisabledFunctions());
        Set<String> dataTypes = new LinkedHashSet<>(resolvedBase.getDataTypes());

        // Track tokens explicitly enabled by active rules so inactive rules never remove an active token.
        Set<String> enabledSingleKeywords = new LinkedHashSet<>();
        Set<String> enabledCompounds = new LinkedHashSet<>();
        Set<String> enabledFunctions = new LinkedHashSet<>();
        Set<String> enabledDataTypes = new LinkedHashSet<>();

        List<KeywordVersionEntry> inactiveRules = new ArrayList<>();

        for (KeywordVersionEntry rule : rules.values()) {
            if (isRuleActive(rule, effectiveVersion)) {
                String token = rule.token();
                switch (rule.kind()) {
                    case KEYWORD -> {
                        if (token.indexOf(' ') >= 0) {
                            compoundKeywords.add(token);
                            enabledCompounds.add(token);
                            for (String part : token.split(" ")) {
                                keywords.add(part);
                                enabledSingleKeywords.add(part);
                            }
                        } else {
                            keywords.add(token);
                            enabledSingleKeywords.add(token);
                        }
                    }
                    case FUNCTION -> {
                        functions.add(token);
                        disabledFunctions.remove(token);
                        enabledFunctions.add(token);
                    }
                    case DATA_TYPE -> {
                        dataTypes.add(token);
                        enabledDataTypes.add(token);
                    }
                }
            } else {
                inactiveRules.add(rule);
            }
        }

        for (KeywordVersionEntry rule : inactiveRules) {
            String token = rule.token();
            switch (rule.kind()) {
                case KEYWORD -> {
                    if (token.indexOf(' ') >= 0) {
                        if (!enabledCompounds.contains(token)) {
                            compoundKeywords.remove(token);
                        }
                    } else if (!CORE_UNIVERSAL_KEYWORDS.contains(token) && !enabledSingleKeywords.contains(token)) {
                        keywords.remove(token);
                    }
                }
                case FUNCTION -> {
                    if (!enabledFunctions.contains(token)) {
                        functions.remove(token);
                        disabledFunctions.add(token);
                    }
                }
                case DATA_TYPE -> {
                    if (!enabledDataTypes.contains(token)) {
                        dataTypes.remove(token);
                    }
                }
            }
        }

        return new SqlDialect(
            resolvedBase.getName(),
            resolvedBase.getRequestedName(),
            resolvedBase.isFallbackUsed(),
            resolvedBase.getFallbackWarning(),
            keywords,
            compoundKeywords,
            functions,
            disabledFunctions,
            dataTypes,
            resolvedBase.getPrimaryIdentifierQuote(),
            resolvedBase.getRecognizedIdentifierQuotes(),
            resolvedBase.getStringQuotes(),
            resolvedBase.isSupportsDollarQuotedStrings(),
            resolvedBase.isSupportsHashLineComment(),
            resolvedBase.getInheritanceChain()
        );
    }

    private static boolean isRuleActive(@NotNull KeywordVersionEntry rule, @Nullable DbVersion effectiveVersion) {
        if (!rule.enabled()) {
            return false;
        }
        DbVersion required = rule.parsedMinVersion();
        if (required == null) {
            // Blank minVersion means always highlighted regardless of DB version.
            return true;
        }
        return effectiveVersion != null && effectiveVersion.isAtLeast(required);
    }

    private static @NotNull Map<EntryKey, KeywordVersionEntry> collectEffectiveRules(
        @NotNull String exactName,
        @NotNull String canonical,
        @Nullable List<KeywordVersionEntry> customEntries
    ) {
        Map<EntryKey, KeywordVersionEntry> rules = new LinkedHashMap<>();
        List<KeywordVersionEntry> builtInCanonical = BUILTIN_BY_DIALECT.get(canonical);
        if (builtInCanonical != null) {
            for (KeywordVersionEntry entry : builtInCanonical) {
                rules.put(new EntryKey(canonical, entry.kind(), entry.token()), entry);
            }
        }
        if (customEntries != null) {
            for (KeywordVersionEntry custom : customEntries) {
                if (custom == null || custom.token().isEmpty()) {
                    continue;
                }
                String customDialect = custom.dialect();
                if (customDialect.equals(canonical) || customDialect.equals(exactName) || "*".equals(customDialect)) {
                    rules.put(new EntryKey(canonical, custom.kind(), custom.token()), custom);
                }
            }
        }
        return rules;
    }

    private static @NotNull UserKeywordVersionConfig loadCurrentUserConfig() {
        Supplier<UserKeywordVersionConfig> supplier = userConfigSupplier;
        UserKeywordVersionConfig next = UserKeywordVersionConfig.EMPTY;
        if (supplier != null) {
            try {
                UserKeywordVersionConfig supplied = supplier.get();
                if (supplied != null) {
                    next = supplied;
                }
            } catch (RuntimeException ignored) {
                next = UserKeywordVersionConfig.EMPTY;
            }
        }
        if (!Objects.equals(next, cachedUserConfig)) {
            synchronized (SqlKeywordVersionRegistry.class) {
                if (!Objects.equals(next, cachedUserConfig)) {
                    cachedUserConfig = next;
                    APPLIED_CACHE.clear();
                }
            }
        }
        return cachedUserConfig;
    }

    public static @NotNull String normalizeDialectKey(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if ("*".equals(trimmed)) {
            return "*";
        }
        return BuiltInDialects.find(trimmed) != null ? BuiltInDialects.canonicalName(trimmed) : trimmed;
    }

    public static @NotNull String normalizeToken(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private static @NotNull String loadBuiltInJson() {
        try (InputStream in = SqlKeywordVersionRegistry.class.getResourceAsStream(BUILTIN_RESOURCE)) {
            if (in == null) {
                return "{}";
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "{}";
        }
    }

    private record ParsedCatalog(
        Map<String, String> defaultVersions,
        List<KeywordVersionEntry> entries
    ) {
    }

    @SuppressWarnings("unchecked")
    private static @NotNull ParsedCatalog parseBuiltInCatalog(@NotNull String json) {
        Map<String, String> defaults = new LinkedHashMap<>();
        List<KeywordVersionEntry> entries = new ArrayList<>();
        if (json.isBlank()) {
            return new ParsedCatalog(defaults, entries);
        }
        try {
            Object rootObj = MiniJsonParser.parse(json);
            if (!(rootObj instanceof Map<?, ?> rootMap)) {
                return new ParsedCatalog(defaults, entries);
            }
            Object dialectsObj = rootMap.get("dialects");
            if (!(dialectsObj instanceof Map<?, ?> dialectsMap)) {
                return new ParsedCatalog(defaults, entries);
            }
            for (Map.Entry<?, ?> dialectEntry : dialectsMap.entrySet()) {
                String dialectKey = normalizeDialectKey(String.valueOf(dialectEntry.getKey()));
                if (dialectKey.isEmpty() || !(dialectEntry.getValue() instanceof Map<?, ?> dialectSpec)) {
                    continue;
                }
                Object defVer = dialectSpec.get("defaultVersion");
                if (defVer instanceof String s && !s.isBlank()) {
                    defaults.put(dialectKey, s.trim());
                }
                Object rawEntries = dialectSpec.get("entries");
                if (!(rawEntries instanceof List<?> list)) {
                    continue;
                }
                Map<EntryKey, KeywordVersionEntry> dedup = new LinkedHashMap<>();
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> spec)) {
                        continue;
                    }
                    String minVersion = spec.get("minVersion") instanceof String s ? s.trim() : null;
                    addTokens(dedup, dialectKey, TokenKind.KEYWORD, spec.get("keywords"), minVersion);
                    addTokens(dedup, dialectKey, TokenKind.FUNCTION, spec.get("functions"), minVersion);
                    addTokens(dedup, dialectKey, TokenKind.DATA_TYPE, spec.get("dataTypes"), minVersion);
                }
                entries.addAll(dedup.values());
            }
        } catch (RuntimeException ignored) {
        }
        return new ParsedCatalog(defaults, entries);
    }

    private static void addTokens(@NotNull Map<EntryKey, KeywordVersionEntry> dedup,
                                  @NotNull String dialectKey,
                                  @NotNull TokenKind kind,
                                  @Nullable Object rawList,
                                  @Nullable String minVersion) {
        if (!(rawList instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (!(item instanceof String rawToken) || rawToken.isBlank()) {
                continue;
            }
            KeywordVersionEntry entry = new KeywordVersionEntry(dialectKey, kind, rawToken, minVersion, true, true);
            if (!entry.token().isEmpty()) {
                dedup.putIfAbsent(entry.key(), entry);
            }
        }
    }
}
