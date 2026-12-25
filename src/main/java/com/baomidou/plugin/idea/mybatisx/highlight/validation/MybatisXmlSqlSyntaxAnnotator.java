package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.lang.ASTNode;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Validates complete SQL statements inside MyBatis Mapper XML statement tags
 * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}) using Druid.
 * <p>
 * Disabled by default; controlled by {@code MybatisXSettings#isSqlSyntaxValidationEnabled()}.
 * Reusable {@code <sql>} fragments are intentionally skipped to avoid false positives.
 */
public class MybatisXmlSqlSyntaxAnnotator implements Annotator {

    private static final Set<String> VALIDATABLE_TAGS = Set.of("select", "insert", "update", "delete");

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!SqlLanguageResolver.isSqlSyntaxValidationEnabled()) {
            return;
        }
        if (!(element instanceof XmlTag tag)) {
            return;
        }
        if (DumbService.isDumb(element.getProject()) || !DomUtils.isMybatisFile(tag.getContainingFile())) {
            return;
        }
        String tagName = tag.getName().toLowerCase(Locale.ROOT);
        if (!VALIDATABLE_TAGS.contains(tagName)) {
            return;
        }

        int bodyStart = -1;
        int bodyEnd = -1;
        for (ASTNode child = tag.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            if (child.getElementType() == XmlTokenType.XML_TAG_END) {
                bodyStart = child.getTextRange().getEndOffset();
                break;
            }
            if (child.getElementType() == XmlTokenType.XML_EMPTY_ELEMENT_END) {
                return;
            }
        }
        for (ASTNode child = tag.getNode().getLastChildNode(); child != null; child = child.getTreePrev()) {
            if (child.getElementType() == XmlTokenType.XML_END_TAG_START) {
                bodyEnd = child.getTextRange().getStartOffset();
                break;
            }
        }
        if (bodyStart < 0 || bodyEnd <= bodyStart) {
            return;
        }

        int tagStart = tag.getTextRange().getStartOffset();
        String tagText = tag.getText();
        int relStart = bodyStart - tagStart;
        int relEnd = bodyEnd - tagStart;
        if (relStart < 0 || relEnd > tagText.length() || relStart >= relEnd) {
            return;
        }

        String xmlBody = tagText.substring(relStart, relEnd);
        List<SqlSyntaxError> errors = SqlSyntaxValidator.validateMybatisXmlStatement(
            xmlBody,
            SqlLanguageResolver.resolveGlobalDialect()
        );
        for (SqlSyntaxError error : errors) {
            int start = bodyStart + error.startOffset();
            int end = bodyStart + error.endOffset();
            if (end <= start) {
                end = Math.min(start + 1, bodyEnd);
            }
            if (start >= bodyEnd) {
                start = Math.max(bodyStart, bodyEnd - 1);
                end = bodyEnd;
            }
            holder.newAnnotation(HighlightSeverity.ERROR, error.message())
                .range(new TextRange(start, end))
                .create();
        }
    }
}
