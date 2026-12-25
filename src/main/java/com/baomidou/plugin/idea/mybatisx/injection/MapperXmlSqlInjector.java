package com.baomidou.plugin.idea.mybatisx.injection;

import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlLanguage;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.lang.ASTNode;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Injects {@link MyBatisXSqlLanguage} into {@link XmlText} nodes inside MyBatis Mapper XML
 * statement tags ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>})
 * when no external {@code SQL} plugin is active (or when highlighting mode is set to {@code ALWAYS}).
 */
public class MapperXmlSqlInjector implements MultiHostInjector {

    private static final Logger LOG = Logger.getInstance(MapperXmlSqlInjector.class);

    @Override
    public @NotNull List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
        return List.of(XmlText.class);
    }

    @Override
    public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
        if (!SqlLanguageResolver.shouldInjectFallbackSql()) {
            return;
        }
        if (!(context instanceof XmlText xmlText) || !(xmlText instanceof PsiLanguageInjectionHost host) || !host.isValidHost()) {
            return;
        }
        if (!DomUtils.isMybatisFile(xmlText.getContainingFile())) {
            return;
        }
        if (!isInsideStatementTag(xmlText)) {
            return;
        }

        List<TextRange> dataRanges = collectSqlDataRanges(xmlText);
        if (dataRanges.isEmpty()) {
            return;
        }

        try {
            registrar.startInjecting(MyBatisXSqlLanguage.INSTANCE);
            for (TextRange range : dataRanges) {
                registrar.addPlace(null, null, host, range);
            }
            registrar.doneInjecting();
        } catch (IllegalStateException | IllegalArgumentException ex) {
            // In Ultimate + ALWAYS mode, platform SQL injection may already occupy this exact range.
            LOG.debug("Skipped fallback MyBatisXSql injection for XmlText: " + ex.getMessage());
        }
    }

    private static boolean isInsideStatementTag(@NotNull PsiElement element) {
        PsiElement current = element.getParent();
        while (current != null) {
            if (current instanceof XmlTag tag) {
                String name = tag.getName().toLowerCase(Locale.ROOT);
                if (MybatisXmlScanner.STATEMENT_TAGS.contains(name)) {
                    return true;
                }
            }
            current = current.getParent();
        }
        return false;
    }

    /**
     * Collects inner character ranges for {@link XmlTokenType#XML_DATA_CHARACTERS} nodes (excluding
     * {@code <![CDATA[} / {@code ]]>} delimiters and XML comments). Skips whitespace-only nodes.
     */
    private static @NotNull List<TextRange> collectSqlDataRanges(@NotNull XmlText xmlText) {
        int hostStart = xmlText.getTextRange().getStartOffset();
        String hostText = xmlText.getText();
        List<TextRange> ranges = new ArrayList<>();
        boolean hasNonWhitespace = false;

        for (ASTNode child = xmlText.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            if (child.getElementType() != XmlTokenType.XML_DATA_CHARACTERS) {
                continue;
            }
            int relStart = child.getTextRange().getStartOffset() - hostStart;
            int relEnd = child.getTextRange().getEndOffset() - hostStart;
            if (relStart < 0 || relEnd > hostText.length() || relStart >= relEnd) {
                continue;
            }
            if (!hasNonWhitespace) {
                for (int i = relStart; i < relEnd; i++) {
                    if (!Character.isWhitespace(hostText.charAt(i))) {
                        hasNonWhitespace = true;
                        break;
                    }
                }
            }
            ranges.add(new TextRange(relStart, relEnd));
        }

        return hasNonWhitespace ? ranges : List.of();
    }
}
