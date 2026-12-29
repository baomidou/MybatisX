package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.baomidou.plugin.idea.mybatisx.injection.MapperXmlSqlInjector;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Highlights embedded SQL tokens inside injected MyBatis {@code <script>} Mapper XML fragments
 * (from Java/Kotlin {@code @Select/@Insert/@Update/@Delete} annotations).
 * <p>
 * IntelliJ Platform forbids nested {@code MultiHostInjector} inside an already-injected XML
 * {@code VirtualFileWindow}, so this annotator supplies equivalent {@link MyBatisXSqlSyntaxHighlighter}
 * coloring directly on {@link XmlText} nodes within injected Mapper XML.
 */
public class MyBatisXXmlScriptSqlHighlightAnnotator implements Annotator, DumbAware {

    private final SqlLexer sqlLexer = new SqlLexer();

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!(element instanceof XmlText xmlText)) {
            return;
        }
        if (!SqlLanguageResolver.shouldInjectAnnotationFallbackSql(xmlText.getProject())) {
            return;
        }
        PsiFile containingFile = xmlText.getContainingFile();
        if (containingFile == null || !DomUtils.isMybatisFile(containingFile)) {
            return;
        }
        if (!InjectedLanguageManager.getInstance(xmlText.getProject()).isInjectedFragment(containingFile)) {
            return;
        }
        if (!MapperXmlSqlInjector.isInsideStatementTag(xmlText)) {
            return;
        }

        List<TextRange> ranges = MapperXmlSqlInjector.collectSqlRanges(xmlText);
        if (ranges.isEmpty()) {
            return;
        }

        String hostText = xmlText.getText();
        int hostBase = xmlText.getTextRange().getStartOffset();
        PsiFile topFile = InjectedLanguageManager.getInstance(xmlText.getProject()).getTopLevelFile(containingFile);
        VirtualFile topVFile = topFile != null ? topFile.getVirtualFile() : null;
        String topPath = topVFile != null ? topVFile.getPath() : null;
        String statementId = MapperXmlSqlInjector.findEnclosingStatementId(xmlText);
        SqlDialect dialect = SqlLanguageResolver.resolveDialectForContext(xmlText.getProject(), topPath, statementId);

        for (TextRange relRange : ranges) {
            int segStart = Math.max(0, relRange.getStartOffset());
            int segEnd = Math.min(hostText.length(), relRange.getEndOffset());
            if (segStart >= segEnd) {
                continue;
            }
            String segment = hostText.substring(segStart, segEnd);
            List<TokenSpan> spans = sqlLexer.tokenizeWithSpans(segment, dialect);
            for (TokenSpan span : spans) {
                if (span.type() == null) {
                    continue;
                }
                IElementType elementType = MyBatisXSqlTokenTypes.map(span.type(), segment, span.start(), span.end());
                TextAttributesKey key = MyBatisXSqlSyntaxHighlighter.mapKey(elementType);
                if (key == null) {
                    continue;
                }
                int absStart = hostBase + segStart + span.start();
                int absEnd = hostBase + segStart + span.end();
                if (absEnd > absStart) {
                    holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                        .range(new TextRange(absStart, absEnd))
                        .textAttributes(key)
                        .create();
                }
            }
        }
    }
}
