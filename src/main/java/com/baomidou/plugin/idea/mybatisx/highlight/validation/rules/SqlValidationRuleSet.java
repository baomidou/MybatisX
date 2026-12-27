package com.baomidou.plugin.idea.mybatisx.highlight.validation.rules;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Declarative, dialect-aware SQL parsing and semantic validation rules loaded from JSON.
 * <p>
 * Supports two complementary extension mechanisms:
 * <ul>
 *   <li><b>AST / semantic rules</b> ({@code astRules}, {@code ignoreIdentifiers},
 *       {@code ignorePropertyNames}, {@code functionArgTokenRules}) consumed by
 *       {@link com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaValidator}.</li>
 *   <li><b>Pre-parse rewrite rules</b> ({@code parserRewrites}) consumed by
 *       {@link com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator}
 *       before handing normalized SQL to Druid, preserving exact source offset mapping.</li>
 * </ul>
 * Pure Java with zero IntelliJ Platform dependencies.
 */
public final class SqlValidationRuleSet {

    public static final SqlValidationRuleSet EMPTY = new SqlValidationRuleSet(
        List.of(), Set.of(), Set.of(), List.of(), List.of()
    );

    private static final Set<String> VALID_AST_NODES = Set.of(
        "binaryop", "unaryop", "methodinvoke", "astclass"
    );
    private static final Set<String> VALID_AST_ACTIONS = Set.of(
        "skipright", "skipleft", "skipnode", "skipargs"
    );
    private static final Set<String> VALID_REWRITE_ACTIONS = Set.of(
        "replace", "skipvalidation"
    );

    private final List<AstRule> astRules;
    private final Set<String> ignoreIdentifiers;
    private final Set<String> ignorePropertyNames;
    private final Set<String> excludeIdentifiers;
    private final Set<String> excludePropertyNames;
    private final List<FunctionArgTokenRule> functionArgTokenRules;
    private final List<ParserRewriteRule> parserRewrites;
    private final boolean disabled;

    public SqlValidationRuleSet(@NotNull List<AstRule> astRules,
                                @NotNull Set<String> ignoreIdentifiers,
                                @NotNull Set<String> ignorePropertyNames,
                                @NotNull List<FunctionArgTokenRule> functionArgTokenRules,
                                @NotNull List<ParserRewriteRule> parserRewrites) {
        this(
            astRules,
            ignoreIdentifiers,
            ignorePropertyNames,
            Set.of(),
            Set.of(),
            functionArgTokenRules,
            parserRewrites,
            false
        );
    }

    public SqlValidationRuleSet(@NotNull List<AstRule> astRules,
                                @NotNull Set<String> ignoreIdentifiers,
                                @NotNull Set<String> ignorePropertyNames,
                                @NotNull Set<String> excludeIdentifiers,
                                @NotNull Set<String> excludePropertyNames,
                                @NotNull List<FunctionArgTokenRule> functionArgTokenRules,
                                @NotNull List<ParserRewriteRule> parserRewrites,
                                boolean disabled) {
        this.astRules = Collections.unmodifiableList(new ArrayList<>(astRules));
        this.ignoreIdentifiers = Collections.unmodifiableSet(new LinkedHashSet<>(ignoreIdentifiers));
        this.ignorePropertyNames = Collections.unmodifiableSet(new LinkedHashSet<>(ignorePropertyNames));
        this.excludeIdentifiers = Collections.unmodifiableSet(new LinkedHashSet<>(excludeIdentifiers));
        this.excludePropertyNames = Collections.unmodifiableSet(new LinkedHashSet<>(excludePropertyNames));
        this.functionArgTokenRules = Collections.unmodifiableList(new ArrayList<>(functionArgTokenRules));
        this.parserRewrites = Collections.unmodifiableList(new ArrayList<>(parserRewrites));
        this.disabled = disabled;
    }

    public @NotNull List<AstRule> getAstRules() {
        return astRules;
    }

    public @NotNull Set<String> getIgnoreIdentifiers() {
        return ignoreIdentifiers;
    }

    public @NotNull Set<String> getIgnorePropertyNames() {
        return ignorePropertyNames;
    }

    public @NotNull Set<String> getExcludeIdentifiers() {
        return excludeIdentifiers;
    }

    public @NotNull Set<String> getExcludePropertyNames() {
        return excludePropertyNames;
    }

    public @NotNull List<FunctionArgTokenRule> getFunctionArgTokenRules() {
        return functionArgTokenRules;
    }

    public @NotNull List<ParserRewriteRule> getParserRewrites() {
        return parserRewrites;
    }

    public boolean isDisabled() {
        return disabled;
    }

    public boolean isEmpty() {
        return !disabled
            && astRules.isEmpty()
            && ignoreIdentifiers.isEmpty()
            && ignorePropertyNames.isEmpty()
            && excludeIdentifiers.isEmpty()
            && excludePropertyNames.isEmpty()
            && functionArgTokenRules.isEmpty()
            && parserRewrites.isEmpty();
    }

    public @NotNull SqlValidationRuleSet mergeWith(@Nullable SqlValidationRuleSet other) {
        if (other == null || other.isEmpty()) {
            return this;
        }
        // When the override marks this dialect rule set disabled, clear inherited entries first.
        List<AstRule> mergedAst = other.disabled ? new ArrayList<>() : new ArrayList<>(this.astRules);
        for (AstRule rule : other.astRules) {
            if (rule.disabled()) {
                mergedAst.removeIf(existing -> existing.sameSignature(rule));
            } else if (!mergedAst.contains(rule)) {
                mergedAst.add(rule);
            }
        }
        Set<String> mergedIds = other.disabled ? new LinkedHashSet<>() : new LinkedHashSet<>(this.ignoreIdentifiers);
        mergedIds.removeAll(other.excludeIdentifiers);
        mergedIds.addAll(other.ignoreIdentifiers);

        Set<String> mergedProps = other.disabled ? new LinkedHashSet<>() : new LinkedHashSet<>(this.ignorePropertyNames);
        mergedProps.removeAll(other.excludePropertyNames);
        mergedProps.addAll(other.ignorePropertyNames);

        Set<String> mergedExcludeIds = other.disabled ? new LinkedHashSet<>() : new LinkedHashSet<>(this.excludeIdentifiers);
        mergedExcludeIds.removeAll(other.ignoreIdentifiers);
        mergedExcludeIds.addAll(other.excludeIdentifiers);

        Set<String> mergedExcludeProps = other.disabled ? new LinkedHashSet<>() : new LinkedHashSet<>(this.excludePropertyNames);
        mergedExcludeProps.removeAll(other.ignorePropertyNames);
        mergedExcludeProps.addAll(other.excludePropertyNames);

        List<FunctionArgTokenRule> mergedFnRules = other.disabled
            ? new ArrayList<>()
            : new ArrayList<>(this.functionArgTokenRules);
        for (FunctionArgTokenRule rule : other.functionArgTokenRules) {
            if (rule.isDisabled()) {
                mergedFnRules.removeIf(existing -> existing.sameSignature(rule));
            } else {
                mergedFnRules.add(rule);
            }
        }

        List<ParserRewriteRule> mergedRewrites = other.disabled
            ? new ArrayList<>()
            : new ArrayList<>(this.parserRewrites);
        for (ParserRewriteRule rule : other.parserRewrites) {
            if (rule.disabled()) {
                mergedRewrites.removeIf(existing -> existing.matchesDisableTarget(rule));
            } else {
                mergedRewrites.add(rule);
            }
        }
        return new SqlValidationRuleSet(
            mergedAst,
            mergedIds,
            mergedProps,
            mergedExcludeIds,
            mergedExcludeProps,
            mergedFnRules,
            mergedRewrites,
            false
        );
    }

    // -------------------------------------------------------------------------
    // Query Helpers (used by SqlSchemaValidator / SqlSyntaxValidator)
    // -------------------------------------------------------------------------

    public boolean isIgnoredIdentifier(@Nullable String lowerName) {
        return lowerName != null && ignoreIdentifiers.contains(lowerName);
    }

    public boolean isIgnoredPropertyName(@Nullable String lowerName) {
        return lowerName != null && ignorePropertyNames.contains(lowerName);
    }

    public boolean isIgnoredFunctionArgToken(@NotNull String methodLower, @NotNull String tokenLower) {
        for (FunctionArgTokenRule rule : functionArgTokenRules) {
            if (rule.matches(methodLower, tokenLower)) {
                return true;
            }
        }
        return false;
    }

    public boolean matchesMethodAction(@NotNull String methodLower, @NotNull String actionLower) {
        if (astRules.isEmpty()) {
            return false;
        }
        for (AstRule rule : astRules) {
            if ("methodinvoke".equals(rule.node())
                && actionLower.equals(rule.action())
                && matchesPatternOrExact(rule.name(), methodLower)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matchesPatternOrExact(@NotNull String expectedLower, @NotNull String actualLower) {
        if (expectedLower.isEmpty() || "*".equals(expectedLower)) {
            return true;
        }
        if (expectedLower.indexOf('*') < 0) {
            return expectedLower.equals(actualLower);
        }
        // Simple glob matching with '*' wildcard
        String regex = "^" + Pattern.quote(expectedLower).replace("*", "\\E.*\\Q") + "$";
        return actualLower.matches(regex);
    }

    // -------------------------------------------------------------------------
    // JSON Parsing
    // -------------------------------------------------------------------------

    /**
     * Parses a JSON rule catalog. Accepts either:
     * <ul>
     *   <li>{@code { "dialects": { "*": { ... }, "mysql": { ... } } }}</li>
     *   <li>A single-dialect rule object {@code { "astRules": [...], ... }} (mapped to {@code "*"})</li>
     * </ul>
     *
     * @throws IllegalArgumentException when JSON syntax or rule schema is invalid.
     */
    @SuppressWarnings("unchecked")
    public static @NotNull Map<String, SqlValidationRuleSet> parseCatalogJson(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Object parsed;
        try {
            parsed = MiniJsonParser.parse(json);
        } catch (MiniJsonParser.JsonParseException ex) {
            throw new IllegalArgumentException("Invalid rules JSON: " + ex.getMessage(), ex);
        }
        if (!(parsed instanceof Map<?, ?> rootRaw)) {
            throw new IllegalArgumentException("Rules JSON root must be a JSON object");
        }
        Map<String, Object> root = (Map<String, Object>) rootRaw;
        Map<String, SqlValidationRuleSet> catalog = new LinkedHashMap<>();

        Object dialectsRaw = root.get("dialects");
        if (dialectsRaw != null) {
            if (!(dialectsRaw instanceof Map<?, ?> dialectsMap)) {
                throw new IllegalArgumentException("'dialects' must be a JSON object");
            }
            for (Map.Entry<?, ?> entry : dialectsMap.entrySet()) {
                String dialectKey = String.valueOf(entry.getKey()).trim().toLowerCase(Locale.ROOT);
                if (dialectKey.isEmpty()) {
                    throw new IllegalArgumentException("Dialect key in 'dialects' must not be empty");
                }
                if (!(entry.getValue() instanceof Map<?, ?> bodyRaw)) {
                    throw new IllegalArgumentException("Rule entry for dialect '" + dialectKey + "' must be a JSON object");
                }
                catalog.put(dialectKey, parseRuleSet((Map<String, Object>) bodyRaw, "dialects." + dialectKey));
            }
            return catalog;
        }

        // Single-dialect shorthand applies globally ("*")
        catalog.put("*", parseRuleSet(root, "$"));
        return catalog;
    }

    @SuppressWarnings("unchecked")
    private static @NotNull SqlValidationRuleSet parseRuleSet(@NotNull Map<String, Object> map, @NotNull String path) {
        boolean disabled = optionalBoolean(map.get("disabled"), false, path + ".disabled");
        List<AstRule> astRules = new ArrayList<>();
        Object astRaw = map.get("astRules");
        if (astRaw != null) {
            List<?> list = expectList(astRaw, path + ".astRules");
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> item = expectObject(list.get(i), path + ".astRules[" + i + "]");
                astRules.add(parseAstRule(item, path + ".astRules[" + i + "]"));
            }
        }

        Set<String> ignoreIds = parseLowerStringSet(map.get("ignoreIdentifiers"), path + ".ignoreIdentifiers");
        Set<String> ignoreProps = parseLowerStringSet(map.get("ignorePropertyNames"), path + ".ignorePropertyNames");
        Set<String> excludeIds = parseLowerStringSet(map.get("excludeIdentifiers"), path + ".excludeIdentifiers");
        Set<String> excludeProps = parseLowerStringSet(map.get("excludePropertyNames"), path + ".excludePropertyNames");

        List<FunctionArgTokenRule> fnRules = new ArrayList<>();
        Object fnRaw = map.get("functionArgTokenRules");
        if (fnRaw != null) {
            List<?> list = expectList(fnRaw, path + ".functionArgTokenRules");
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> item = expectObject(list.get(i), path + ".functionArgTokenRules[" + i + "]");
                fnRules.add(parseFunctionArgTokenRule(item, path + ".functionArgTokenRules[" + i + "]"));
            }
        }

        List<ParserRewriteRule> rewrites = new ArrayList<>();
        Object rwRaw = map.get("parserRewrites");
        if (rwRaw != null) {
            List<?> list = expectList(rwRaw, path + ".parserRewrites");
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> item = expectObject(list.get(i), path + ".parserRewrites[" + i + "]");
                rewrites.add(parseParserRewriteRule(item, path + ".parserRewrites[" + i + "]"));
            }
        }

        return new SqlValidationRuleSet(astRules, ignoreIds, ignoreProps, excludeIds, excludeProps, fnRules, rewrites, disabled);
    }

    private static @NotNull AstRule parseAstRule(@NotNull Map<String, Object> map, @NotNull String path) {
        String node = expectNonEmptyString(map.get("node"), path + ".node").toLowerCase(Locale.ROOT);
        if (!VALID_AST_NODES.contains(node)) {
            throw new IllegalArgumentException(
                path + ".node must be one of " + VALID_AST_NODES + ", got '" + node + "'"
            );
        }
        String action = expectNonEmptyString(map.get("action"), path + ".action").toLowerCase(Locale.ROOT);
        if (!VALID_AST_ACTIONS.contains(action)) {
            throw new IllegalArgumentException(
                path + ".action must be one of " + VALID_AST_ACTIONS + ", got '" + action + "'"
            );
        }
        String operator = optionalString(map.get("operator")).toLowerCase(Locale.ROOT);
        String name = optionalString(map.get("name")).toLowerCase(Locale.ROOT);
        if (("binaryop".equals(node) || "unaryop".equals(node)) && operator.isEmpty()) {
            throw new IllegalArgumentException(path + ".operator is required for node '" + node + "'");
        }
        if (("methodinvoke".equals(node) || "astclass".equals(node)) && name.isEmpty()) {
            throw new IllegalArgumentException(path + ".name is required for node '" + node + "'");
        }
        boolean disabled = optionalBoolean(map.get("disabled"), false, path + ".disabled");
        return new AstRule(node, operator, name, action, disabled);
    }

    private static @NotNull FunctionArgTokenRule parseFunctionArgTokenRule(@NotNull Map<String, Object> map,
                                                                           @NotNull String path) {
        Set<String> functions = parseLowerStringSet(map.get("functions"), path + ".functions");
        if (functions.isEmpty()) {
            throw new IllegalArgumentException(path + ".functions must not be empty");
        }
        Set<String> tokens = parseLowerStringSet(map.get("tokens"), path + ".tokens");
        String rawPattern = optionalString(map.get("tokenPattern"));
        Pattern compiled = null;
        if (!rawPattern.isEmpty()) {
            try {
                compiled = Pattern.compile(rawPattern, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException ex) {
                throw new IllegalArgumentException(path + ".tokenPattern invalid regex: " + ex.getMessage(), ex);
            }
        }
        if (tokens.isEmpty() && compiled == null) {
            throw new IllegalArgumentException(path + " must specify non-empty 'tokens' or 'tokenPattern'");
        }
        boolean disabled = optionalBoolean(map.get("disabled"), false, path + ".disabled");
        return new FunctionArgTokenRule(functions, tokens, compiled, rawPattern.isEmpty() ? null : rawPattern, disabled);
    }

    private static @NotNull ParserRewriteRule parseParserRewriteRule(@NotNull Map<String, Object> map,
                                                                     @NotNull String path) {
        String name = optionalString(map.get("name"));
        boolean disabled = optionalBoolean(map.get("disabled"), false, path + ".disabled");
        String rawPattern = optionalStringRaw(map.get("pattern"));
        if (rawPattern.isBlank() && !(disabled && !name.isEmpty())) {
            throw new IllegalArgumentException(path + ".pattern must be a non-empty string");
        }
        Pattern compiled;
        try {
            compiled = rawPattern.isBlank()
                ? Pattern.compile("(?!)")
                : Pattern.compile(rawPattern, Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        } catch (PatternSyntaxException ex) {
            throw new IllegalArgumentException(path + ".pattern invalid regex: " + ex.getMessage(), ex);
        }
        String action = optionalString(map.get("action"));
        String normalizedAction = action.isEmpty() ? "replace" : action.toLowerCase(Locale.ROOT);
        if (!VALID_REWRITE_ACTIONS.contains(normalizedAction)) {
            throw new IllegalArgumentException(
                path + ".action must be one of " + VALID_REWRITE_ACTIONS + ", got '" + action + "'"
            );
        }
        String replacement = optionalStringRaw(map.get("replacement"));
        boolean skipCommentsAndStrings = optionalBoolean(map.get("skipCommentsAndStrings"), true, path + ".skipCommentsAndStrings");
        return new ParserRewriteRule(
            name.isEmpty() ? null : name,
            compiled,
            rawPattern,
            replacement,
            normalizedAction,
            skipCommentsAndStrings,
            disabled
        );
    }

    private static boolean optionalBoolean(@Nullable Object raw, boolean defaultValue, @NotNull String path) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(path + " must be a boolean");
    }

    private static @NotNull Set<String> parseLowerStringSet(@Nullable Object raw, @NotNull String path) {
        if (raw == null) {
            return Set.of();
        }
        List<?> list = expectList(raw, path);
        Set<String> set = new LinkedHashSet<>();
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (!(item instanceof String s)) {
                throw new IllegalArgumentException(path + "[" + i + "] must be a string");
            }
            String trimmed = s.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                set.add(trimmed);
            }
        }
        return set;
    }

    private static @NotNull List<?> expectList(@NotNull Object raw, @NotNull String path) {
        if (raw instanceof List<?> list) {
            return list;
        }
        throw new IllegalArgumentException(path + " must be a JSON array");
    }

    @SuppressWarnings("unchecked")
    private static @NotNull Map<String, Object> expectObject(@Nullable Object raw, @NotNull String path) {
        if (raw instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalArgumentException(path + " must be a JSON object");
    }

    private static @NotNull String expectNonEmptyString(@Nullable Object raw, @NotNull String path) {
        if (!(raw instanceof String s) || s.trim().isEmpty()) {
            throw new IllegalArgumentException(path + " must be a non-empty string");
        }
        return s.trim();
    }

    private static @NotNull String optionalString(@Nullable Object raw) {
        if (raw == null) {
            return "";
        }
        if (!(raw instanceof String s)) {
            throw new IllegalArgumentException("Expected string value, got " + raw.getClass().getSimpleName());
        }
        return s.trim();
    }

    private static @NotNull String optionalStringRaw(@Nullable Object raw) {
        if (raw == null) {
            return "";
        }
        if (!(raw instanceof String s)) {
            throw new IllegalArgumentException("Expected string value, got " + raw.getClass().getSimpleName());
        }
        return s;
    }

    // -------------------------------------------------------------------------
    // Rule Value Types
    // -------------------------------------------------------------------------

    public record AstRule(@NotNull String node,
                          @NotNull String operator,
                          @NotNull String name,
                          @NotNull String action,
                          boolean disabled) {
        public AstRule(@NotNull String node,
                       @NotNull String operator,
                       @NotNull String name,
                       @NotNull String action) {
            this(node, operator, name, action, false);
        }

        boolean sameSignature(@NotNull AstRule other) {
            return node.equals(other.node)
                && operator.equals(other.operator)
                && name.equals(other.name)
                && action.equals(other.action);
        }
    }

    public static final class FunctionArgTokenRule {
        private final Set<String> functions;
        private final Set<String> tokens;
        private final @Nullable Pattern tokenPattern;
        private final @Nullable String rawTokenPattern;
        private final boolean disabled;

        public FunctionArgTokenRule(@NotNull Set<String> functions,
                                    @NotNull Set<String> tokens,
                                    @Nullable Pattern tokenPattern,
                                    @Nullable String rawTokenPattern) {
            this(functions, tokens, tokenPattern, rawTokenPattern, false);
        }

        public FunctionArgTokenRule(@NotNull Set<String> functions,
                                    @NotNull Set<String> tokens,
                                    @Nullable Pattern tokenPattern,
                                    @Nullable String rawTokenPattern,
                                    boolean disabled) {
            this.functions = Collections.unmodifiableSet(new LinkedHashSet<>(functions));
            this.tokens = Collections.unmodifiableSet(new LinkedHashSet<>(tokens));
            this.tokenPattern = tokenPattern;
            this.rawTokenPattern = rawTokenPattern;
            this.disabled = disabled;
        }

        public @NotNull Set<String> getFunctions() {
            return functions;
        }

        public @NotNull Set<String> getTokens() {
            return tokens;
        }

        public @Nullable String getRawTokenPattern() {
            return rawTokenPattern;
        }

        public boolean isDisabled() {
            return disabled;
        }

        boolean sameSignature(@NotNull FunctionArgTokenRule other) {
            return functions.equals(other.functions)
                && tokens.equals(other.tokens)
                && java.util.Objects.equals(rawTokenPattern, other.rawTokenPattern);
        }

        public boolean matches(@NotNull String methodLower, @NotNull String tokenLower) {
            if (!functions.contains("*") && !functions.contains(methodLower)) {
                return false;
            }
            if (tokens.contains(tokenLower)) {
                return true;
            }
            return tokenPattern != null && tokenPattern.matcher(tokenLower).matches();
        }
    }

    public record ParserRewriteRule(@Nullable String name,
                                    @NotNull Pattern pattern,
                                    @NotNull String rawPattern,
                                    @NotNull String replacement,
                                    @NotNull String action,
                                    boolean skipCommentsAndStrings,
                                    boolean disabled) {
        public ParserRewriteRule(@Nullable String name,
                                 @NotNull Pattern pattern,
                                 @NotNull String rawPattern,
                                 @NotNull String replacement,
                                 @NotNull String action,
                                 boolean skipCommentsAndStrings) {
            this(name, pattern, rawPattern, replacement, action, skipCommentsAndStrings, false);
        }

        public boolean isSkipValidation() {
            return "skipvalidation".equals(action);
        }

        boolean matchesDisableTarget(@NotNull ParserRewriteRule disableRule) {
            if (disableRule.name != null && !disableRule.name.isEmpty() && disableRule.name.equals(this.name)) {
                return true;
            }
            return !disableRule.rawPattern.isEmpty() && disableRule.rawPattern.equals(this.rawPattern);
        }
    }
}
