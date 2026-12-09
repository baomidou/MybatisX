package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.AnnotationSqlFormatter;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisSqlFormatter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * High-level entry point for SQL and MyBatis Mapper formatting.
 */
public final class SqlFormatterFacade {
    private final ResolvedFormatConfig config;
    private final DialectRegistry dialectRegistry;
    private final MybatisSqlFormatter mybatisFormatter;

    public SqlFormatterFacade(SqlFormatterConfig config) {
        Objects.requireNonNull(config, "config");
        this.config = config.resolve();
        this.dialectRegistry = new DialectRegistry(this.config.getCustomDialects());
        this.mybatisFormatter = new MybatisSqlFormatter();
    }

    public static SqlFormatterFacade createDefault() {
        return new SqlFormatterFacade(SqlFormatterConfig.defaults());
    }

    public static SqlFormatterFacade fromConfigFile(Path configPath) throws IOException {
        return new SqlFormatterFacade(ConfigLoader.load(configPath));
    }

    public ResolvedFormatConfig getConfig() {
        return config;
    }

    public DialectRegistry getDialectRegistry() {
        return dialectRegistry;
    }

    public FormatResult formatSql(String sql) {
        return formatSql(sql, config.getDialect(), null);
    }

    public FormatResult formatSql(String sql, String dialectOverride) {
        return formatSql(sql, dialectOverride, null);
    }

    public FormatResult formatSql(String sql, String dialectOverride, Integer adaptiveInsertWidth) {
        SqlDialect dialect = resolveDialect(dialectOverride);
        return mybatisFormatter.formatStandaloneSqlOrDynamic(sql, config, dialect, adaptiveInsertWidth);
    }

    public FormatResult formatMapperXml(String xml) {
        return formatMapperXml(xml, config.getDialect(), null);
    }

    public FormatResult formatMapperXml(String xml, String dialectOverride) {
        return formatMapperXml(xml, dialectOverride, null);
    }

    public FormatResult formatMapperXml(String xml, String dialectOverride, Integer adaptiveInsertWidth) {
        SqlDialect dialect = resolveDialect(dialectOverride);
        return mybatisFormatter.formatMapperXml(xml, config, dialect, adaptiveInsertWidth);
    }

    /**
     * Formats one Mapper XML statement element ({@code <select>/<insert>/<update>/<delete>/<sql>}).
     *
     * @param elementText   element text from open tag to close tag
     * @param leadingIndent whitespace that precedes the open tag on its line
     */
    public FormatResult formatMapperStatement(String elementText, String leadingIndent) {
        return formatMapperStatement(elementText, leadingIndent, null);
    }

    public FormatResult formatMapperStatement(String elementText, String leadingIndent, Integer adaptiveInsertWidth) {
        SqlDialect dialect = resolveDialect(null);
        return mybatisFormatter.formatStatementElement(elementText, leadingIndent, config, dialect, adaptiveInsertWidth);
    }

    public FormatResult formatContent(String content, String fileName) {
        return formatContent(content, fileName, config.getDialect(), null);
    }

    public FormatResult formatContent(String content, String fileName, String dialectOverride) {
        return formatContent(content, fileName, dialectOverride, null);
    }

    public FormatResult formatContent(String content, String fileName, String dialectOverride, Integer adaptiveInsertWidth) {
        if (fileName != null) {
            String lower = fileName.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".xml")) {
                return formatMapperXml(content, dialectOverride, adaptiveInsertWidth);
            }
            if (lower.endsWith(".java") || lower.endsWith(".kt")) {
                SqlDialect dialect = resolveDialect(dialectOverride);
                return AnnotationSqlFormatter.formatSource(
                    content, lower.endsWith(".kt"), config, dialect, mybatisFormatter, adaptiveInsertWidth
                );
            }
        }
        return formatSql(content, dialectOverride, adaptiveInsertWidth);
    }

    public boolean verifyIdempotency(String content, String fileName) {
        FormatResult once = formatContent(content, fileName);
        if (once.isSkipped()) {
            return true;
        }
        FormatResult twice = formatContent(once.getFormattedText(), fileName);
        return Objects.equals(once.getFormattedText(), twice.getFormattedText());
    }

    private SqlDialect resolveDialect(String dialectOverride) {
        String target = (dialectOverride == null || dialectOverride.isBlank())
            ? config.getDialect()
            : dialectOverride;
        return dialectRegistry.resolve(target);
    }
}
