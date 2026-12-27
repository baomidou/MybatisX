package com.baomidou.plugin.idea.mybatisx.format.dialect;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Dynamic SQL dialect registry supporting built-in dialects, multi-level {@code customDialects}
 * inheritance, circular reference protection, and automatic fallback to ANSI SQL for unknown dialects.
 */
public final class DialectRegistry {
    private final Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();

    public DialectRegistry() {
    }

    public DialectRegistry(Map<String, CustomDialectConfig> customDialects) {
        registerCustomDialects(customDialects);
    }

    public void registerCustomDialect(String name, CustomDialectConfig config) {
        if (name != null && !name.isBlank() && config != null) {
            customDialects.put(name.trim().toLowerCase(Locale.ROOT), config.copy());
        }
    }

    public void registerCustomDialects(Map<String, CustomDialectConfig> dialects) {
        if (dialects == null) {
            return;
        }
        for (Map.Entry<String, CustomDialectConfig> entry : dialects.entrySet()) {
            registerCustomDialect(entry.getKey(), entry.getValue());
        }
    }

    public SqlDialect resolve(String requestedName) {
        if (requestedName == null || requestedName.isBlank()) {
            return BuiltInDialects.ansi();
        }
        String trimmed = requestedName.trim();
        String key = trimmed.toLowerCase(Locale.ROOT);
        if (customDialects.containsKey(key)) {
            return resolveCustom(trimmed, key, new LinkedHashSet<>());
        }
        SqlDialect builtIn = BuiltInDialects.find(trimmed);
        if (builtIn != null) {
            return builtIn;
        }
        return BuiltInDialects.ansi().withFallbackMetadata(
            trimmed,
            "Unknown dialect '" + trimmed + "' fell back to 'ansi'"
        );
    }

    private SqlDialect resolveCustom(String displayName, String key, Set<String> visiting) {
        if (!visiting.add(key)) {
            return BuiltInDialects.ansi().withFallbackMetadata(
                displayName,
                "Circular dialect inheritance detected at '" + displayName + "', fell back to 'ansi'"
            );
        }
        try {
            CustomDialectConfig cfg = customDialects.get(key);
            String baseName = cfg.getExtendsDialect();
            SqlDialect baseDialect;
            String warning = null;
            boolean fallback = false;

            if (baseName == null || baseName.isBlank()) {
                baseDialect = BuiltInDialects.ansi();
            } else {
                String baseKey = baseName.trim().toLowerCase(Locale.ROOT);
                if (customDialects.containsKey(baseKey)) {
                    baseDialect = resolveCustom(baseName.trim(), baseKey, visiting);
                    if (baseDialect.isFallbackUsed()) {
                        fallback = true;
                        warning = baseDialect.getFallbackWarning();
                    }
                } else {
                    SqlDialect builtInBase = BuiltInDialects.find(baseName);
                    if (builtInBase != null) {
                        baseDialect = builtInBase;
                    } else {
                        baseDialect = BuiltInDialects.ansi();
                        fallback = true;
                        warning = "Unknown parent dialect '" + baseName + "' for '" + displayName + "', fell back to 'ansi'";
                    }
                }
            }

            SqlDialect.Builder builder = baseDialect.toBuilder(displayName);
            List<String> chain = new ArrayList<>();
            String baseDisplay = baseDialect.getName();
            if (baseDisplay != null && !baseDisplay.isBlank() && !baseDisplay.equalsIgnoreCase(displayName)) {
                chain.add(baseDisplay.trim().toLowerCase(Locale.ROOT));
            }
            for (String ancestor : baseDialect.getInheritanceChain()) {
                if (ancestor != null && !ancestor.isBlank()) {
                    String norm = ancestor.trim().toLowerCase(Locale.ROOT);
                    if (!norm.equalsIgnoreCase(displayName) && !chain.contains(norm)) {
                        chain.add(norm);
                    }
                }
            }
            builder.inheritanceChain(chain);
            builder.addKeywords(cfg.getExtraKeywords());
            builder.addFunctions(cfg.getExtraFunctions());
            builder.addDataTypes(cfg.getExtraDataTypes());

            if (cfg.getIdentifierQuote() != null && !cfg.getIdentifierQuote().isBlank()) {
                QuotePair pair = QuotePair.parse(cfg.getIdentifierQuote(), baseDialect.getPrimaryIdentifierQuote());
                builder.primaryIdentifierQuote(pair);
            }
            if (cfg.getStringQuote() != null && !cfg.getStringQuote().isBlank()) {
                String sq = cfg.getStringQuote().trim();
                builder.addStringQuote(sq.charAt(0));
            }
            if (cfg.getSupportsDollarQuotedStrings() != null) {
                builder.supportsDollarQuotedStrings(cfg.getSupportsDollarQuotedStrings());
            }
            if (cfg.getSupportsHashLineComment() != null) {
                builder.supportsHashLineComment(cfg.getSupportsHashLineComment());
            }

            SqlDialect built = builder.build();
            if (fallback) {
                return new SqlDialect(
                    built.getName(),
                    displayName,
                    true,
                    warning,
                    built.getKeywords(),
                    built.getCompoundKeywords(),
                    built.getFunctions(),
                    built.getDisabledFunctions(),
                    built.getDataTypes(),
                    built.getPrimaryIdentifierQuote(),
                    built.getRecognizedIdentifierQuotes(),
                    built.getStringQuotes(),
                    built.isSupportsDollarQuotedStrings(),
                    built.isSupportsHashLineComment(),
                    built.getInheritanceChain()
                );
            }
            return built;
        } finally {
            visiting.remove(key);
        }
    }
}
