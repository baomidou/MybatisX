package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.lang.ASTNode;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Shared PSI helper for locating the enclosing MyBatis Mapper XML statement tag,
 * resolving host caret offsets across injected SQL fragments, and building {@code <include>} resolvers.
 * Contains zero {@code com.intellij.database.*} dependencies.
 */
public final class MapperXmlPsiSqlSupport {

    public static final Set<String> STATEMENT_TAGS = Set.of("select", "insert", "update", "delete", "sql");

    public record StatementContext(
        @NotNull XmlFile xmlFile,
        @Nullable VirtualFile virtualFile,
        @Nullable String filePath,
        @NotNull XmlTag statementTag,
        @Nullable String statementId,
        @NotNull String xmlBody,
        int bodyStartOffset,
        int bodyCaretOffset,
        @NotNull Function<String, String> includeResolver
    ) {
    }

    private MapperXmlPsiSqlSupport() {
    }

    public static @Nullable StatementContext resolveStatementContext(@NotNull PsiElement element,
                                                                     int editorOrPsiOffset,
                                                                     @Nullable Editor editor) {
        Project project = element.getProject();
        if (project.isDisposed()) {
            return null;
        }
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(project);
        PsiFile rawTop = manager.getTopLevelFile(element);
        PsiFile topLevelFile = rawTop != null ? rawTop.getOriginalFile() : null;
        if (!(topLevelFile instanceof XmlFile xmlFile) || !DomUtils.isMybatisFile(xmlFile)) {
            return null;
        }
        // Skip <script> annotations injected inside Java/Kotlin files
        if (manager.isInjectedFragment(topLevelFile)) {
            return null;
        }

        int hostOffset = resolveHostOffset(element, editorOrPsiOffset, editor, topLevelFile, manager);
        if (hostOffset < 0) {
            return null;
        }
        int fileLen = xmlFile.getTextLength();
        int safeProbe = Math.max(0, Math.min(hostOffset, Math.max(0, fileLen - 1)));
        PsiElement leaf = xmlFile.findElementAt(safeProbe);
        if (leaf == null) {
            return null;
        }
        XmlTag stmtTag = findEnclosingStatementTag(leaf);
        if (stmtTag == null) {
            return null;
        }
        int[] bodyRange = extractTagBodyRange(stmtTag);
        if (bodyRange == null) {
            return null;
        }
        int bodyStart = bodyRange[0];
        int bodyEnd = bodyRange[1];
        if (hostOffset < bodyStart || hostOffset > bodyEnd) {
            return null;
        }
        String xmlBody = extractRangeText(stmtTag, bodyStart, bodyEnd);
        if (xmlBody == null) {
            return null;
        }
        VirtualFile vf = xmlFile.getVirtualFile();
        String filePath = vf != null ? vf.getPath() : null;
        String rawId = stmtTag.getAttributeValue("id");
        String statementId = (rawId == null || rawId.isBlank()) ? null : rawId.trim();
        Function<String, String> includeResolver = buildIncludeResolver(xmlFile, project);

        return new StatementContext(
            xmlFile,
            vf,
            filePath,
            stmtTag,
            statementId,
            xmlBody,
            bodyStart,
            hostOffset - bodyStart,
            includeResolver
        );
    }

    private static int resolveHostOffset(@NotNull PsiElement element,
                                         int psiOffset,
                                         @Nullable Editor editor,
                                         @NotNull PsiFile topLevelFile,
                                         @NotNull InjectedLanguageManager manager) {
        if (editor != null) {
            Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(editor);
            if (topEditor.getDocument() == topLevelFile.getViewProvider().getDocument()) {
                return topEditor.getCaretModel().getOffset();
            }
        }
        PsiFile containing = element.getContainingFile();
        if (containing == null) {
            return -1;
        }
        if (containing.getOriginalFile().equals(topLevelFile)) {
            return psiOffset;
        }
        if (manager.isInjectedFragment(containing)) {
            int clamped = Math.max(0, Math.min(psiOffset, containing.getTextLength()));
            TextRange mapped = manager.injectedToHost(containing, new TextRange(clamped, clamped));
            if (mapped != null) {
                return mapped.getStartOffset();
            }
            return manager.injectedToHost(element, element.getTextOffset());
        }
        return -1;
    }

    private static @Nullable XmlTag findEnclosingStatementTag(@NotNull PsiElement leaf) {
        XmlTag tag = PsiTreeUtil.getParentOfType(leaf, XmlTag.class, false);
        while (tag != null) {
            String name = tag.getName().toLowerCase(Locale.ROOT);
            if (STATEMENT_TAGS.contains(name)) {
                return tag;
            }
            tag = tag.getParentTag();
        }
        return null;
    }

    public static @Nullable int[] extractTagBodyRange(@NotNull XmlTag tag) {
        int bodyStart = -1;
        int bodyEnd = -1;
        for (ASTNode child = tag.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            if (child.getElementType() == XmlTokenType.XML_TAG_END) {
                bodyStart = child.getTextRange().getEndOffset();
                break;
            }
            if (child.getElementType() == XmlTokenType.XML_EMPTY_ELEMENT_END) {
                return null;
            }
        }
        for (ASTNode child = tag.getNode().getLastChildNode(); child != null; child = child.getTreePrev()) {
            if (child.getElementType() == XmlTokenType.XML_END_TAG_START) {
                bodyEnd = child.getTextRange().getStartOffset();
                break;
            }
        }
        if (bodyStart < 0 || bodyEnd < bodyStart) {
            return null;
        }
        return new int[]{bodyStart, bodyEnd};
    }

    private static @Nullable String extractRangeText(@NotNull XmlTag tag, int absStart, int absEnd) {
        int tagStart = tag.getTextRange().getStartOffset();
        String tagText = tag.getText();
        int relStart = absStart - tagStart;
        int relEnd = absEnd - tagStart;
        if (relStart < 0 || relEnd > tagText.length() || relStart > relEnd) {
            return null;
        }
        return tagText.substring(relStart, relEnd);
    }

    public static @NotNull Function<String, String> buildIncludeResolver(@NotNull XmlFile xmlFile, @NotNull Project project) {
        Map<String, String> localFragments = new HashMap<>();
        String localNamespace = null;
        XmlTag rootTag = xmlFile.getRootTag();
        if (rootTag != null) {
            String ns = rootTag.getAttributeValue("namespace");
            if (ns != null && !ns.isBlank()) {
                localNamespace = ns.trim();
            }
            for (XmlTag subTag : rootTag.getSubTags()) {
                if ("sql".equalsIgnoreCase(subTag.getName())) {
                    String id = subTag.getAttributeValue("id");
                    if (id != null && !id.isBlank()) {
                        int[] range = extractTagBodyRange(subTag);
                        if (range != null) {
                            String body = extractRangeText(subTag, range[0], range[1]);
                            if (body != null) {
                                String trimmedId = id.trim();
                                localFragments.put(trimmedId, body);
                                if (localNamespace != null) {
                                    localFragments.put(localNamespace + "." + trimmedId, body);
                                }
                            }
                        }
                    }
                }
            }
        }

        return refid -> {
            if (refid == null || refid.isBlank()) {
                return null;
            }
            String trimmed = refid.trim();
            String local = localFragments.get(trimmed);
            if (local != null) {
                return local;
            }
            int lastDot = trimmed.lastIndexOf('.');
            if (lastDot <= 0 || lastDot >= trimmed.length() - 1 || DumbService.isDumb(project)) {
                return null;
            }
            String targetNamespace = trimmed.substring(0, lastDot);
            String targetId = trimmed.substring(lastDot + 1);
            try {
                Collection<Mapper> mappers = MapperUtils.findMappers(project, targetNamespace);
                for (Mapper mapper : mappers) {
                    for (Sql sql : mapper.getSqls()) {
                        if (targetId.equals(sql.getId().getStringValue())) {
                            XmlTag sqlTag = sql.getXmlTag();
                            if (sqlTag != null) {
                                int[] range = extractTagBodyRange(sqlTag);
                                if (range != null) {
                                    return extractRangeText(sqlTag, range[0], range[1]);
                                }
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                return null;
            }
            return null;
        };
    }
}
