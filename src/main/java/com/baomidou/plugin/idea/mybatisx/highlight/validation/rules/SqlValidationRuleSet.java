package com.baomidou.plugin.idea.mybatisx.highlight.validation.rules;

import com.alibaba.druid.sql.ast.SQLObject;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOpExpr;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOperator;
import com.alibaba.druid.sql.ast.expr.SQLUnaryExpr;
import com.alibaba.druid.sql.ast.expr.SQLUnaryOperator;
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
    private final List<FunctionArgTokenRule> functionArgTokenRules;
    private final List<ParserRewriteRule> parserRewrites;

    public SqlValidationRuleSet(@NotNull List<AstRule> astRules,
                                @NotNull Set<String> ignoreIdentifiers,
                                @NotNull Set<String> ignorePropertyNames,
                                @NotNull List<FunctionArgTokenRule> functionArgTokenRules,
                                @NotNull List<ParserRewriteRule> parserRewrites) {
        this.astRules = Collections.unmodifiableList(new ArrayList<>(astRules));
        this.ignoreIdentifiers = Collections.unmodifiableSet(new LinkedHashSet<>(ignoreIdentifiers));
        this.ignorePropertyNames = Collections.unmodifiableSet(new LinkedHashSet<>(ignorePropertyNames));
        this.functionArgTokenRules = Collections.unmodifiableList(new ArrayList<>(functionArgTokenRules));
        this.parserRewrites = Collections.unmodifiableList(new ArrayList<>(parserRewrites));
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

    public @NotNull List<FunctionArgTokenRule> getFunctionArgTokenRules() {
        return functionArgTokenRules;
    }

    public @NotNull List<ParserRewriteRule> getParserRewrites() {
        return parserRewrites;
    }

    public boolean isEmpty() {
        return astRules.isEmpty()
            && ignoreIdentifiers.isEmpty()
            && ignorePropertyNames.isEmpty()
            && functionArgTokenRules.isEmpty()
            && parserRewrites.isEmpty();
    }

    public @NotNull SqlValidationRuleSet mergeWith(@Nullable SqlValidationRuleSet other) {
        if (other == null || other.isEmpty()) {
            return this;
        }
        if (this.isEmpty()) {
            return other;
        }
        List<AstRule> mergedAst = new ArrayList<>(this.astRules);
        for (AstRule rule : other.astRules) {
            if (!mergedAst.contains(rule)) {
                mergedAst.add(rule);
            }
        }
        Set<String> mergedIds = new LinkedHashSet<>(this.ignoreIdentifiers);
        mergedIds.addAll(other.ignoreIdentifiers);
        Set<String> mergedProps = new LinkedHashSet<>(this.ignorePropertyNames);
        mergedProps.addAll(other.ignorePropertyNames);
        List<FunctionArgTokenRule> mergedFnRules = new ArrayList<>(this.functionArgTokenRules);
        mergedFnRules.addAll(other.functionArgTokenRules);
        List<ParserRewriteRule> mergedRewrites = new ArrayList<>(this.parserRewrites);
        mergedRewrites.addAll(other.parserRewrites);
        return new SqlValidationRuleSet(mergedAst, mergedIds, mergedProps, mergedFnRules, mergedRewrites);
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

    public boolean shouldSkipAstClass(@NotNull SQLObject node) {
        if (astRules.isEmpty()) {
            return false;
        }
        String simpleNameLower = node.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        for (AstRule rule : astRules) {
            if ("astclass".equals(rule.node())
                && "skipnode".equals(rule.action())
                && matchesPatternOrExact(rule.name(), simpleNameLower)) {
                return true;
            }
        }
        return false;
    }

    public boolean matchesBinaryAction(@NotNull SQLBinaryOpExpr expr, @NotNull String actionLower) {
        if (astRules.isEmpty()) {
            return false;
        }
        SQLBinaryOperator op = expr.getOperator();
        String opEnumLower = op == null ? "" : op.name().toLowerCase(Locale.ROOT);
        String opTextLower = (op == null || op.name == null) ? "" : op.name.toLowerCase(Locale.ROOT);
        for (AstRule rule : astRules) {
            if (!"binaryop".equals(rule.node()) || !actionLower.equals(rule.action())) {
                continue;
            }
            String target = rule.operator();
            if (target.isEmpty() || "*".equals(target) || target.equals(opEnumLower) || target.equals(opTextLower)) {
                return true;
            }
        }
        return false;
    }

    public boolean shouldSkipUnaryNode(@NotNull SQLUnaryExpr expr) {
        if (astRules.isEmpty()) {
            return false;
        }
        SQLUnaryOperator op = expr.getOperator();
        String opEnumLower = op == null ? "" : op.name().toLowerCase(Locale.ROOT);
        String opTextLower = (op == null || op.name == null) ? "" : op.name.toLowerCase(Locale.ROOT);
        for (AstRule rule : astRules) {
            if (!"unaryop".equals(rule.node()) || !"skipnode".equals(rule.action())) {
                continue;
            }
            String target = rule.operator();
            if (target.isEmpty() || "*".equals(target) || target.equals(opEnumLower) || target.equals(opTextLower)) {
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

    private static boolean matchesPatternOrExact(@NotNull String expectedLower, @NotNull String actualLower) {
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

        return new SqlValidationRuleSet(astRules, ignoreIds, ignoreProps, fnRules, rewrites);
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
        return new AstRule(node, operator, name, action);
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
        return new FunctionArgTokenRule(functions, tokens, compiled, rawPattern.isEmpty() ? null : rawPattern);
    }

    private static @NotNull ParserRewriteRule parseParserRewriteRule(@NotNull Map<String, Object> map,
                                                                     @NotNull String path) {
        String name = optionalString(map.get("name"));
        String rawPattern = expectNonEmptyString(map.get("pattern"), path + ".pattern");
        Pattern compiled;
        try {
            compiled = Pattern.compile(rawPattern, Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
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
        boolean skipCommentsAndStrings = true;
        Object skipObj = map.get("skipCommentsAndStrings");
        if (skipObj instanceof Boolean b) {
            skipCommentsAndStrings = b;
        }
        return new ParserRewriteRule(
            name.isEmpty() ? null : name,
            compiled,
            rawPattern,
            replacement,
            normalizedAction,
            skipCommentsAndStrings
        );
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
                          @NotNull String action) {
    }

    public static final class FunctionArgTokenRule {
        private final Set<String> functions;
        private final Set<String> tokens;
        private final @Nullable Pattern tokenPattern;
        private final @Nullable String rawTokenPattern;

        public FunctionArgTokenRule(@NotNull Set<String> functions,
                                    @NotNull Set<String> tokens,
                                    @Nullable Pattern tokenPattern,
                                    @Nullable String rawTokenPattern) {
            this.functions = Collections.unmodifiableSet(new LinkedHashSet<>(functions));
            this.tokens = Collections.unmodifiableSet(new LinkedHashSet<>(tokens));
            this.tokenPattern = tokenPattern;
            this.rawTokenPattern = rawTokenPattern;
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
                                    boolean skipCommentsAndStrings) {
        public boolean isSkipValidation() {
            return "skipvalidation".equals(action);
        }
    }
}
