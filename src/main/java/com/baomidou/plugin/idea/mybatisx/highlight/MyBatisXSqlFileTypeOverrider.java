package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.impl.FileTypeOverrider;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Assigns {@link MyBatisXSqlFileType} to standalone {@code .sql} files only when no external
 * {@code SQL} language plugin is installed (e.g. IntelliJ IDEA Community Edition / Free Mode)
 * and standalone {@code .sql} highlighting is enabled in MyBatisX settings.
 */
public class MyBatisXSqlFileTypeOverrider implements FileTypeOverrider {

    @Override
    public @Nullable FileType getOverriddenFileType(@NotNull VirtualFile file) {
        if (file.isDirectory()) {
            return null;
        }
        String name = file.getName();
        if (name.length() <= 4 || !name.regionMatches(true, name.length() - 4, ".sql", 0, 4)) {
            return null;
        }
        if (!SqlLanguageResolver.shouldHighlightStandaloneSqlFiles()) {
            return null;
        }
        return MyBatisXSqlFileType.INSTANCE;
    }
}
