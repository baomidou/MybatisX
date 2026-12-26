package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Configurable MyBatis dynamic tag or SQL syntax completion template.
 * <p>
 * Supports lightweight placeholders inside {@link #body}:
 * <ul>
 *   <li>{@code ${VAR:default}} — interactive IntelliJ Live Template hotspot (Tab-navigable)</li>
 *   <li>{@code $END$} — final caret position</li>
 *   <li>{@code $PARAM$} / {@code $STRING_PARAM$} / {@code $COLLECTION$} / {@code $ITEM$} / {@code $TEST_EXPR$}
 *       / {@code $START_TIME$} / {@code $END_TIME$} / {@code $START_TIME_TEST$} / {@code $END_TIME_TEST$} —
 *       method-parameter-aware dynamic substitutions</li>
 *   <li>{@code $OP_GT$}, {@code $OP_GE$}, {@code $OP_LT$}, {@code $OP_LE$} — XML comparison operator
 *       formatted according to {@link com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy}</li>
 * </ul>
 */
public class SqlSnippetTemplateConfig implements Serializable {

    public static final String BUILTIN_WHERE = "builtin_where";
    public static final String BUILTIN_SET = "builtin_set";
    public static final String BUILTIN_TRIM_WHERE = "builtin_trim_where";
    public static final String BUILTIN_TRIM_SET = "builtin_trim_set";
    public static final String BUILTIN_TRIM_INSERT = "builtin_trim_insert";
    public static final String BUILTIN_TRIM_VALUES = "builtin_trim_values";
    public static final String BUILTIN_CHOOSE = "builtin_choose";
    public static final String BUILTIN_BIND_LIKE = "builtin_bind_like";
    public static final String BUILTIN_CDATA = "builtin_cdata";
    public static final String BUILTIN_IN_IF_FOREACH = "builtin_in_if_foreach";
    public static final String BUILTIN_SELECT_KEY_MYSQL = "builtin_select_key_mysql";
    public static final String BUILTIN_SELECT_KEY_ORACLE = "builtin_select_key_oracle";
    public static final String BUILTIN_LIKE_MYSQL = "builtin_like_mysql";
    public static final String BUILTIN_LIKE_CONCAT_PIPE = "builtin_like_concat_pipe";
    public static final String BUILTIN_DATE_RANGE = "builtin_date_range";
    public static final String BUILTIN_LIMIT_MYSQL_PG = "builtin_limit_mysql_pg";
    public static final String BUILTIN_LIMIT_ORACLE_ANSI = "builtin_limit_oracle_ansi";
    public static final String BUILTIN_CASE_WHEN = "builtin_case_when";
    public static final String BUILTIN_CTE = "builtin_cte";
    public static final String BUILTIN_UPSERT_MYSQL = "builtin_upsert_mysql";
    public static final String BUILTIN_UPSERT_PG = "builtin_upsert_pg";

    private @Nullable String id;
    private @Nullable String name;
    private @Nullable String category;
    private boolean enabled = true;
    private @Nullable String triggers;
    private @Nullable String dialects;
    private @Nullable String contextKeywords;
    private @Nullable String description;
    private @Nullable String body;

    public SqlSnippetTemplateConfig() {
    }

    public SqlSnippetTemplateConfig(@Nullable String id,
                                    @Nullable String name,
                                    @NotNull SqlSnippetCategory category,
                                    boolean enabled,
                                    @Nullable String triggers,
                                    @Nullable String dialects,
                                    @Nullable String contextKeywords,
                                    @Nullable String description,
                                    @Nullable String body) {
        this.id = id;
        this.name = normalizeTrim(name);
        this.category = category.name();
        this.enabled = enabled;
        this.triggers = normalizeTrim(triggers);
        this.dialects = normalizeTrim(dialects);
        this.contextKeywords = normalizeTrim(contextKeywords);
        this.description = normalizeTrim(description);
        this.body = body == null ? "" : body;
    }

    public static @NotNull List<SqlSnippetTemplateConfig> defaultTemplates() {
        List<SqlSnippetTemplateConfig> list = new ArrayList<>();
        // MyBatis Dynamic Tags
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_WHERE, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "where", "", "FROM, JOIN", "",
            "<where>\n    $END$\n</where>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_SET, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "set", "", "UPDATE", "",
            "<set>\n    $END$\n</set>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_IN_IF_FOREACH, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "inif", "", "WHERE, AND", "",
            "<if test=\"$COLLECTION_TEST$\">\n    AND ${COL:column} IN\n    <foreach collection=\"$COLLECTION$\" item=\"$ITEM$\" open=\"(\" separator=\",\" close=\")\">#{$ITEM$}</foreach>\n</if>$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_CHOOSE, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "choose, when", "", "", "",
            "<choose>\n    <when test=\"${COND:cond != null}\">\n        ${THEN:/* branch */}\n    </when>\n    <otherwise>\n        ${ELSE:/* default */}\n    </otherwise>\n</choose>$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_TRIM_WHERE, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "trim, trimwhere", "", "FROM, JOIN", "",
            "<trim prefix=\"WHERE\" prefixOverrides=\"AND |OR \">\n    $END$\n</trim>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_TRIM_SET, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "trim, trimset", "", "UPDATE", "",
            "<trim prefix=\"SET\" suffixOverrides=\",\">\n    $END$\n</trim>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_TRIM_INSERT, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "trim, triminsert", "", "INTO", "",
            "<trim prefix=\"(\" suffix=\")\" suffixOverrides=\",\">\n    $END$\n</trim>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_TRIM_VALUES, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "trim, trimvalues", "", "INTO, VALUES", "",
            "<trim prefix=\"VALUES (\" suffix=\")\" suffixOverrides=\",\">\n    $END$\n</trim>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_BIND_LIKE, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "bind, bindlike", "", "WHERE, AND, LIKE", "",
            "<bind name=\"${VAR:$STRING_PARAM$Pattern}\" value=\"'%' + ${PARAM:$STRING_PARAM$} + '%'\"/>\nAND ${COL:$STRING_COL$} LIKE #{${VAR}}$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_CDATA, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "cd, cdata", "", "", "",
            "<![CDATA[ $END$ ]]>"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_SELECT_KEY_MYSQL, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "selectkey, skey", "mysql, mariadb, tidb, oceanbase", "INSERT", "",
            "<selectKey keyProperty=\"${KEY:id}\" resultType=\"${TYPE:java.lang.Long}\" order=\"AFTER\">\n    SELECT LAST_INSERT_ID()\n</selectKey>$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_SELECT_KEY_ORACLE, "", SqlSnippetCategory.MYBATIS_TAG, true,
            "selectkey, skey", "oracle, dm", "INSERT", "",
            "<selectKey keyProperty=\"${KEY:id}\" resultType=\"${TYPE:java.lang.Long}\" order=\"BEFORE\">\n    SELECT ${SEQ:SEQ_NAME}.NEXTVAL FROM DUAL\n</selectKey>$END$"
        ));

        // Common SQL Syntax Snippets
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_LIKE_MYSQL, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "like", "mysql, mariadb, tidb, oceanbase, ansi", "WHERE, AND", "",
            "LIKE CONCAT('%', #{${PARAM:$STRING_PARAM$}}, '%')$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_LIKE_CONCAT_PIPE, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "like", "oracle, dm, postgresql, kingbase, gaussdb, sqlite", "WHERE, AND", "",
            "LIKE '%' || #{${PARAM:$STRING_PARAM$}} || '%'$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_DATE_RANGE, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "daterange, timerange, between", "", "WHERE, AND", "",
            "<if test=\"$START_TIME_TEST$\">\n    AND ${COL:create_time} $OP_GE$ #{$START_TIME$}\n</if>\n<if test=\"$END_TIME_TEST$\">\n    AND ${COL} $OP_LE$ #{$END_TIME$}\n</if>$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_LIMIT_MYSQL_PG, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "limit, page", "mysql, mariadb, tidb, postgresql, kingbase, gaussdb, sqlite, ansi", "ORDER BY, WHERE, FROM", "",
            "LIMIT #{${LIMIT:pageSize}} OFFSET #{${OFFSET:offset}}$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_LIMIT_ORACLE_ANSI, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "limit, page", "oracle, dm, sqlserver, db2", "ORDER BY", "",
            "OFFSET #{${OFFSET:offset}} ROWS FETCH NEXT #{${LIMIT:pageSize}} ROWS ONLY$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_CASE_WHEN, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "case, casewhen", "", "SELECT, SET, ORDER BY", "",
            "CASE\n    WHEN ${COND:cond} THEN ${VAL1:1}\n    ELSE ${VAL2:0}\nEND$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_CTE, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "cte, with", "", "", "",
            "WITH ${NAME:cte_name} AS (\n    SELECT $END$\n)\nSELECT * FROM ${NAME}"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_UPSERT_MYSQL, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "upsert, ondup", "mysql, mariadb, tidb, oceanbase, ansi", "VALUES", "",
            "ON DUPLICATE KEY UPDATE\n    ${COL:col} = VALUES(${COL})$END$"
        ));
        list.add(new SqlSnippetTemplateConfig(
            BUILTIN_UPSERT_PG, "", SqlSnippetCategory.SQL_SYNTAX, true,
            "upsert, onconflict", "postgresql, kingbase, gaussdb, sqlite", "VALUES", "",
            "ON CONFLICT (${KEY:id}) DO UPDATE SET\n    ${COL:col} = EXCLUDED.${COL}$END$"
        ));
        return list;
    }

    public @Nullable String getId() {
        return id;
    }

    public void setId(@Nullable String id) {
        this.id = id;
    }

    public @Nullable String getName() {
        return name;
    }

    public void setName(@Nullable String name) {
        this.name = normalizeTrim(name);
    }

    public @Nullable String getCategory() {
        return category;
    }

    public void setCategory(@Nullable String category) {
        this.category = category;
    }

    public @NotNull SqlSnippetCategory resolveCategory() {
        return SqlSnippetCategory.fromCode(category);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public @Nullable String getTriggers() {
        return triggers;
    }

    public void setTriggers(@Nullable String triggers) {
        this.triggers = normalizeTrim(triggers);
    }

    public @NotNull List<String> resolveTriggerList() {
        if (triggers == null || triggers.isBlank()) {
            return List.of();
        }
        String[] parts = triggers.split("[,;\\s]+");
        List<String> out = new ArrayList<>(parts.length);
        for (String p : parts) {
            String trimmed = p.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    public @Nullable String getDialects() {
        return dialects;
    }

    public void setDialects(@Nullable String dialects) {
        this.dialects = normalizeTrim(dialects);
    }

    public boolean appliesToDialect(@Nullable String activeDialect) {
        if (dialects == null || dialects.isBlank()) {
            return true;
        }
        String trimmed = dialects.trim();
        if ("all".equalsIgnoreCase(trimmed) || "*".equals(trimmed)) {
            return true;
        }
        if (activeDialect == null || activeDialect.isBlank()) {
            return true;
        }
        String normalizedActive = activeDialect.trim().toLowerCase(Locale.ROOT);
        for (String part : trimmed.split("[,;\\s]+")) {
            String d = part.trim().toLowerCase(Locale.ROOT);
            if (d.isEmpty()) {
                continue;
            }
            if ("all".equals(d) || "*".equals(d) || d.equals(normalizedActive)) {
                return true;
            }
        }
        return false;
    }

    public @Nullable String getContextKeywords() {
        return contextKeywords;
    }

    public void setContextKeywords(@Nullable String contextKeywords) {
        this.contextKeywords = normalizeTrim(contextKeywords);
    }

    public @Nullable String getDescription() {
        return description;
    }

    public void setDescription(@Nullable String description) {
        this.description = normalizeTrim(description);
    }

    public @Nullable String getBody() {
        return body;
    }

    public void setBody(@Nullable String body) {
        this.body = body == null ? "" : body;
    }

    public @NotNull String resolveDisplayName() {
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        if (id != null && !id.isBlank()) {
            String key = builtinNameKey(id.trim());
            if (key != null) {
                return MybatisXBundle.message(key);
            }
            return id.trim();
        }
        List<String> tr = resolveTriggerList();
        return tr.isEmpty() ? "(template)" : tr.get(0);
    }

    public @NotNull String resolveDisplayDescription() {
        if (description != null && !description.isBlank()) {
            return description.trim();
        }
        if (id != null && !id.isBlank()) {
            String key = builtinDescKey(id.trim());
            if (key != null) {
                return MybatisXBundle.message(key);
            }
        }
        return "";
    }

    public @NotNull String resolveDialectSummary() {
        if (dialects == null || dialects.isBlank() || "all".equalsIgnoreCase(dialects.trim())) {
            return MybatisXBundle.message("sqlCompletion.snippet.dialect.all");
        }
        return dialects.trim();
    }

    private static @Nullable String builtinNameKey(@NotNull String id) {
        return switch (id) {
            case BUILTIN_WHERE -> "sqlCompletion.snippet.builtin.where.name";
            case BUILTIN_SET -> "sqlCompletion.snippet.builtin.set.name";
            case BUILTIN_IN_IF_FOREACH -> "sqlCompletion.snippet.builtin.inIfForeach.name";
            case BUILTIN_CHOOSE -> "sqlCompletion.snippet.builtin.choose.name";
            case BUILTIN_TRIM_WHERE -> "sqlCompletion.snippet.builtin.trimWhere.name";
            case BUILTIN_TRIM_SET -> "sqlCompletion.snippet.builtin.trimSet.name";
            case BUILTIN_TRIM_INSERT -> "sqlCompletion.snippet.builtin.trimInsert.name";
            case BUILTIN_TRIM_VALUES -> "sqlCompletion.snippet.builtin.trimValues.name";
            case BUILTIN_BIND_LIKE -> "sqlCompletion.snippet.builtin.bindLike.name";
            case BUILTIN_CDATA -> "sqlCompletion.snippet.builtin.cdata.name";
            case BUILTIN_SELECT_KEY_MYSQL -> "sqlCompletion.snippet.builtin.selectKeyMysql.name";
            case BUILTIN_SELECT_KEY_ORACLE -> "sqlCompletion.snippet.builtin.selectKeyOracle.name";
            case BUILTIN_LIKE_MYSQL -> "sqlCompletion.snippet.builtin.likeMysql.name";
            case BUILTIN_LIKE_CONCAT_PIPE -> "sqlCompletion.snippet.builtin.likePipe.name";
            case BUILTIN_DATE_RANGE -> "sqlCompletion.snippet.builtin.dateRange.name";
            case BUILTIN_LIMIT_MYSQL_PG -> "sqlCompletion.snippet.builtin.limitMysqlPg.name";
            case BUILTIN_LIMIT_ORACLE_ANSI -> "sqlCompletion.snippet.builtin.limitOracleAnsi.name";
            case BUILTIN_CASE_WHEN -> "sqlCompletion.snippet.builtin.caseWhen.name";
            case BUILTIN_CTE -> "sqlCompletion.snippet.builtin.cte.name";
            case BUILTIN_UPSERT_MYSQL -> "sqlCompletion.snippet.builtin.upsertMysql.name";
            case BUILTIN_UPSERT_PG -> "sqlCompletion.snippet.builtin.upsertPg.name";
            default -> null;
        };
    }

    private static @Nullable String builtinDescKey(@NotNull String id) {
        return switch (id) {
            case BUILTIN_WHERE -> "sqlCompletion.snippet.builtin.where.desc";
            case BUILTIN_SET -> "sqlCompletion.snippet.builtin.set.desc";
            case BUILTIN_IN_IF_FOREACH -> "sqlCompletion.snippet.builtin.inIfForeach.desc";
            case BUILTIN_CHOOSE -> "sqlCompletion.snippet.builtin.choose.desc";
            case BUILTIN_TRIM_WHERE -> "sqlCompletion.snippet.builtin.trimWhere.desc";
            case BUILTIN_TRIM_SET -> "sqlCompletion.snippet.builtin.trimSet.desc";
            case BUILTIN_TRIM_INSERT -> "sqlCompletion.snippet.builtin.trimInsert.desc";
            case BUILTIN_TRIM_VALUES -> "sqlCompletion.snippet.builtin.trimValues.desc";
            case BUILTIN_BIND_LIKE -> "sqlCompletion.snippet.builtin.bindLike.desc";
            case BUILTIN_CDATA -> "sqlCompletion.snippet.builtin.cdata.desc";
            case BUILTIN_SELECT_KEY_MYSQL -> "sqlCompletion.snippet.builtin.selectKeyMysql.desc";
            case BUILTIN_SELECT_KEY_ORACLE -> "sqlCompletion.snippet.builtin.selectKeyOracle.desc";
            case BUILTIN_LIKE_MYSQL -> "sqlCompletion.snippet.builtin.likeMysql.desc";
            case BUILTIN_LIKE_CONCAT_PIPE -> "sqlCompletion.snippet.builtin.likePipe.desc";
            case BUILTIN_DATE_RANGE -> "sqlCompletion.snippet.builtin.dateRange.desc";
            case BUILTIN_LIMIT_MYSQL_PG -> "sqlCompletion.snippet.builtin.limitMysqlPg.desc";
            case BUILTIN_LIMIT_ORACLE_ANSI -> "sqlCompletion.snippet.builtin.limitOracleAnsi.desc";
            case BUILTIN_CASE_WHEN -> "sqlCompletion.snippet.builtin.caseWhen.desc";
            case BUILTIN_CTE -> "sqlCompletion.snippet.builtin.cte.desc";
            case BUILTIN_UPSERT_MYSQL -> "sqlCompletion.snippet.builtin.upsertMysql.desc";
            case BUILTIN_UPSERT_PG -> "sqlCompletion.snippet.builtin.upsertPg.desc";
            default -> null;
        };
    }

    public @NotNull SqlSnippetTemplateConfig copy() {
        return new SqlSnippetTemplateConfig(
            id, name, resolveCategory(), enabled, triggers, dialects, contextKeywords, description, body
        );
    }

    private static @NotNull String normalizeTrim(@Nullable String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SqlSnippetTemplateConfig that)) return false;
        return enabled == that.enabled
            && resolveCategory() == that.resolveCategory()
            && Objects.equals(id, that.id)
            && Objects.equals(normalizeTrim(name), normalizeTrim(that.name))
            && Objects.equals(normalizeTrim(triggers), normalizeTrim(that.triggers))
            && Objects.equals(normalizeTrim(dialects), normalizeTrim(that.dialects))
            && Objects.equals(normalizeTrim(contextKeywords), normalizeTrim(that.contextKeywords))
            && Objects.equals(normalizeTrim(description), normalizeTrim(that.description))
            && Objects.equals(body == null ? "" : body, that.body == null ? "" : that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            id, normalizeTrim(name), resolveCategory(), enabled,
            normalizeTrim(triggers), normalizeTrim(dialects), normalizeTrim(contextKeywords),
            normalizeTrim(description), body == null ? "" : body
        );
    }
}
