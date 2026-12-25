package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.lang.Language;

/**
 * Lightweight SQL language registered exclusively for MyBatisX syntax highlighting and
 * language injection when no external {@code SQL} language plugin is available (e.g. IDEA Community).
 * <p>
 * Uses an extensionless {@link MyBatisXSqlFileType} so standalone {@code .sql} files are never hijacked.
 */
public final class MyBatisXSqlLanguage extends Language {

    public static final String ID = "MyBatisXSql";
    public static final MyBatisXSqlLanguage INSTANCE = new MyBatisXSqlLanguage();

    private MyBatisXSqlLanguage() {
        super(ID);
    }

    @Override
    public String getDisplayName() {
        return "MyBatisX SQL";
    }
}
