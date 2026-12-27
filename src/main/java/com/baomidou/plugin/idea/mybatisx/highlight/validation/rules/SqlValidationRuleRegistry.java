package com.baomidou.plugin.idea.mybatisx.highlight.validation.rules;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Resolves effective {@link SqlValidationRuleSet} instances by merging built-in JSON rules
 * ({@code /dialects/validation-rules.json}) with optional user-configured JSON overrides.
 * <p>
 * Resolution precedence (later entries extend, exclude, or disable earlier ones):
 * <ol>
 *   <li>Built-in {@code "*"}</li>
 *   <li>Built-in ancestor chain from {@link SqlDialect#getInheritanceChain()} (root to nearest parent)</li>
 *   <li>Built-in {@code <canonicalDialect>} (and {@code <exactDialectName>} when different)</li>
 *   <li>User {@code "*"}</li>
 *   <li>User ancestor chain (root to nearest parent)</li>
 *   <li>User {@code <canonicalDialect>} (and {@code <exactDialectName>} when different)</li>
 * </ol>
 */
public final class SqlValidationRuleRegistry {

    private static final String BUILTIN_RESOURCE = "/dialects/validation-rules.json";
    private static final String BUILTIN_JSON;
    private static final Map<String, SqlValidationRuleSet> BUILTIN_CATALOG;

    private static volatile @Nullable Supplier<String> userRulesSupplier;
    private static volatile @Nullable String cachedUserJson;
    private static volatile @NotNull Map<String, SqlValidationRuleSet> cachedUserCatalog = Map.of();
    private static final Map<String, SqlValidationRuleSet> RESOLVED_CACHE = new ConcurrentHashMap<>();

    static {
        String loaded = loadBuiltInJson();
        BUILTIN_JSON = loaded;
        Map<String, SqlValidationRuleSet> parsed;
        try {
            parsed = SqlValidationRuleSet.parseCatalogJson(loaded);
        } catch (IllegalArgumentException ignored) {
            parsed = Map.of();
        }
        BUILTIN_CATALOG = parsed;
    }

    private SqlValidationRuleRegistry() {
    }

    public static @NotNull String getBuiltInRulesJson() {
        return BUILTIN_JSON;
    }

    /**
     * Registers a lazy supplier returning the persisted user JSON rules (typically backed by
     * {@code MybatisXSettings}). Calling this multiple times is safe and cheap.
     */
    public static void setUserRulesSupplier(@Nullable Supplier<String> supplier) {
        if (userRulesSupplier != supplier) {
            userRulesSupplier = supplier;
            invalidateUserRules();
        }
    }

    public static void invalidateUserRules() {
        cachedUserJson = null;
        cachedUserCatalog = Map.of();
        RESOLVED_CACHE.clear();
    }

    /**
     * Validates user-supplied rules JSON and returns a human-readable error message when invalid,
     * or {@code null} when valid (or blank).
     */
    public static @Nullable String validateRulesJson(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            SqlValidationRuleSet.parseCatalogJson(json);
            return null;
        } catch (IllegalArgumentException ex) {
            return ex.getMessage();
        }
    }

    /**
     * Resolves the effective rule set for {@code dialect} using built-in rules plus the currently
     * registered user rules provider (if any).
     */
    public static @NotNull SqlValidationRuleSet resolve(@Nullable SqlDialect dialect) {
        String dialectName = (dialect == null || dialect.getName() == null || dialect.getName().isBlank())
            ? "ansi"
            : dialect.getName().trim().toLowerCase(Locale.ROOT);
        String canonical = BuiltInDialects.canonicalName(dialectName);

        Supplier<String> supplier = userRulesSupplier;
        String rawUserJson = null;
        if (supplier != null) {
            try {
                rawUserJson = supplier.get();
            } catch (RuntimeException ignored) {
                rawUserJson = null;
            }
        }
        String normalizedUserJson = (rawUserJson == null || rawUserJson.isBlank()) ? null : rawUserJson;
        if (!Objects.equals(normalizedUserJson, cachedUserJson)) {
            synchronized (SqlValidationRuleRegistry.class) {
                if (!Objects.equals(normalizedUserJson, cachedUserJson)) {
                    Map<String, SqlValidationRuleSet> nextCatalog = Map.of();
                    if (normalizedUserJson != null) {
                        try {
                            nextCatalog = SqlValidationRuleSet.parseCatalogJson(normalizedUserJson);
                        } catch (IllegalArgumentException ignored) {
                            // Ignore malformed persisted rules safely in background editor daemon
                            nextCatalog = Map.of();
                        }
                    }
                    cachedUserCatalog = nextCatalog;
                    cachedUserJson = normalizedUserJson;
                    RESOLVED_CACHE.clear();
                }
            }
        }

        List<String> chain = (dialect == null) ? List.of() : dialect.getInheritanceChain();
        String cacheKey = dialectName + "|" + canonical + "|" + String.join(",", chain);
        return RESOLVED_CACHE.computeIfAbsent(cacheKey, k -> mergeFor(dialectName, canonical, chain, cachedUserCatalog));
    }

    /**
     * Resolves rules for {@code dialect} merged with an explicit {@code customRulesJson} payload
     * (without mutating global caches; ideal for unit tests and live preview).
     */
    public static @NotNull SqlValidationRuleSet resolve(@Nullable SqlDialect dialect,
                                                        @Nullable String customRulesJson) {
        String dialectName = (dialect == null || dialect.getName() == null || dialect.getName().isBlank())
            ? "ansi"
            : dialect.getName().trim().toLowerCase(Locale.ROOT);
        String canonical = BuiltInDialects.canonicalName(dialectName);
        List<String> chain = (dialect == null) ? List.of() : dialect.getInheritanceChain();
        Map<String, SqlValidationRuleSet> userCatalog = (customRulesJson == null || customRulesJson.isBlank())
            ? Map.of()
            : SqlValidationRuleSet.parseCatalogJson(customRulesJson);
        return mergeFor(dialectName, canonical, chain, userCatalog);
    }

    private static @NotNull SqlValidationRuleSet mergeFor(@NotNull String dialectName,
                                                          @NotNull String canonical,
                                                          @NotNull List<String> inheritanceChain,
                                                          @NotNull Map<String, SqlValidationRuleSet> userCatalog) {
        List<String> orderedKeys = collectLookupOrder(dialectName, canonical, inheritanceChain);
        SqlValidationRuleSet merged = SqlValidationRuleSet.EMPTY;
        merged = merged.mergeWith(BUILTIN_CATALOG.get("*"));
        for (String key : orderedKeys) {
            merged = merged.mergeWith(BUILTIN_CATALOG.get(key));
        }
        merged = merged.mergeWith(userCatalog.get("*"));
        for (String key : orderedKeys) {
            merged = merged.mergeWith(userCatalog.get(key));
        }
        return merged;
    }

    private static @NotNull List<String> collectLookupOrder(@NotNull String dialectName,
                                                            @NotNull String canonical,
                                                            @NotNull List<String> inheritanceChain) {
        // Order from farthest ancestor -> nearest parent -> canonical dialect -> exact dialect name
        Set<String> seen = new LinkedHashSet<>();
        List<String> reversedAncestors = new ArrayList<>(inheritanceChain);
        Collections.reverse(reversedAncestors);
        for (String ancestor : reversedAncestors) {
            if (ancestor == null || ancestor.isBlank()) {
                continue;
            }
            String norm = ancestor.trim().toLowerCase(Locale.ROOT);
            String ancestorCanonical = BuiltInDialects.canonicalName(norm);
            seen.add(ancestorCanonical);
            if (!norm.equals(ancestorCanonical)) {
                seen.add(norm);
            }
        }
        seen.add(canonical);
        if (!dialectName.equals(canonical)) {
            seen.add(dialectName);
        }
        seen.remove("*");
        return new ArrayList<>(seen);
    }

    private static @NotNull String loadBuiltInJson() {
        try (InputStream in = SqlValidationRuleRegistry.class.getResourceAsStream(BUILTIN_RESOURCE)) {
            if (in == null) {
                return "{}";
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "{}";
        }
    }
}
