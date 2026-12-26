package com.baomidou.plugin.idea.mybatisx.injection;

import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlLanguage;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.lang.ASTNode;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.xml.XmlElementType;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Injects {@link MyBatisXSqlLanguage} into {@link XmlText} nodes inside MyBatis Mapper XML
 * statement tags ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>})
 * when no external {@code SQL} plugin is active (or when highlighting mode is set to {@code ALWAYS}).
 */
public class MapperXmlSqlInjector implements MultiHostInjector {

    private static final Logger LOG = Logger.getInstance(MapperXmlSqlInjector.class);
    private static final Pattern XML_COMMENT_PATTERN = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_ENTITY_PATTERN = Pattern.compile("&(?:#\\d+|#x[0-9a-fA-F]+|[a-zA-Z][\\w.-]*);");

    @Override
    public @NotNull List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
        return List.of(XmlText.class);
    }

    @Override
    public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
        if (!SqlLanguageResolver.shouldInjectFallbackSql(context.getProject())) {
            return;
        }
        if (!(context instanceof XmlText xmlText) || !(xmlText instanceof PsiLanguageInjectionHost host) || !host.isValidHost()) {
            return;
        }
        PsiFile containingFile = xmlText.getContainingFile();
        if (!DomUtils.isMybatisFile(containingFile)) {
            return;
        }
        // IntelliJ forbids nested injection inside an already-injected <script> XML fragment;
        // MyBatisXXmlScriptSqlHighlightAnnotator highlights SQL inside <script> annotations instead.
        if (InjectedLanguageManager.getInstance(xmlText.getProject()).isInjectedFragment(containingFile)) {
            return;
        }
        if (!isInsideStatementTag(xmlText)) {
            return;
        }

        List<TextRange> sqlRanges = collectSqlRanges(xmlText);
        if (sqlRanges.isEmpty()) {
            return;
        }

        String hostText = xmlText.getText();
        try {
            registrar.startInjecting(MyBatisXSqlLanguage.INSTANCE);
            for (int i = 0; i < sqlRanges.size(); i++) {
                TextRange range = sqlRanges.get(i);
                String placePrefix = i == 0
                    ? buildBridgeText(hostText, 0, range.getStartOffset(), true)
                    : null;
                String placeSuffix;
                if (i < sqlRanges.size() - 1) {
                    TextRange next = sqlRanges.get(i + 1);
                    placeSuffix = buildBridgeText(hostText, range.getEndOffset(), next.getStartOffset(), false);
                } else {
                    placeSuffix = buildBridgeText(hostText, range.getEndOffset(), hostText.length(), true);
                }
                registrar.addPlace(placePrefix, placeSuffix, host, range);
            }
            registrar.doneInjecting();
        } catch (IllegalStateException | IllegalArgumentException ex) {
            // In Ultimate + ALWAYS mode, platform SQL injection may already occupy this exact range.
            LOG.debug("Skipped fallback MyBatisXSql injection for XmlText: " + ex.getMessage());
        }
    }

    public static boolean isInsideStatementTag(@NotNull PsiElement element) {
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

    public static @Nullable String findEnclosingStatementId(@Nullable PsiElement element) {
        PsiElement current = element;
        while (current != null) {
            if (current instanceof XmlTag tag) {
                String name = tag.getName().toLowerCase(Locale.ROOT);
                if (MybatisXmlScanner.STATEMENT_TAGS.contains(name)) {
                    String id = tag.getAttributeValue("id");
                    return (id == null || id.isBlank()) ? null : id.trim();
                }
            }
            current = current.getParent();
        }
        return null;
    }

    /**
     * Collects contiguous, whitespace-trimmed SQL character ranges within {@code xmlText},
     * preserving internal whitespace ({@link XmlTokenType#XML_WHITE_SPACE}) and XML character entities
     * ({@code &lt;}, {@code &gt;}, {@code &amp;}) while extracting {@code <![CDATA[ ... ]]>} interiors
     * (excluding the CDATA wrapper delimiters) and skipping XML comments.
     */
    public static @NotNull List<TextRange> collectSqlRanges(@NotNull XmlText xmlText) {
        int hostStart = xmlText.getTextRange().getStartOffset();
        String hostText = xmlText.getText();
        int hostLen = hostText.length();
        List<TextRange> ranges = new ArrayList<>();

        int runStart = -1;
        int runEnd = -1;

        for (ASTNode child = xmlText.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            IElementType type = child.getElementType();
            int relStart = Math.max(0, child.getTextRange().getStartOffset() - hostStart);
            int relEnd = Math.min(hostLen, child.getTextRange().getEndOffset() - hostStart);
            if (relStart >= relEnd) {
                continue;
            }

            if (type == XmlElementType.XML_CDATA) {
                flushTrimmedRange(hostText, runStart, runEnd, ranges);
                runStart = -1;
                runEnd = -1;
                collectCdataInnerRange(child, hostStart, hostText, ranges);
            } else if (type == XmlElementType.XML_COMMENT || type == XmlTokenType.XML_COMMENT_START
                || type == XmlTokenType.XML_COMMENT_CHARACTERS || type == XmlTokenType.XML_COMMENT_END) {
                flushTrimmedRange(hostText, runStart, runEnd, ranges);
                runStart = -1;
                runEnd = -1;
            } else {
                if (runStart < 0) {
                    runStart = relStart;
                }
                runEnd = relEnd;
            }
        }
        flushTrimmedRange(hostText, runStart, runEnd, ranges);
        return ranges;
    }

    private static void collectCdataInnerRange(@NotNull ASTNode cdataNode,
                                               int hostStart,
                                               @NotNull String hostText,
                                               @NotNull List<TextRange> out) {
        int innerStart = -1;
        int innerEnd = -1;
        for (ASTNode part = cdataNode.getFirstChildNode(); part != null; part = part.getTreeNext()) {
            IElementType partType = part.getElementType();
            if (partType == XmlTokenType.XML_CDATA_START || partType == XmlTokenType.XML_CDATA_END) {
                continue;
            }
            int s = Math.max(0, part.getTextRange().getStartOffset() - hostStart);
            int e = Math.min(hostText.length(), part.getTextRange().getEndOffset() - hostStart);
            if (s < e) {
                if (innerStart < 0) {
                    innerStart = s;
                }
                innerEnd = e;
            }
        }
        flushTrimmedRange(hostText, innerStart, innerEnd, out);
    }

    private static void flushTrimmedRange(@NotNull String text, int start, int end, @NotNull List<TextRange> out) {
        if (start < 0 || end <= start) {
            return;
        }
        int s = start;
        int e = Math.min(end, text.length());
        while (s < e && Character.isWhitespace(text.charAt(s))) {
            s++;
        }
        while (e > s && Character.isWhitespace(text.charAt(e - 1))) {
            e--;
        }
        if (s < e) {
            out.add(new TextRange(s, e));
        }
    }

    private static String buildBridgeText(@NotNull String hostText, int gapStart, int gapEnd, boolean onlyIfHasEntity) {
        int safeStart = Math.max(0, gapStart);
        int safeEnd = Math.min(hostText.length(), gapEnd);
        if (safeStart >= safeEnd) {
            return null;
        }
        String raw = hostText.substring(safeStart, safeEnd);
        boolean hadComment = raw.contains("<!--");
        String cleaned = XML_COMMENT_PATTERN.matcher(raw).replaceAll(" ");
        cleaned = cleaned.replace("<![CDATA[", "").replace("]]>", "");

        Matcher entityMatcher = XML_ENTITY_PATTERN.matcher(cleaned);
        if (entityMatcher.find()) {
            String unescaped = unescapeXmlEntities(cleaned);
            StringBuilder normalized = new StringBuilder(unescaped.length());
            boolean lastWasWs = false;
            for (int i = 0; i < unescaped.length(); i++) {
                char c = unescaped.charAt(i);
                if (Character.isWhitespace(c)) {
                    if (!lastWasWs) {
                        normalized.append(' ');
                        lastWasWs = true;
                    }
                } else {
                    normalized.append(c);
                    lastWasWs = false;
                }
            }
            return normalized.isEmpty() ? null : normalized.toString();
        }

        if (onlyIfHasEntity) {
            return null;
        }
        if (hadComment) {
            return " ";
        }
        for (int i = 0; i < cleaned.length(); i++) {
            if (Character.isWhitespace(cleaned.charAt(i))) {
                return " ";
            }
        }
        return null;
    }

    private static @NotNull String unescapeXmlEntities(@NotNull String text) {
        StringBuilder out = new StringBuilder(text.length());
        Matcher matcher = XML_ENTITY_PATTERN.matcher(text);
        int last = 0;
        while (matcher.find()) {
            out.append(text, last, matcher.start());
            String entity = matcher.group();
            String decoded = StringUtil.unescapeXmlEntities(entity);
            out.append(decoded);
            last = matcher.end();
        }
        out.append(text, last, text.length());
        return out.toString();
    }
}
