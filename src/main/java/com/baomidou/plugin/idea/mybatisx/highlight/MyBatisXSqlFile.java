package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.extapi.psi.PsiFileBase;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.psi.FileViewProvider;
import org.jetbrains.annotations.NotNull;

/**
 * Minimal PSI file backing injected {@link MyBatisXSqlLanguage} fragments.
 */
public class MyBatisXSqlFile extends PsiFileBase {

    public MyBatisXSqlFile(@NotNull FileViewProvider viewProvider) {
        super(viewProvider, MyBatisXSqlLanguage.INSTANCE);
    }

    @Override
    public @NotNull FileType getFileType() {
        return PlainTextFileType.INSTANCE;
    }

    @Override
    public String toString() {
        return "MyBatisX SQL File";
    }
}
