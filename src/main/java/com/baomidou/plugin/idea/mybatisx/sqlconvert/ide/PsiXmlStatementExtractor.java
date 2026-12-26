package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.lang.ASTNode;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Extracts MyBatis XML statement tags, reachable {@code <sql>} fragments for {@code <include>}
 * expansion, and Java/Kotlin parameter type hints from IntelliJ PSI.
 */
public final class PsiXmlStatementExtractor {

    public static final Set<String> SUPPORTED_STATEMENT_TAGS = Set.of(
        "select", "insert", "update", "delete", "sql"
    );

    private PsiXmlStatementExtractor() {
    }

    /**
     * Locates the enclosing MyBatis Mapper statement tag ({@code <select>}, {@code <insert>},
     * {@code <update>}, {@code <delete>}, or {@code <sql>}) at {@code caretOffset}.
     */
    public static @Nullable XmlTag findEnclosingStatementTag(@Nullable PsiFile psiFile, int caretOffset) {
        if (!(psiFile instanceof XmlFile xmlFile) || !DomUtils.isMybatisFile(xmlFile)) {
            return null;
        }
        int textLen = xmlFile.getTextLength();
        if (textLen == 0) {
            return null;
        }
        int clamped = Math.max(0, Math.min(caretOffset, textLen - 1));
        XmlTag tag = findStatementTagFromElement(xmlFile.findElementAt(clamped));
        if (tag == null && caretOffset > 0 && caretOffset <= textLen) {
            tag = findStatementTagFromElement(xmlFile.findElementAt(caretOffset - 1));
        }
        return tag;
    }

    private static @Nullable XmlTag findStatementTagFromElement(@Nullable PsiElement element) {
        XmlTag current = PsiTreeUtil.getParentOfType(element, XmlTag.class, false);
        while (current != null) {
            String name = current.getName().toLowerCase(Locale.ROOT);
            if (SUPPORTED_STATEMENT_TAGS.contains(name)) {
                XmlTag parent = current.getParentTag();
                if (parent != null && "mapper".equalsIgnoreCase(parent.getName())) {
                    return current;
                }
            }
            current = current.getParentTag();
        }
        return null;
    }

    /**
     * Builds an immutable {@link SqlStatementSource} snapshot from a Mapper statement {@link XmlTag}.
     * Must be invoked inside a read action.
     */
    public static @NotNull SqlStatementSource extract(@NotNull Project project, @NotNull XmlTag statementTag) {
        XmlFile xmlFile = statementTag.getContainingFile() instanceof XmlFile xf ? xf : null;
        XmlTag rootMapper = xmlFile != null ? xmlFile.getRootTag() : statementTag.getParentTag();
        String namespace = rootMapper != null ? nonNull(rootMapper.getAttributeValue("namespace")) : "";
        String statementId = nonNull(statementTag.getAttributeValue("id"));
        String tagName = statementTag.getName().toLowerCase(Locale.ROOT);
        String rawXmlBody = extractTagInnerText(statementTag);

        VirtualFile vFile = xmlFile != null ? xmlFile.getVirtualFile() : null;
        String filePath = vFile != null ? vFile.getPath() : (xmlFile != null ? xmlFile.getName() : "");
        String statementKey = filePath + "#" + (statementId.isEmpty() ? tagName + "@" + statementTag.getTextOffset() : statementId);

        Map<String, String> sqlFragments = collectSqlFragments(project, rootMapper, namespace);

        // First pass: discover variable paths without Java hints, then resolve Java/Kotlin PsiTypes via OgnlUtils
        SqlStatementSource preliminary = new SqlStatementSource(
            statementKey, namespace, statementId, tagName, rawXmlBody,
            sqlFragments, Map.of(), Map.of(), Map.of(), filePath
        );
        Map<String, SqlVariableType> javaTypeHints = new LinkedHashMap<>();
        Map<String, SqlVariableType> collectionElemHints = new LinkedHashMap<>();
        Map<String, String> javaDisplayNames = new LinkedHashMap<>();

        if (!DumbService.isDumb(project)) {
            PsiMethod[] directMethods = (!namespace.isEmpty() && !statementId.isEmpty())
                ? JavaUtils.findMethods(project, MapperNamespace.of(namespace), statementId).orElse(PsiMethod.EMPTY_ARRAY)
                : PsiMethod.EMPTY_ARRAY;
            List<SqlVariableSpec> prelimSpecs = SqlVariableExtractor.extract(preliminary);
            for (SqlVariableSpec spec : prelimSpecs) {
                resolveTypeHints(project, statementTag, directMethods, spec.getName(),
                    javaTypeHints, collectionElemHints, javaDisplayNames);
            }
        }

        return new SqlStatementSource(
            statementKey,
            namespace,
            statementId,
            tagName,
            rawXmlBody,
            sqlFragments,
            javaTypeHints,
            collectionElemHints,
            javaDisplayNames,
            filePath
        );
    }

    private static void resolveTypeHints(@NotNull Project project,
                                         @NotNull XmlTag statementTag,
                                         @NotNull PsiMethod[] directMethods,
                                         @NotNull String varPath,
                                         @NotNull Map<String, SqlVariableType> javaTypeHints,
                                         @NotNull Map<String, SqlVariableType> collectionElemHints,
                                         @NotNull Map<String, String> javaDisplayNames) {
        try {
            PsiElement resolved = OgnlUtils.resolveExpression(statementTag, varPath);
            if (resolved == null && directMethods.length > 0) {
                for (PsiMethod method : directMethods) {
                    resolved = OgnlUtils.resolveTarget(method, varPath, project);
                    if (resolved != null) {
                        break;
                    }
                }
            }
            if (resolved == null) {
                return;
            }
            PsiType psiType = OgnlUtils.getType(resolved);
            if (psiType == null) {
                return;
            }
            String presentable = psiType.getPresentableText();
            if (presentable != null && !presentable.isBlank()) {
                javaDisplayNames.put(varPath, presentable);
            }
            String canonical = psiType.getCanonicalText();
            SqlVariableType mapped = SqlVariableType.fromJavaTypeName(canonical);
            if (mapped != null) {
                javaTypeHints.put(varPath, mapped);
            }
            PsiType componentType = extractCollectionOrArrayComponentType(project, psiType, mapped);
            if (componentType != null) {
                javaTypeHints.put(varPath, SqlVariableType.COLLECTION);
                SqlVariableType elemType = SqlVariableType.fromJavaTypeName(componentType.getCanonicalText());
                if (elemType != null) {
                    collectionElemHints.put(varPath, elemType);
                }
            }
        } catch (RuntimeException ignored) {
            // Best-effort PSI resolution; gracefully degrade when method or class is unresolved
        }
    }

    private static @Nullable PsiType extractCollectionOrArrayComponentType(@NotNull Project project,
                                                                           @NotNull PsiType type,
                                                                           @Nullable SqlVariableType mappedType) {
        if (type instanceof PsiArrayType arrayType) {
            return arrayType.getComponentType();
        }
        if (type instanceof PsiClassType classType) {
            PsiClassType.ClassResolveResult result = classType.resolveGenerics();
            PsiClass psiClass = result.getElement();
            if (psiClass != null) {
                JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
                GlobalSearchScope scope = GlobalSearchScope.allScope(project);
                PsiClass iterableClass = facade.findClass("java.lang.Iterable", scope);
                if (iterableClass != null
                    && (psiClass.isEquivalentTo(iterableClass) || psiClass.isInheritor(iterableClass, true))
                    && iterableClass.getTypeParameters().length > 0) {
                    PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(
                        iterableClass, psiClass, result.getSubstitutor()
                    );
                    PsiType substituted = substitutor.substitute(iterableClass.getTypeParameters()[0]);
                    if (substituted != null) {
                        return substituted;
                    }
                }
            }
            if (mappedType == SqlVariableType.COLLECTION) {
                PsiType[] typeParams = classType.getParameters();
                if (typeParams.length == 1) {
                    return typeParams[0];
                }
            }
        }
        return null;
    }

    private static @NotNull Map<String, String> collectSqlFragments(@NotNull Project project,
                                                                    @Nullable XmlTag rootMapper,
                                                                    @NotNull String currentNamespace) {
        Map<String, String> fragments = new LinkedHashMap<>();
        // 1. Same-file <sql> fragments (works even in dumb mode!)
        if (rootMapper != null) {
            for (XmlTag subTag : rootMapper.getSubTags()) {
                if ("sql".equalsIgnoreCase(subTag.getName())) {
                    String id = subTag.getAttributeValue("id");
                    if (id != null && !id.isBlank()) {
                        String trimmedId = id.trim();
                        String body = extractTagInnerText(subTag);
                        fragments.put(trimmedId, body);
                        if (!currentNamespace.isBlank()) {
                            fragments.putIfAbsent(currentNamespace + "." + trimmedId, body);
                        }
                    }
                }
            }
        }

        // 2. Project-wide <sql> fragments across all mappers (for cross-namespace <include>)
        if (!DumbService.isDumb(project)) {
            try {
                for (Mapper mapper : MapperUtils.findMappers(project)) {
                    MapperNamespace ns = MapperUtils.getNamespace(mapper);
                    String canonicalNs = ns.getCanonicalName();
                    String jvmNs = ns.getJvmName();
                    for (Sql sql : mapper.getSqls()) {
                        XmlTag sqlTag = sql.getXmlTag();
                        String sqlId = MapperUtils.getId(sql);
                        if (sqlTag == null || sqlId == null || sqlId.isBlank()) {
                            continue;
                        }
                        String trimmedId = sqlId.trim();
                        String body = extractTagInnerText(sqlTag);
                        if (!canonicalNs.isBlank()) {
                            fragments.putIfAbsent(canonicalNs + "." + trimmedId, body);
                        }
                        if (!jvmNs.isBlank()) {
                            fragments.putIfAbsent(jvmNs + "." + trimmedId, body);
                        }
                        if (canonicalNs.equals(currentNamespace)) {
                            fragments.putIfAbsent(trimmedId, body);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // Best effort
            }
        }
        return fragments;
    }

    public static @NotNull String extractTagInnerText(@NotNull XmlTag tag) {
        int bodyStart = -1;
        int bodyEnd = -1;
        for (ASTNode child = tag.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            if (child.getElementType() == XmlTokenType.XML_TAG_END) {
                bodyStart = child.getTextRange().getEndOffset();
                break;
            }
            if (child.getElementType() == XmlTokenType.XML_EMPTY_ELEMENT_END) {
                return "";
            }
        }
        for (ASTNode child = tag.getNode().getLastChildNode(); child != null; child = child.getTreePrev()) {
            if (child.getElementType() == XmlTokenType.XML_END_TAG_START) {
                bodyEnd = child.getTextRange().getStartOffset();
                break;
            }
        }
        if (bodyStart < 0 || bodyEnd <= bodyStart) {
            return "";
        }
        int tagStart = tag.getTextRange().getStartOffset();
        String tagText = tag.getText();
        int relStart = bodyStart - tagStart;
        int relEnd = bodyEnd - tagStart;
        if (relStart < 0 || relEnd > tagText.length() || relStart >= relEnd) {
            return "";
        }
        return tagText.substring(relStart, relEnd);
    }

    private static @NotNull String nonNull(@Nullable String value) {
        return value == null ? "" : value.trim();
    }
}
