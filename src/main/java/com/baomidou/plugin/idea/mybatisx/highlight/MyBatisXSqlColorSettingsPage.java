package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.options.colors.AttributesDescriptor;
import com.intellij.openapi.options.colors.ColorDescriptor;
import com.intellij.openapi.options.colors.ColorSettingsPage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.List;
import java.util.Map;

/**
 * Color Scheme customization page for {@link MyBatisXSqlLanguage} under
 * {@code Settings → Editor → Color Scheme → MyBatisX SQL}.
 */
public class MyBatisXSqlColorSettingsPage implements ColorSettingsPage {

    private static final SqlDialect DEMO_DIALECT = SqlKeywordVersionRegistry.applyVersion(
        BuiltInDialects.find("mysql"),
        DbVersion.parse("8.0"),
        List.of()
    );

    private static final String DEMO_TEXT = """
        -- Single-line SQL comment
        /* Multi-line
           block comment */
        SELECT
            u.id,
            `user_name` AS userName,
            COALESCE(u.nick_name, 'guest') AS display_name,
            JSON_ARRAY(JSON_QUOTE(u.nick_name)) AS nick_json,
            CAST(u.age AS VARCHAR) AS age_text
        FROM t_user u
            LEFT JOIN t_dept d ON u.dept_id = d.id
        WHERE u.status = 1
          AND u.age >= 18
          AND u.score &lt;= 100
          AND u.dept_id IN (#{deptIds[0], jdbcType=NUMERIC}, #{deptId})
        ORDER BY ${orderByClause};
        """;

    @Override
    public @Nullable Icon getIcon() {
        return AllIcons.FileTypes.Xml;
    }

    @Override
    public @NotNull SyntaxHighlighter getHighlighter() {
        return new MyBatisXSqlSyntaxHighlighter(() -> DEMO_DIALECT);
    }

    @Override
    public @NotNull String getDemoText() {
        return DEMO_TEXT;
    }

    @Override
    public @Nullable Map<String, TextAttributesKey> getAdditionalHighlightingTagToDescriptorMap() {
        return null;
    }

    @Override
    public AttributesDescriptor @NotNull [] getAttributeDescriptors() {
        return new AttributesDescriptor[]{
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.keyword"), MyBatisXSqlSyntaxHighlighter.KEYWORD),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.function"), MyBatisXSqlSyntaxHighlighter.FUNCTION),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.dataType"), MyBatisXSqlSyntaxHighlighter.DATA_TYPE),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.identifier"), MyBatisXSqlSyntaxHighlighter.IDENTIFIER),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.quotedIdentifier"), MyBatisXSqlSyntaxHighlighter.QUOTED_IDENTIFIER),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.string"), MyBatisXSqlSyntaxHighlighter.STRING),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.number"), MyBatisXSqlSyntaxHighlighter.NUMBER),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.operator"), MyBatisXSqlSyntaxHighlighter.OPERATOR),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.xmlEntity"), MyBatisXSqlSyntaxHighlighter.XML_ENTITY),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.comma"), MyBatisXSqlSyntaxHighlighter.COMMA),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.dot"), MyBatisXSqlSyntaxHighlighter.DOT),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.semicolon"), MyBatisXSqlSyntaxHighlighter.SEMICOLON),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.parentheses"), MyBatisXSqlSyntaxHighlighter.PARENTHESES),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.brackets"), MyBatisXSqlSyntaxHighlighter.BRACKETS),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.lineComment"), MyBatisXSqlSyntaxHighlighter.LINE_COMMENT),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.blockComment"), MyBatisXSqlSyntaxHighlighter.BLOCK_COMMENT),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.hashPlaceholder"), MyBatisXSqlSyntaxHighlighter.HASH_PLACEHOLDER),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.dollarPlaceholder"), MyBatisXSqlSyntaxHighlighter.DOLLAR_PLACEHOLDER),
            new AttributesDescriptor(MybatisXBundle.message("colorSettings.mybatisxSql.badCharacter"), MyBatisXSqlSyntaxHighlighter.BAD_CHARACTER),
        };
    }

    @Override
    public ColorDescriptor @NotNull [] getColorDescriptors() {
        return ColorDescriptor.EMPTY_ARRAY;
    }

    @Override
    public @NotNull String getDisplayName() {
        return MybatisXBundle.message("colorSettings.mybatisxSql.displayName");
    }
}
