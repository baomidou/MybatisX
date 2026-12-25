package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.LanguageFileType;
import org.jetbrains.annotations.NotNull;

import javax.swing.Icon;

/**
 * Extensionless {@link LanguageFileType} backing injected {@link MyBatisXSqlLanguage} fragments.
 * <p>
 * Intentionally declares no file extension so standalone {@code .sql} files are never hijacked,
 * while allowing IntelliJ's injected highlighting pass to resolve {@link MyBatisXSqlSyntaxHighlighter}
 * from {@link MyBatisXSqlFile#getFileType()} instead of falling back to {@code PlainTextFileType}.
 */
public final class MyBatisXSqlFileType extends LanguageFileType {

    public static final MyBatisXSqlFileType INSTANCE = new MyBatisXSqlFileType();

    private MyBatisXSqlFileType() {
        super(MyBatisXSqlLanguage.INSTANCE);
    }

    @Override
    public @NotNull String getName() {
        return "MyBatisX SQL";
    }

    @Override
    public @NotNull String getDescription() {
        return "MyBatisX injected SQL fragment";
    }

    @Override
    public @NotNull String getDefaultExtension() {
        return "";
    }

    @Override
    public @NotNull Icon getIcon() {
        return AllIcons.FileTypes.Xml;
    }
}
