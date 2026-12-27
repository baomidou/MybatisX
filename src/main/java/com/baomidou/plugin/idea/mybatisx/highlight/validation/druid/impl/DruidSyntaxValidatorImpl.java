package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.MappedSqlBuilder;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaIssue;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;

import com.alibaba.druid.DbType;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.parser.ParserException;
import com.alibaba.druid.sql.parser.SQLParserFeature;
import com.alibaba.druid.sql.parser.SQLParserUtils;
import com.alibaba.druid.sql.parser.SQLStatementParser;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlNode;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet.ParserRewriteRule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates complete SQL statements (plain SQL or MyBatis dynamic XML bodies) using Alibaba Druid's
 * multi-dialect parser and maps reported errors back to original source offsets.
 * <p>
 * Pure Java utility (no IntelliJ Platform dependencies) so it can be unit-tested directly.
 */
public final class DruidSyntaxValidatorImpl {

    private static final String[] WHERE_PREFIX_OVERRIDES = {"AND", "OR"};
    private static final String[] SET_SUFFIX_OVERRIDES = {","};
    private static final Set<String> NUMERIC_PARAM_PREV_KEYWORDS = Set.of("LIMIT", "OFFSET", "FETCH");
    private static final int MAX_INCLUDE_DEPTH = 8;

    private static final Pattern DRUID_POS_PATTERN = Pattern.compile("\\bpos\\s+(\\d+)");
    private static final Pattern DRUID_LINE_PATTERN = Pattern.compile("\\bline\\s+(\\d+)");
    private static final Pattern DRUID_COLUMN_PATTERN = Pattern.compile("\\bcolumn\\s+(\\d+)");
    private static final Pattern DRUID_NOT_SUPPORTED_TOKEN_PATTERN = Pattern.compile(
        "^not supported\\b.*?\\btoken\\s+([A-Z0-9_]+)(?:\\s+(.*))?$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DRUID_EXPECT_ACTUAL_PATTERN = Pattern.compile(
        "^syntax error,\\s*expect\\s+([^,]+),\\s*actual\\s+([^,\\s]+)(?:\\s+([^,\\s]+))?",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DRUID_ERROR_NEAR_PATTERN = Pattern.compile(
        "\\berror in\\s+['\"]([^'\"]+)['\"]",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DRUID_COORDS_PATTERN = Pattern.compile(
        ",?\\s*\\b(?:pos|line|column)\\s+\\d+",
        Pattern.CASE_INSENSITIVE
    );
    private static final Set<String> SUGGESTABLE_KEYWORDS = Set.of(
        "SELECT", "FROM", "WHERE", "JOIN", "INNER", "LEFT", "RIGHT", "OUTER", "FULL", "CROSS",
        "ON", "AND", "OR", "NOT", "ORDER", "GROUP", "HAVING", "LIMIT", "OFFSET", "FETCH",
        "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "UNION", "CASE", "WHEN",
        "THEN", "ELSE", "END", "AS", "BY", "IN", "IS", "NULL", "LIKE", "BETWEEN", "EXISTS"
    );
    private static final Pattern XML_ATTR_PATTERN = Pattern.compile("([a-zA-Z_][\\w:-]*)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')");

    private DruidSyntaxValidatorImpl() {
    }

    /**
     * Combined syntax and semantic schema validation outcome for a single SQL statement.
     */
        /**
     * Validates a plain SQL statement (e.g. from {@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}).
     */
    public static @NotNull List<SqlSyntaxError> validateStatement(@Nullable String sql, @Nullable SqlDialect dialect) {
        return validateStatementWithSchema(sql, dialect, null).syntaxErrors();
    }

    /**
     * Validates a plain SQL statement for both syntax and optional table/column/alias semantics.
     */
    public static @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                        @Nullable SqlDialect dialect,
                                                                        @Nullable SqlSchemaMetadata schemaMetadata) {
        return validateStatementWithSchema(sql, dialect, schemaMetadata, null);
    }

    public static @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                        @Nullable SqlDialect dialect,
                                                                        @Nullable SqlSchemaMetadata schemaMetadata,
                                                                        @Nullable SqlValidationRuleSet explicitRules) {
        if (sql == null || sql.isBlank()) {
            return ValidationResult.EMPTY;
        }
        SqlDialect resolved = dialect == null ? BuiltInDialects.ansi() : dialect;
        MappedSqlBuilder builder = new MappedSqlBuilder(sql.length());
        List<SqlSyntaxError> errors = new ArrayList<>();

        NormalizeState state = new NormalizeState();
        normalizeSqlText(sql, 0, false, resolved, builder, errors, state);
        if (state.skipValidation) {
            return ValidationResult.EMPTY;
        }
        if (!errors.isEmpty()) {
            return new ValidationResult(errors, List.of());
        }
        return parseAndValidateWithDruid(sql, builder, resolved, schemaMetadata, explicitRules);
    }

    /**
     * Validates a MyBatis XML statement body (inside {@code <select>}, {@code <insert>}, {@code <update>},
     * {@code <delete>}, or {@code <script>...</script>}).
     * <p>
     * Statements containing {@code <include>} tags are skipped conservatively when no {@code includeResolver}
     * is supplied.
     */
    public static @NotNull List<SqlSyntaxError> validateMybatisXmlStatement(@Nullable String xmlBody,
                                                                            @Nullable SqlDialect dialect) {
        return validateMybatisXmlStatement(xmlBody, dialect, null);
    }

    /**
     * Validates a MyBatis XML statement body with optional {@code <include refid="..."/>} expansion.
     * Any {@code <include>} whose {@code refid} resolves via {@code includeResolver} is expanded recursively
     * (with cycle protection) and mapped back to the {@code <include>} tag offset; unresolved includes
     * fall back to conservative skipping to avoid false positives.
     */
    public static @NotNull List<SqlSyntaxError> validateMybatisXmlStatement(@Nullable String xmlBody,
                                                                            @Nullable SqlDialect dialect,
                                                                            @Nullable Function<String, String> includeResolver) {
        return validateMybatisXmlStatementWithSchema(xmlBody, dialect, includeResolver, null).syntaxErrors();
    }

    /**
     * Validates a MyBatis XML statement body for both SQL syntax (Druid) and table/column/alias semantics
     * against {@code schemaMetadata}. When {@code schemaMetadata} is {@code null}, only syntax validation runs.
     */
    public static @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                                  @Nullable SqlDialect dialect,
                                                                                  @Nullable Function<String, String> includeResolver,
                                                                                  @Nullable SqlSchemaMetadata schemaMetadata) {
        return validateMybatisXmlStatementWithSchema(xmlBody, dialect, includeResolver, schemaMetadata, null);
    }

    public static @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                                  @Nullable SqlDialect dialect,
                                                                                  @Nullable Function<String, String> includeResolver,
                                                                                  @Nullable SqlSchemaMetadata schemaMetadata,
                                                                                  @Nullable SqlValidationRuleSet explicitRules) {
        if (xmlBody == null || xmlBody.isBlank()) {
            return ValidationResult.EMPTY;
        }
        MybatisXmlScanner.ScanResult scan = new MybatisXmlScanner().scanSqlFragment(xmlBody);
        if (!scan.isValid()) {
            // Malformed XML is already reported by IntelliJ's XML parser; avoid duplicate noisy SQL errors.
            return ValidationResult.EMPTY;
        }
        SqlDialect resolved = dialect == null ? BuiltInDialects.ansi() : dialect;
        MappedSqlBuilder builder = new MappedSqlBuilder(xmlBody.length());
        List<SqlSyntaxError> errors = new ArrayList<>();
        NormalizeState state = new NormalizeState(includeResolver);

        walkXmlNodes(scan.getNodes(), xmlBody, resolved, builder, errors, state);
        if (state.skipValidation) {
            return ValidationResult.EMPTY;
        }
        if (!errors.isEmpty()) {
            return new ValidationResult(errors, List.of());
        }
        return parseAndValidateWithDruid(xmlBody, builder, resolved, schemaMetadata, explicitRules);
    }

    /**
     * Validates a Mapper XML snippet, {@code <script>...</script>} annotation SQL, bare statement tag,
     * or plain SQL text and returns errors with offsets mapped back to {@code text}.
     * Intended for live preview editors that do not have an attached {@code PsiFile}.
     */
    public static @NotNull List<SqlSyntaxError> validateDocumentText(@Nullable String text,
                                                                     @Nullable SqlDialect dialect) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String trimmed = text.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("<mapper")) {
            MybatisXmlScanner.ScanResult scan = new MybatisXmlScanner().scanMapperXml(text);
            if (!scan.isValid()) {
                return List.of();
            }
            return validateStatementNodes(scan.getNodes(), text, 0, dialect);
        }
        if (lower.startsWith("<script")) {
            int openEnd = text.indexOf('>');
            int closeStart = text.toLowerCase(Locale.ROOT).lastIndexOf("</script");
            if (openEnd >= 0 && closeStart > openEnd) {
                int bodyStart = openEnd + 1;
                String body = text.substring(bodyStart, closeStart);
                return shiftErrors(validateMybatisXmlStatement(body, dialect), text, bodyStart);
            }
            return List.of();
        }
        if (lower.startsWith("<select") || lower.startsWith("<insert")
            || lower.startsWith("<update") || lower.startsWith("<delete")) {
            String wrapperPrefix = "<mapper>";
            String wrapped = wrapperPrefix + text + "</mapper>";
            MybatisXmlScanner.ScanResult scan = new MybatisXmlScanner().scanMapperXml(wrapped);
            if (!scan.isValid()) {
                return List.of();
            }
            return validateStatementNodes(scan.getNodes(), text, -wrapperPrefix.length(), dialect);
        }
        return validateStatement(text, dialect);
    }

    private static @NotNull List<SqlSyntaxError> validateStatementNodes(@NotNull List<MybatisXmlNode> nodes,
                                                                        @NotNull String originalText,
                                                                        int baseShift,
                                                                        @Nullable SqlDialect dialect) {
        Map<String, String> localSqlFragments = collectSqlFragmentsFromNodes(nodes, originalText, baseShift);
        Function<String, String> includeResolver = localSqlFragments.isEmpty() ? null : localSqlFragments::get;
        List<SqlSyntaxError> allErrors = new ArrayList<>();
        int cursor = 0;
        for (MybatisXmlNode node : nodes) {
            if (node.getKind() == MybatisXmlNode.Kind.STATEMENT_ELEMENT && !node.isSelfClosing()) {
                String tag = node.getTagName() == null ? "" : node.getTagName().toLowerCase(Locale.ROOT);
                int openLen = node.getOpenTag().length();
                int bodyLen = 0;
                for (MybatisXmlNode child : node.getChildren()) {
                    bodyLen += totalNodeLength(child);
                }
                int closeLen = node.getCloseTag() == null ? 0 : node.getCloseTag().length();
                if ("select".equals(tag) || "insert".equals(tag) || "update".equals(tag) || "delete".equals(tag)) {
                    int docBodyStart = cursor + openLen + baseShift;
                    int docBodyEnd = docBodyStart + bodyLen;
                    if (docBodyStart >= 0 && docBodyEnd <= originalText.length() && docBodyEnd > docBodyStart) {
                        String body = originalText.substring(docBodyStart, docBodyEnd);
                        allErrors.addAll(shiftErrors(
                            validateMybatisXmlStatement(body, dialect, includeResolver),
                            originalText,
                            docBodyStart
                        ));
                    }
                }
                cursor += openLen + bodyLen + closeLen;
            } else {
                cursor += totalNodeLength(node);
            }
        }
        return allErrors;
    }

    private static @NotNull Map<String, String> collectSqlFragmentsFromNodes(@NotNull List<MybatisXmlNode> nodes,
                                                                             @NotNull String originalText,
                                                                             int baseShift) {
        Map<String, String> fragments = new HashMap<>();
        int cursor = 0;
        for (MybatisXmlNode node : nodes) {
            if (node.getKind() == MybatisXmlNode.Kind.STATEMENT_ELEMENT && !node.isSelfClosing()) {
                String tag = node.getTagName() == null ? "" : node.getTagName().toLowerCase(Locale.ROOT);
                int openLen = node.getOpenTag().length();
                int bodyLen = 0;
                for (MybatisXmlNode child : node.getChildren()) {
                    bodyLen += totalNodeLength(child);
                }
                int closeLen = node.getCloseTag() == null ? 0 : node.getCloseTag().length();
                if ("sql".equals(tag)) {
                    String id = readXmlAttribute(node.getOpenTag(), "id");
                    int docBodyStart = cursor + openLen + baseShift;
                    int docBodyEnd = docBodyStart + bodyLen;
                    if (id != null && !id.isBlank() && docBodyStart >= 0 && docBodyEnd <= originalText.length() && docBodyEnd >= docBodyStart) {
                        fragments.put(id.trim(), originalText.substring(docBodyStart, docBodyEnd));
                    }
                }
                cursor += openLen + bodyLen + closeLen;
            } else {
                cursor += totalNodeLength(node);
            }
        }
        return fragments;
    }

    private static @NotNull List<SqlSyntaxError> shiftErrors(@NotNull List<SqlSyntaxError> errors,
                                                             @NotNull String originalText,
                                                             int offsetShift) {
        if (errors.isEmpty() || offsetShift == 0) {
            return errors;
        }
        List<SqlSyntaxError> shifted = new ArrayList<>(errors.size());
        for (SqlSyntaxError err : errors) {
            int start = Math.max(0, Math.min(err.startOffset() + offsetShift, originalText.length()));
            int end = Math.max(start, Math.min(err.endOffset() + offsetShift, originalText.length()));
            int[] lc = computeLineColumn(originalText, start);
            shifted.add(new SqlSyntaxError(start, end, lc[0], lc[1], err.message()));
        }
        return shifted;
    }

    /**
     * Maps a {@link SqlDialect} to Druid's corresponding {@link DbType}.
     * Unknown or custom dialects fall back to {@link DbType#mysql} only when explicitly named,
     * otherwise {@link DbType#other} for ANSI-style parsing.
     */
    public static @NotNull DbType resolveDbType(@Nullable SqlDialect dialect) {
        if (dialect == null || dialect.getName() == null || dialect.getName().isBlank()) {
            return DbType.other;
        }
        DbType direct = resolveDbTypeByName(dialect.getName());
        if (direct != DbType.other) {
            return direct;
        }
        for (String ancestor : dialect.getInheritanceChain()) {
            DbType parentType = resolveDbTypeByName(ancestor);
            if (parentType != DbType.other) {
                return parentType;
            }
        }
        return DbType.other;
    }

    private static @NotNull DbType resolveDbTypeByName(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return DbType.other;
        }
        String canonical = BuiltInDialects.canonicalName(name);
        return switch (canonical) {
            case "mysql" -> DbType.mysql;
            case "mariadb" -> DbType.mariadb;
            case "tidb" -> DbType.tidb;
            case "postgresql" -> DbType.postgresql;
            case "sqlserver" -> DbType.sqlserver;
            case "oracle" -> DbType.oracle;
            case "sqlite" -> DbType.sqlite;
            case "bigquery" -> DbType.bigquery;
            case "snowflake" -> DbType.snowflake;
            case "clickhouse" -> DbType.clickhouse;
            case "doris" -> DbType.doris;
            case "starrocks" -> DbType.starrocks;
            case "db2" -> DbType.db2;
            case "h2" -> DbType.h2;
            case "dm" -> DbType.dm;
            case "kingbase" -> DbType.kingbase;
            case "hive" -> DbType.hive;
            case "presto" -> DbType.presto;
            case "redshift" -> DbType.redshift;
            case "gaussdb" -> DbType.gaussdb;
            default -> {
                DbType byName = DbType.of(canonical);
                yield byName != null ? byName : DbType.other;
            }
        };
    }

    private static @NotNull ValidationResult parseAndValidateWithDruid(@NotNull String originalSource,
                                                                       @NotNull MappedSqlBuilder builder,
                                                                       @NotNull SqlDialect dialect,
                                                                       @Nullable SqlSchemaMetadata schemaMetadata,
                                                                       @Nullable SqlValidationRuleSet explicitRules) {
        SqlValidationRuleSet rules = explicitRules != null
            ? explicitRules
            : SqlValidationRuleRegistry.resolve(dialect);
        if (applyParserRewrites(builder, dialect, rules)) {
            return ValidationResult.EMPTY;
        }
        String normalized = builder.build();
        if (normalized.isBlank()) {
            return ValidationResult.EMPTY;
        }
        DbType dbType = resolveDbType(dialect);
        try {
            SQLStatementParser parser = schemaMetadata != null
                ? SQLParserUtils.createSQLStatementParser(
                    normalized,
                    dbType,
                    SQLParserFeature.KeepComments,
                    SQLParserFeature.EnableSQLBinaryOpExprGroup,
                    SQLParserFeature.KeepSourceLocation
                )
                : SQLParserUtils.createSQLStatementParser(
                    normalized,
                    dbType,
                    SQLParserFeature.KeepComments,
                    SQLParserFeature.EnableSQLBinaryOpExprGroup
                );
            List<SQLStatement> statements = parser.parseStatementList();
            if (statements == null || statements.isEmpty()) {
                return ValidationResult.EMPTY;
            }
            if (schemaMetadata != null) {
                List<SqlSchemaIssue> schemaIssues = DruidSchemaValidatorImpl.validate(
                    statements, originalSource, builder, dialect, schemaMetadata, rules
                );
                return new ValidationResult(List.of(), schemaIssues);
            }
            return ValidationResult.EMPTY;
        } catch (ParserException ex) {
            String message = ex.getMessage();
            if (message == null || message.isBlank()) {
                message = "SQL syntax error";
            }
            // Ignore Druid "TODO" exceptions caused by unsupported dialect syntax rather than real user mistakes.
            if (message.startsWith("TODO")) {
                return ValidationResult.EMPTY;
            }
            return new ValidationResult(List.of(toSyntaxError(originalSource, builder, normalized, message)), List.of());
        } catch (RuntimeException ignored) {
            // Avoid crashing the IDE daemon on rare internal Druid parser exceptions.
            return ValidationResult.EMPTY;
        }
    }

    /**
     * Applies declarative pre-parse rewrite rules against the normalized SQL buffer while keeping
     * exact source offset mappings via {@link MappedSqlBuilder#replaceRange}.
     *
     * @return {@code true} if a rule requested skipping validation for this statement.
     */
    private static boolean applyParserRewrites(@NotNull MappedSqlBuilder builder,
                                               @NotNull SqlDialect dialect,
                                               @NotNull SqlValidationRuleSet rules) {
        List<ParserRewriteRule> rewrites = rules.getParserRewrites();
        if (rewrites.isEmpty()) {
            return false;
        }
        for (ParserRewriteRule rule : rewrites) {
            String current = builder.build();
            if (current.isEmpty()) {
                return false;
            }
            boolean[] protectedMask = rule.skipCommentsAndStrings()
                ? buildProtectedCharMask(current, dialect)
                : null;
            Matcher matcher = rule.pattern().matcher(current);
            List<int[]> matchRanges = new ArrayList<>();
            List<String> replacements = rule.isSkipValidation() ? null : new ArrayList<>();
            while (matcher.find()) {
                int start = matcher.start();
                int end = matcher.end();
                if (end <= start) {
                    continue;
                }
                if (protectedMask != null && start < protectedMask.length && protectedMask[start]) {
                    continue;
                }
                if (rule.isSkipValidation()) {
                    return true;
                }
                matchRanges.add(new int[]{start, end});
                replacements.add(expandReplacement(matcher, rule.replacement()));
            }
            for (int i = matchRanges.size() - 1; i >= 0; i--) {
                int[] range = matchRanges.get(i);
                builder.replaceRange(range[0], range[1], replacements.get(i));
            }
        }
        return false;
    }

    private static boolean[] buildProtectedCharMask(@NotNull String sql, @NotNull SqlDialect dialect) {
        int len = sql.length();
        boolean[] mask = new boolean[len];
        boolean doubleQuoteIsString = dialect.isStringQuote('"');
        int i = 0;
        while (i < len) {
            char c = sql.charAt(i);
            int end = -1;
            if (c == '-' && i + 1 < len && sql.charAt(i + 1) == '-') {
                end = i + 2;
                while (end < len && sql.charAt(end) != '\n' && sql.charAt(end) != '\r') {
                    end++;
                }
            } else if (c == '#' && dialect.isSupportsHashLineComment()) {
                end = i + 1;
                while (end < len && sql.charAt(end) != '\n' && sql.charAt(end) != '\r') {
                    end++;
                }
            } else if (c == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                int close = sql.indexOf("*/", i + 2);
                end = close < 0 ? len : close + 2;
            } else if (c == '\'') {
                end = scanQuoted(sql, i, '\'', true);
            } else if (c == '"') {
                end = scanQuoted(sql, i, '"', doubleQuoteIsString);
            } else if (c == '`') {
                end = scanQuoted(sql, i, '`', false);
            } else if (c == '$' && dialect.isSupportsDollarQuotedStrings()) {
                int tagEnd = findDollarQuoteTagEnd(sql, i);
                if (tagEnd > i) {
                    String tag = sql.substring(i, tagEnd + 1);
                    int close = sql.indexOf(tag, tagEnd + 1);
                    end = close < 0 ? len : close + tag.length();
                }
            }
            if (end > i) {
                for (int k = i; k < Math.min(end, len); k++) {
                    mask[k] = true;
                }
                i = end;
            } else {
                i++;
            }
        }
        return mask;
    }

    private static @NotNull String expandReplacement(@NotNull Matcher matcher, @NotNull String template) {
        if (template.indexOf('$') < 0 && template.indexOf('\\') < 0) {
            return template;
        }
        StringBuilder out = new StringBuilder(template.length());
        int groupCount = matcher.groupCount();
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c == '\\' && i + 1 < template.length()) {
                out.append(template.charAt(++i));
                continue;
            }
            if (c == '$' && i + 1 < template.length() && Character.isDigit(template.charAt(i + 1))) {
                int j = i + 1;
                int groupIdx = 0;
                while (j < template.length() && Character.isDigit(template.charAt(j))) {
                    int nextIdx = groupIdx * 10 + (template.charAt(j) - '0');
                    if (nextIdx > groupCount) {
                        break;
                    }
                    groupIdx = nextIdx;
                    j++;
                }
                if (j > i + 1) {
                    String val = matcher.group(groupIdx);
                    if (val != null) {
                        out.append(val);
                    }
                    i = j - 1;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static @NotNull SqlSyntaxError toSyntaxError(@NotNull String originalSource,
                                                         @NotNull MappedSqlBuilder builder,
                                                         @NotNull String normalized,
                                                         @NotNull String rawMessage) {
        Integer pos = extractInt(DRUID_POS_PATTERN, rawMessage);
        Integer line = extractInt(DRUID_LINE_PATTERN, rawMessage);
        Integer column = extractInt(DRUID_COLUMN_PATTERN, rawMessage);

        int normOffset;
        if (pos != null && pos >= 0 && pos <= normalized.length()) {
            normOffset = pos;
        } else if (line != null && column != null) {
            normOffset = builder.lineColToOffset(line, column);
        } else {
            normOffset = Math.max(0, normalized.length() - 1);
        }

        int[] normSpan = builder.expandTokenSpan(normOffset);
        int[] origSpan = builder.toOriginalRange(normSpan[0], normSpan[1]);
        int[] lineCol = computeLineColumn(originalSource, origSpan[0]);
        String cleanMessage = formatErrorMessage(rawMessage, normalized, normSpan[0]);
        return new SqlSyntaxError(origSpan[0], origSpan[1], lineCol[0], lineCol[1], cleanMessage);
    }

    private static @NotNull String formatErrorMessage(@NotNull String rawMessage,
                                                      @NotNull String normalized,
                                                      int normStart) {
        String compact = rawMessage.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
        String friendly = rewriteDruidMessage(compact);
        String typoHint = buildKeywordTypoHint(normalized, normStart);
        if (typoHint != null) {
            friendly = friendly + "; " + typoHint;
        }
        if (friendly.length() > 220) {
            return friendly.substring(0, 217) + "...";
        }
        return friendly;
    }

    private static @NotNull String rewriteDruidMessage(@NotNull String compact) {
        Matcher notSupported = DRUID_NOT_SUPPORTED_TOKEN_PATTERN.matcher(compact);
        if (notSupported.matches()) {
            String tokenType = notSupported.group(1).toUpperCase(Locale.ROOT);
            String tokenValue = notSupported.group(2) == null ? "" : notSupported.group(2).trim();
            if ("EOF".equals(tokenType)) {
                return "Unexpected end of statement";
            }
            if ("IDENTIFIER".equals(tokenType) && !tokenValue.isEmpty()) {
                return "Unexpected identifier '" + tokenValue + "'";
            }
            if (!tokenValue.isEmpty()) {
                return "Unexpected token '" + tokenValue + "'";
            }
            return "Unexpected token " + tokenType;
        }

        Matcher expectActual = DRUID_EXPECT_ACTUAL_PATTERN.matcher(compact);
        if (expectActual.find()) {
            String expected = expectActual.group(1).trim();
            String actualType = expectActual.group(2).trim();
            String actualValue = expectActual.group(3) == null ? "" : expectActual.group(3).trim();
            String actualDesc;
            if ("EOF".equalsIgnoreCase(actualType)) {
                actualDesc = "end of statement";
            } else if (!actualValue.isEmpty()) {
                actualDesc = "'" + actualValue + "'";
            } else {
                actualDesc = "'" + actualType + "'";
            }
            return "Syntax error: expected '" + expected + "', found " + actualDesc;
        }

        String stripped = DRUID_COORDS_PATTERN.matcher(compact).replaceAll("").trim();
        stripped = stripped.replaceAll(",\\s*$", "").trim();
        Matcher errorNear = DRUID_ERROR_NEAR_PATTERN.matcher(stripped);
        if (errorNear.find()) {
            String snippet = errorNear.group(1).trim();
            if (!snippet.isEmpty()) {
                if (snippet.length() > 60) {
                    snippet = snippet.substring(0, 57) + "...";
                }
                return "Syntax error near '" + snippet + "'";
            }
        }
        return stripped.isEmpty() ? "SQL syntax error" : stripped;
    }

    private static @Nullable String buildKeywordTypoHint(@NotNull String normalized, int normStart) {
        int i = Math.min(normStart, normalized.length()) - 1;
        while (i >= 0 && Character.isWhitespace(normalized.charAt(i))) {
            i--;
        }
        if (i < 0) {
            return null;
        }
        int wordEnd = i + 1;
        while (i >= 0 && (Character.isLetterOrDigit(normalized.charAt(i)) || normalized.charAt(i) == '_')) {
            i--;
        }
        int wordStart = i + 1;
        if (wordEnd - wordStart < 3 || wordEnd - wordStart > 16) {
            return null;
        }
        String prevWord = normalized.substring(wordStart, wordEnd);
        String upper = prevWord.toUpperCase(Locale.ROOT);
        if (SUGGESTABLE_KEYWORDS.contains(upper)) {
            return null;
        }
        String bestKeyword = null;
        int bestDistance = Integer.MAX_VALUE;
        for (String kw : SUGGESTABLE_KEYWORDS) {
            if (Math.abs(kw.length() - upper.length()) > 2) {
                continue;
            }
            int dist = levenshteinDistance(upper, kw);
            int maxAllowed = kw.length() <= 4 ? 1 : 2;
            if (dist > 0 && dist <= maxAllowed && dist < bestDistance) {
                bestDistance = dist;
                bestKeyword = kw;
            }
        }
        if (bestKeyword == null) {
            return null;
        }
        return "did you mean '" + bestKeyword + "' instead of '" + prevWord + "'?";
    }

    private static int levenshteinDistance(@NotNull String a, @NotNull String b) {
        int lenA = a.length();
        int lenB = b.length();
        int[] prev = new int[lenB + 1];
        int[] curr = new int[lenB + 1];
        for (int j = 0; j <= lenB; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= lenA; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[lenB];
    }

    private static @Nullable Integer extractInt(@NotNull Pattern pattern, @NotNull String text) {
        Matcher m = pattern.matcher(text);
        if (!m.find()) {
            return null;
        }
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static int[] computeLineColumn(@NotNull String source, int offset) {
        int clamped = Math.max(0, Math.min(offset, source.length()));
        int line = 1;
        int col = 1;
        for (int i = 0; i < clamped; i++) {
            char c = source.charAt(i);
            if (c == '\r') {
                if (i + 1 < clamped && source.charAt(i + 1) == '\n') {
                    i++;
                }
                line++;
                col = 1;
            } else if (c == '\n') {
                line++;
                col = 1;
            } else {
                col++;
            }
        }
        return new int[]{line, col};
    }

    private static void walkXmlNodes(@NotNull List<MybatisXmlNode> nodes,
                                     @NotNull String source,
                                     @NotNull SqlDialect dialect,
                                     @NotNull MappedSqlBuilder builder,
                                     @NotNull List<SqlSyntaxError> errors,
                                     @NotNull NormalizeState state) {
        for (MybatisXmlNode node : nodes) {
            if (state.skipValidation) {
                return;
            }
            switch (node.getKind()) {
                case TEXT, RAW_OUTSIDE -> {
                    String raw = node.getRawText();
                    normalizeSqlText(raw, state.cursor, true, dialect, builder, errors, state);
                    state.cursor += raw.length();
                }
                case CDATA_SECTION -> {
                    String raw = node.getRawText();
                    int innerStart = raw.startsWith("<![CDATA[") ? 9 : 0;
                    int innerEnd = raw.endsWith("]]>") ? raw.length() - 3 : raw.length();
                    if (innerEnd > innerStart) {
                        String inner = raw.substring(innerStart, innerEnd);
                        normalizeSqlText(inner, state.cursor + innerStart, false, dialect, builder, errors, state);
                    }
                    state.cursor += raw.length();
                }
                case XML_COMMENT -> {
                    String raw = node.getRawText();
                    builder.ensureWhitespaceSeparator(state.cursor);
                    state.cursor += raw.length();
                }
                case DYNAMIC_ELEMENT, STATEMENT_ELEMENT -> handleXmlElement(node, source, dialect, builder, errors, state);
            }
        }
    }

    private static void handleXmlElement(@NotNull MybatisXmlNode node,
                                         @NotNull String source,
                                         @NotNull SqlDialect dialect,
                                         @NotNull MappedSqlBuilder builder,
                                         @NotNull List<SqlSyntaxError> errors,
                                         @NotNull NormalizeState state) {
        String tag = node.getTagName() == null ? "" : node.getTagName().toLowerCase(Locale.ROOT);
        int openStart = state.cursor;
        String openTag = node.getOpenTag();
        int openEnd = openStart + openTag.length();
        state.cursor = openEnd;

        if ("include".equals(tag)) {
            int tagEnd = node.isSelfClosing() ? openEnd : openEnd + subtreeLengthWithoutOpen(node);
            if (!node.isSelfClosing()) {
                state.cursor = tagEnd;
            }
            String refid = readXmlAttribute(openTag, "refid");
            if (state.includeResolver == null || refid == null || refid.isBlank()
                || state.includeDepth >= MAX_INCLUDE_DEPTH) {
                state.skipValidation = true;
                return;
            }
            String key = refid.trim();
            if (!state.activeIncludes.add(key)) {
                state.skipValidation = true;
                return;
            }
            try {
                String fragment = state.includeResolver.apply(key);
                if (fragment == null) {
                    state.skipValidation = true;
                    return;
                }
                MybatisXmlScanner.ScanResult fragScan = new MybatisXmlScanner().scanSqlFragment(fragment);
                if (!fragScan.isValid()) {
                    state.skipValidation = true;
                    return;
                }
                builder.ensureWhitespaceSeparator(openStart);
                int prevAnchorStart = builder.getFixedAnchorStart();
                int prevAnchorEnd = builder.getFixedAnchorEnd();
                if (prevAnchorStart < 0) {
                    builder.setFixedAnchor(openStart, tagEnd);
                }
                int savedCursor = state.cursor;
                state.cursor = 0;
                state.includeDepth++;
                try {
                    walkXmlNodes(fragScan.getNodes(), fragment, dialect, builder, errors, state);
                } finally {
                    state.includeDepth--;
                    state.cursor = savedCursor;
                    builder.setFixedAnchor(prevAnchorStart, prevAnchorEnd);
                }
                builder.ensureWhitespaceSeparator(tagEnd);
            } finally {
                state.activeIncludes.remove(key);
            }
            return;
        }
        if ("bind".equals(tag) || "selectkey".equals(tag)) {
            builder.ensureWhitespaceSeparator(openStart);
            state.cursor += subtreeLengthWithoutOpen(node);
            return;
        }

        if (node.isSelfClosing()) {
            builder.ensureWhitespaceSeparator(openStart);
            return;
        }

        switch (tag) {
            case "where" -> {
                builder.ensureWhitespaceSeparator(openStart);
                int before = builder.length();
                builder.appendSynthetic("WHERE ", openStart, openEnd);
                int bodyStart = builder.length();
                walkXmlNodes(node.getChildren(), source, dialect, builder, errors, state);
                if (builder.isBlankFrom(bodyStart)) {
                    // Empty <where> emits nothing at runtime
                    builder.stripLeadingOverrides(before, new String[]{"WHERE"});
                } else {
                    builder.stripLeadingOverrides(bodyStart, WHERE_PREFIX_OVERRIDES);
                }
                builder.ensureWhitespaceSeparator(state.cursor);
            }
            case "set" -> {
                builder.ensureWhitespaceSeparator(openStart);
                int before = builder.length();
                builder.appendSynthetic("SET ", openStart, openEnd);
                int bodyStart = builder.length();
                walkXmlNodes(node.getChildren(), source, dialect, builder, errors, state);
                if (builder.isBlankFrom(bodyStart)) {
                    builder.stripLeadingOverrides(before, new String[]{"SET"});
                } else {
                    builder.stripTrailingOverrides(bodyStart, SET_SUFFIX_OVERRIDES);
                }
                builder.ensureWhitespaceSeparator(state.cursor);
            }
            case "trim" -> {
                String prefix = readXmlAttribute(openTag, "prefix");
                String suffix = readXmlAttribute(openTag, "suffix");
                String prefixOverrides = readXmlAttribute(openTag, "prefixOverrides");
                String suffixOverrides = readXmlAttribute(openTag, "suffixOverrides");
                builder.ensureWhitespaceSeparator(openStart);
                int before = builder.length();
                if (prefix != null && !prefix.isEmpty()) {
                    builder.appendSynthetic(prefix + " ", openStart, openEnd);
                }
                int bodyStart = builder.length();
                walkXmlNodes(node.getChildren(), source, dialect, builder, errors, state);
                if (!builder.isBlankFrom(bodyStart)) {
                    if (prefixOverrides != null && !prefixOverrides.isBlank()) {
                        builder.stripLeadingOverrides(bodyStart, prefixOverrides.split("\\|"));
                    }
                    if (suffixOverrides != null && !suffixOverrides.isBlank()) {
                        builder.stripTrailingOverrides(bodyStart, suffixOverrides.split("\\|"));
                    }
                    if (suffix != null && !suffix.isEmpty()) {
                        builder.appendSynthetic(" " + suffix, state.cursor, state.cursor + node.getCloseTag().length());
                    }
                } else if (prefix != null && !prefix.isEmpty()) {
                    builder.stripLeadingOverrides(before, new String[]{prefix});
                }
                builder.ensureWhitespaceSeparator(state.cursor);
            }
            case "choose" -> {
                // Only emit the first non-empty <when> (or <otherwise>) so mutually exclusive branches
                // are not concatenated into invalid SQL like "ORDER BY a ORDER BY b".
                boolean branchEmitted = false;
                for (MybatisXmlNode child : node.getChildren()) {
                    String childTag = child.getTagName() == null ? "" : child.getTagName().toLowerCase(Locale.ROOT);
                    boolean isBranch = child.getKind() == MybatisXmlNode.Kind.DYNAMIC_ELEMENT
                        && ("when".equals(childTag) || "otherwise".equals(childTag));
                    if (isBranch && !branchEmitted) {
                        int before = builder.length();
                        walkXmlNodes(List.of(child), source, dialect, builder, errors, state);
                        if (!builder.isBlankFrom(before)) {
                            branchEmitted = true;
                        }
                    } else if (isBranch) {
                        state.cursor += totalNodeLength(child);
                    } else {
                        walkXmlNodes(List.of(child), source, dialect, builder, errors, state);
                    }
                }
            }
            case "foreach" -> {
                String open = readXmlAttribute(openTag, "open");
                String close = readXmlAttribute(openTag, "close");
                builder.ensureWhitespaceSeparator(openStart);
                if (open != null && !open.isEmpty()) {
                    builder.appendSynthetic(open, openStart, openEnd);
                }
                walkXmlNodes(node.getChildren(), source, dialect, builder, errors, state);
                if (close != null && !close.isEmpty()) {
                    builder.appendSynthetic(close, state.cursor, state.cursor + node.getCloseTag().length());
                }
                builder.ensureWhitespaceSeparator(state.cursor);
            }
            default -> {
                builder.ensureWhitespaceSeparator(openStart);
                walkXmlNodes(node.getChildren(), source, dialect, builder, errors, state);
                builder.ensureWhitespaceSeparator(state.cursor);
            }
        }
        state.cursor += node.getCloseTag().length();
    }

    private static int subtreeLengthWithoutOpen(@NotNull MybatisXmlNode node) {
        int sum = node.getCloseTag() == null ? 0 : node.getCloseTag().length();
        for (MybatisXmlNode child : node.getChildren()) {
            sum += totalNodeLength(child);
        }
        return sum;
    }

    private static int totalNodeLength(@NotNull MybatisXmlNode node) {
        return switch (node.getKind()) {
            case TEXT, RAW_OUTSIDE, CDATA_SECTION, XML_COMMENT -> node.getRawText().length();
            case DYNAMIC_ELEMENT, STATEMENT_ELEMENT ->
                node.getOpenTag().length() + subtreeLengthWithoutOpen(node);
        };
    }

    private static @Nullable String readXmlAttribute(@NotNull String openTag, @NotNull String attrName) {
        Matcher m = XML_ATTR_PATTERN.matcher(openTag);
        while (m.find()) {
            if (attrName.equalsIgnoreCase(m.group(1))) {
                String dq = m.group(3);
                return dq != null ? dq : m.group(4);
            }
        }
        return null;
    }

    private static void normalizeSqlText(@NotNull String text,
                                         int baseOffset,
                                         boolean decodeXmlEntities,
                                         @NotNull SqlDialect dialect,
                                         @NotNull MappedSqlBuilder builder,
                                         @NotNull List<SqlSyntaxError> errors,
                                         @NotNull NormalizeState state) {
        int len = text.length();
        int i = 0;
        boolean doubleQuoteIsString = dialect.isStringQuote('"');

        while (i < len) {
            char c = text.charAt(i);

            // Line comment: -- ...
            if (c == '-' && i + 1 < len && text.charAt(i + 1) == '-') {
                int end = i + 2;
                while (end < len && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
                    end++;
                }
                builder.appendSlice(text, i, end, baseOffset);
                i = end;
                continue;
            }

            // Block comment: /* ... */
            if (c == '/' && i + 1 < len && text.charAt(i + 1) == '*') {
                int close = text.indexOf("*/", i + 2);
                int end = close < 0 ? len : close + 2;
                builder.appendSlice(text, i, end, baseOffset);
                i = end;
                continue;
            }

            // MyBatis #{...} placeholder (check BEFORE '#' line comment!)
            if (c == '#' && i + 1 < len && text.charAt(i + 1) == '{') {
                int close = text.indexOf('}', i + 2);
                if (close < 0) {
                    int[] lc = computeLineColumn(text, i);
                    errors.add(new SqlSyntaxError(baseOffset + i, baseOffset + Math.min(i + 2, len), lc[0], lc[1],
                        "Unclosed MyBatis placeholder '#{'"));
                    return;
                }
                builder.appendSynthetic("?", baseOffset + i, baseOffset + close + 1);
                i = close + 1;
                continue;
            }

            // Hash line comment (# ...) for MySQL/BigQuery
            if (c == '#' && dialect.isSupportsHashLineComment()) {
                int end = i + 1;
                while (end < len && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
                    end++;
                }
                builder.appendSlice(text, i, end, baseOffset);
                i = end;
                continue;
            }

            // MyBatis ${...} placeholder (check BEFORE PG dollar-quoted strings!)
            if (c == '$' && i + 1 < len && text.charAt(i + 1) == '{') {
                int close = text.indexOf('}', i + 2);
                if (close < 0) {
                    int[] lc = computeLineColumn(text, i);
                    errors.add(new SqlSyntaxError(baseOffset + i, baseOffset + Math.min(i + 2, len), lc[0], lc[1],
                        "Unclosed MyBatis placeholder '${'"));
                    return;
                }
                String expr = text.substring(i + 2, close).trim().toLowerCase(Locale.ROOT);
                // MyBatis-Plus dynamic SQL segments (e.g. ${ew.customSqlSegment}) inject full clauses at runtime.
                if (expr.contains("sqlsegment")) {
                    state.skipValidation = true;
                    return;
                }
                String prevKw = builder.lastWordUpper();
                String replacement = NUMERIC_PARAM_PREV_KEYWORDS.contains(prevKw) ? "?" : "__mbx_dyn__";
                builder.appendSynthetic(replacement, baseOffset + i, baseOffset + close + 1);
                i = close + 1;
                continue;
            }

            // PostgreSQL / Snowflake dollar-quoted string: $tag$ ... $tag$
            if (c == '$' && dialect.isSupportsDollarQuotedStrings()) {
                int tagEnd = findDollarQuoteTagEnd(text, i);
                if (tagEnd > i) {
                    String tag = text.substring(i, tagEnd + 1);
                    int close = text.indexOf(tag, tagEnd + 1);
                    int end = close < 0 ? len : close + tag.length();
                    builder.appendSlice(text, i, end, baseOffset);
                    i = end;
                    continue;
                }
            }

            // Single-quoted string literal
            if (c == '\'') {
                int end = scanQuoted(text, i, '\'', true);
                builder.appendSlice(text, i, end, baseOffset);
                i = end;
                continue;
            }

            // Double-quoted identifier or string literal
            if (c == '"') {
                int end = scanQuoted(text, i, '"', doubleQuoteIsString);
                builder.appendSlice(text, i, end, baseOffset);
                i = end;
                continue;
            }

            // Backtick-quoted identifier
            if (c == '`') {
                int end = scanQuoted(text, i, '`', false);
                builder.appendSlice(text, i, end, baseOffset);
                i = end;
                continue;
            }

            // XML entity decoding inside XML text nodes (e.g. &lt;=, &gt;=, &amp;)
            if (decodeXmlEntities && c == '&') {
                int semi = text.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 10) {
                    String entity = text.substring(i, semi + 1);
                    String decoded = decodeEntity(entity);
                    if (decoded != null) {
                        builder.appendSynthetic(decoded, baseOffset + i, baseOffset + semi + 1);
                        i = semi + 1;
                        continue;
                    }
                }
            }

            builder.appendChar(c, baseOffset + i, baseOffset + i + 1);
            i++;
        }
    }

    private static int scanQuoted(@NotNull String text, int start, char quote, boolean backslashEscape) {
        int len = text.length();
        int i = start + 1;
        while (i < len) {
            char ch = text.charAt(i);
            if (backslashEscape && ch == '\\' && i + 1 < len) {
                i += 2;
                continue;
            }
            if (ch == quote) {
                if (i + 1 < len && text.charAt(i + 1) == quote) {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        return len;
    }

    private static int findDollarQuoteTagEnd(@NotNull String text, int start) {
        int len = text.length();
        for (int i = start + 1; i < len && i <= start + 32; i++) {
            char ch = text.charAt(i);
            if (ch == '$') {
                return i;
            }
            if (i == start + 1) {
                if (!Character.isLetter(ch) && ch != '_') {
                    return -1;
                }
            } else if (!Character.isLetterOrDigit(ch) && ch != '_') {
                return -1;
            }
        }
        return -1;
    }

    private static @Nullable String decodeEntity(@NotNull String entity) {
        return switch (entity) {
            case "&lt;" -> "<";
            case "&gt;" -> ">";
            case "&amp;" -> "&";
            case "&quot;" -> "\"";
            case "&apos;" -> "'";
            default -> {
                if (entity.startsWith("&#x") || entity.startsWith("&#X")) {
                    try {
                        int cp = Integer.parseInt(entity.substring(3, entity.length() - 1), 16);
                        yield new String(Character.toChars(cp));
                    } catch (IllegalArgumentException ignored) {
                        yield null;
                    }
                }
                if (entity.startsWith("&#")) {
                    try {
                        int cp = Integer.parseInt(entity.substring(2, entity.length() - 1), 10);
                        yield new String(Character.toChars(cp));
                    } catch (IllegalArgumentException ignored) {
                        yield null;
                    }
                }
                yield null;
            }
        };
    }

    private static final class NormalizeState {
        final @Nullable Function<String, String> includeResolver;
        final Set<String> activeIncludes = new HashSet<>();
        int includeDepth;
        int cursor;
        boolean skipValidation;

        NormalizeState() {
            this(null);
        }

        NormalizeState(@Nullable Function<String, String> includeResolver) {
            this.includeResolver = includeResolver;
        }
    }
}
