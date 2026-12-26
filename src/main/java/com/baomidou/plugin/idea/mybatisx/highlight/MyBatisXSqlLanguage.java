package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.lang.Language;
import com.intellij.openapi.fileTypes.LanguageFileType;
import org.jetbrains.annotations.NotNull;

/**
 * Lightweight SQL language registered exclusively for MyBatisX syntax highlighting and
 * language injection when no external {@code SQL} language plugin is available (e.g. IDEA Community).
 * <p>
 * Uses an extensionless {@link MyBatisXSqlFileType} so standalone {@code .sql} files are never hijacked
 * when an external SQL plugin is present.
 */
public final class MyBatisXSqlLanguage extends Language {

    public static final String ID = "MyBatisXSql";
    public static final MyBatisXSqlLanguage INSTANCE = new MyBatisXSqlLanguage();

    private MyBatisXSqlLanguage() {
        super(ID);
    }

    @Override
    public @NotNull String getDisplayName() {
        return "MyBatisX SQL";
    }

    @Override
    public @NotNull LanguageFileType getAssociatedFileType() {
        return MyBatisXSqlFileType.INSTANCE;
    }
}
