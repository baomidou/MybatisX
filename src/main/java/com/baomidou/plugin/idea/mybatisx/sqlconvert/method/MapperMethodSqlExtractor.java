package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.PsiXmlStatementExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.PsiPolyadicExpression;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unified SQL statement extractor for Java (and bridged Kotlin) Mapper interface methods:
 * <ol>
 *     <li>Statement annotations: {@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}
 *         (supports single strings, Java Text Blocks, string arrays, concatenations, and {@code <script>} XML)</li>
 *     <li>Java {@code default} Wrapper / {@code BaseMapperX} shortcut methods</li>
 *     <li>Abstract interface methods bound to a Mapper XML {@code <select|insert|update|delete>} tag</li>
 * </ol>
 */
public final class MapperMethodSqlExtractor {

    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations";
    private static final String MYBATIS_ANNOTATIONS_PREFIX = MYBATIS_ANNOTATIONS_PKG + ".";
    private static final Set<String> STATEMENT_SIMPLE_NAMES = Set.of("Select", "Insert", "Update", "Delete");

    private static final Pattern SCRIPT_WRAPPER = Pattern.compile(
        "(?is)^\\s*<script\\b[^>]*>(.*)</script>\\s*$"
    );

    public enum MethodSqlKind {
        ANNOTATION,
        DEFAULT_WRAPPER,
        XML_BOUND
    }

    public record ExtractedTarget(
        @NotNull SqlStatementSource source,
        @Nullable VirtualFile virtualFile
    ) {
    }

    private MapperMethodSqlExtractor() {
    }

    public static @Nullable MethodSqlKind classifyJavaMethod(@Nullable PsiMethod method,
                                                             @NotNull DefaultMethodParseMode parseMode) {
        if (method == null || !method.isValid()) {
            return null;
        }
        PsiClass containingClass = method.getContainingClass();
        if (containingClass == null || !containingClass.isInterface() || containingClass.isAnnotationType()) {
            return null;
        }
        if (findStatementAnnotation(method) != null) {
            return MethodSqlKind.ANNOTATION;
        }
        if (method.hasModifierProperty(PsiModifier.DEFAULT) && method.getBody() != null) {
            if (JavaWrapperPsiParser.shouldShowInlay(method, parseMode)) {
                return MethodSqlKind.DEFAULT_WRAPPER;
            }
            return null;
        }
        if (method.getBody() == null && !method.hasModifierProperty(PsiModifier.STATIC)) {
            JavaService javaService = JavaService.getInstance(method.getProject());
            if (javaService != null && javaService.hasStatement(method)) {
                return MethodSqlKind.XML_BOUND;
            }
        }
        return null;
    }

    /**
     * Finds the enclosing runnable Java Mapper method at {@code caretOffset}.
     * Always allows {@code default} methods in lenient mode for explicit action/intention invocation
     * when a Wrapper/Mapper call is present.
     */
    public static @Nullable PsiMethod findEnclosingJavaMapperMethod(@Nullable PsiFile psiFile, int caretOffset) {
        if (!(psiFile instanceof PsiJavaFile) || !psiFile.isValid()) {
            return null;
        }
        int len = psiFile.getTextLength();
        if (len <= 0) {
            return null;
        }
        int clamped = Math.max(0, Math.min(caretOffset, len - 1));
        PsiElement leaf = psiFile.findElementAt(clamped);
        PsiMethod method = leaf != null ? PsiTreeUtil.getParentOfType(leaf, PsiMethod.class, false) : null;
        if (method == null && clamped > 0) {
            PsiElement prev = psiFile.findElementAt(clamped - 1);
            method = prev != null ? PsiTreeUtil.getParentOfType(prev, PsiMethod.class, false) : null;
        }
        if (method == null) {
            return null;
        }
        MethodSqlKind kind = classifyJavaMethod(method, DefaultMethodParseMode.LENIENT);
        return kind != null ? method : null;
    }

    /**
     * Finds an enclosing runnable Kotlin Mapper function via the optional Kotlin bridge service.
     */
    public static @Nullable PsiElement findEnclosingKotlinMapperFunction(@Nullable PsiFile psiFile, int caretOffset) {
        if (psiFile == null || !psiFile.isValid()) {
            return null;
        }
        KotlinMapperMethodSqlSupport kotlin = getKotlinSupport(psiFile);
        return kotlin != null ? kotlin.findTargetFunctionAtOffset(psiFile, caretOffset) : null;
    }

    /**
     * Extracts a {@link SqlStatementSource} snapshot from a Java Mapper {@link PsiMethod}.
     * Must be invoked inside a read action.
     */
    public static @Nullable ExtractedTarget extract(@NotNull Project project, @NotNull PsiMethod method) {
        if (!method.isValid()) {
            return null;
        }
        PsiAnnotation stmtAnn = findStatementAnnotation(method);
        if (stmtAnn != null) {
            return extractFromAnnotationMethod(project, method, stmtAnn);
        }
        if (method.hasModifierProperty(PsiModifier.DEFAULT) && method.getBody() != null) {
            return extractFromDefaultMethod(project, method);
        }
        if (method.getBody() == null && !method.hasModifierProperty(PsiModifier.STATIC)) {
            return extractFromXmlBoundMethod(project, method);
        }
        return null;
    }

    /**
     * Extracts a {@link SqlStatementSource} snapshot from a Kotlin Mapper function element via bridge.
     */
    public static @Nullable ExtractedTarget extractKotlin(@NotNull Project project, @NotNull PsiElement ktFunction) {
        if (!ktFunction.isValid()) {
            return null;
        }
        PsiFile file = ktFunction.getContainingFile();
        KotlinMapperMethodSqlSupport kotlin = getKotlinSupport(file);
        if (kotlin == null) {
            return null;
        }
        KotlinMapperMethodSqlSupport.ExtractedMethodTarget res = kotlin.extract(project, ktFunction);
        return res != null ? new ExtractedTarget(res.source(), res.virtualFile()) : null;
    }

    public static @Nullable ExtractedTarget extractFromAnnotationMethod(@NotNull Project project,
                                                                        @NotNull PsiMethod method,
                                                                        @NotNull PsiAnnotation statementAnnotation) {
        String rawText = extractJavaAnnotationSqlText(statementAnnotation);
        if (rawText == null || rawText.isBlank()) {
            return null;
        }
        boolean isScript = rawText.trim().toLowerCase(Locale.ROOT).startsWith("<script");

        String tagName = resolveAnnotationTagName(statementAnnotation);
        String xmlSafeBody = normalizeAnnotationSqlToXmlBody(rawText, isScript);

        PsiClass containingClass = method.getContainingClass();
        String namespace = containingClass != null && containingClass.getQualifiedName() != null
            ? containingClass.getQualifiedName()
            : (containingClass != null && containingClass.getName() != null ? containingClass.getName() : "");
        String methodName = method.getName();
        PsiFile file = method.getContainingFile();
        VirtualFile vf = file != null ? file.getVirtualFile() : null;
        String filePath = vf != null ? vf.getPath() : (file != null ? file.getName() : "");
        String statementKey = filePath + "#" + methodName;

        Map<String, String> sqlFragments = isScript
            ? collectMapperSqlFragments(project, namespace)
            : Map.of();

        SqlStatementSource preliminary = new SqlStatementSource(
            statementKey,
            namespace,
            methodName,
            tagName,
            xmlSafeBody,
            sqlFragments,
            Map.of(),
            Map.of(),
            Map.of(),
            filePath,
            SqlStatementSource.SourceKind.ANNOTATION,
            List.of(),
            null,
            null
        );

        Map<String, SqlVariableType> javaTypeHints = new LinkedHashMap<>();
        Map<String, SqlVariableType> collectionElemHints = new LinkedHashMap<>();
        Map<String, String> javaDisplayNames = new LinkedHashMap<>();

        if (!DumbService.isDumb(project)) {
            List<SqlVariableSpec> prelimSpecs = SqlVariableExtractor.extract(preliminary);
            for (SqlVariableSpec spec : prelimSpecs) {
                resolveJavaMethodVarTypeHints(project, method, spec.getName(),
                    javaTypeHints, collectionElemHints, javaDisplayNames);
            }
        }

        SqlStatementSource source = new SqlStatementSource(
            statementKey,
            namespace,
            methodName,
            tagName,
            xmlSafeBody,
            sqlFragments,
            javaTypeHints,
            collectionElemHints,
            javaDisplayNames,
            filePath,
            SqlStatementSource.SourceKind.ANNOTATION,
            List.of(),
            null,
            null
        );
        return new ExtractedTarget(source, vf);
    }

    public static @Nullable ExtractedTarget extractFromDefaultMethod(@NotNull Project project,
                                                                     @NotNull PsiMethod method) {
        Optional<WrapperSqlIr> irOpt = JavaWrapperPsiParser.parse(method);
        if (irOpt.isEmpty()) {
            return null;
        }
        LogicDeleteMode initialMode = MybatisXDataSourceState.resolveDefaultMethodLogicDeleteModeSafe();
        SqlStatementSource source = WrapperSqlRenderer.toStatementSource(irOpt.get(), initialMode);
        PsiFile file = method.getContainingFile();
        VirtualFile vf = file != null ? file.getVirtualFile() : null;
        return new ExtractedTarget(source, vf);
    }

    public static @Nullable ExtractedTarget extractFromXmlBoundMethod(@NotNull Project project,
                                                                      @NotNull PsiMethod method) {
        JavaService javaService = JavaService.getInstance(project);
        if (javaService == null) {
            return null;
        }
        List<XmlTag> tags = javaService.findStatementXmlTags(method);
        if (tags.isEmpty()) {
            return null;
        }
        XmlTag tag = pickBestStatementTag(tags, method.getContainingClass());
        if (tag == null || !tag.isValid()) {
            return null;
        }
        PsiFile xmlFile = tag.getContainingFile();
        VirtualFile xmlVf = xmlFile != null ? xmlFile.getVirtualFile() : null;
        SqlStatementSource source = PsiXmlStatementExtractor.extract(project, tag);
        return new ExtractedTarget(source, xmlVf);
    }

    private static @Nullable XmlTag pickBestStatementTag(@NotNull List<XmlTag> tags,
                                                         @Nullable PsiClass containingClass) {
        if (tags.size() == 1) {
            return tags.get(0);
        }
        String fqn = containingClass != null ? containingClass.getQualifiedName() : null;
        if (fqn != null && !fqn.isBlank()) {
            for (XmlTag tag : tags) {
                XmlTag parent = tag.getParentTag();
                if (parent != null && fqn.equals(parent.getAttributeValue("namespace"))) {
                    return tag;
                }
            }
        }
        return tags.get(0);
    }

    /**
     * Converts raw annotation SQL into an XML fragment safe for {@code MybatisXmlScanner}:
     * <ul>
     *     <li>If {@code isScript} is true, strips outer {@code <script>...</script>} tags so MyBatis
     *         dynamic tags ({@code <if>}, {@code <where>}, {@code <foreach>}, etc.) are evaluated natively.</li>
     *     <li>If {@code isScript} is false (plain SQL), wraps in {@code <![CDATA[...]]>} so raw comparison
     *         operators ({@code <}, {@code <=}, {@code <>}) never collide with XML tag parsing while
     *         preserving {@code #{...}} / {@code ${...}} placeholder scanning and substitution.</li>
     * </ul>
     */
    public static @NotNull String normalizeAnnotationSqlToXmlBody(@NotNull String rawSql, boolean isScript) {
        if (isScript) {
            Matcher m = SCRIPT_WRAPPER.matcher(rawSql);
            if (m.matches()) {
                return m.group(1);
            }
            return rawSql;
        }
        return wrapInCdata(rawSql);
    }

    public static @NotNull String wrapInCdata(@NotNull String plainSql) {
        if (plainSql.isEmpty()) {
            return plainSql;
        }
        String safe = plainSql.replace("]]>", "]]]]><![CDATA[>");
        return "<![CDATA[" + safe + "]]>";
    }

    public static @Nullable PsiAnnotation findStatementAnnotation(@NotNull PsiMethod method) {
        for (PsiAnnotation annotation : method.getModifierList().getAnnotations()) {
            if (isJavaStatementAnnotation(annotation)) {
                return annotation;
            }
        }
        return null;
    }

    public static boolean isJavaStatementAnnotation(@Nullable PsiAnnotation annotation) {
        if (annotation == null) {
            return false;
        }
        Project project = annotation.getProject();
        if (!DumbService.isDumb(project)) {
            String qualifiedName = annotation.getQualifiedName();
            if (qualifiedName != null) {
                for (Annotation stmt : Annotation.STATEMENT_SYMMETRIES) {
                    if (stmt.getQualifiedName().equals(qualifiedName)) {
                        return true;
                    }
                }
                return false;
            }
        }
        PsiJavaCodeReferenceElement nameRef = annotation.getNameReferenceElement();
        if (nameRef == null) {
            return false;
        }
        String refText = nameRef.getText().trim();
        if (refText.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
            return STATEMENT_SIMPLE_NAMES.contains(refText.substring(MYBATIS_ANNOTATIONS_PREFIX.length()));
        }
        if (!STATEMENT_SIMPLE_NAMES.contains(refText)) {
            return false;
        }
        PsiFile file = annotation.getContainingFile();
        if (!(file instanceof PsiJavaFile javaFile)) {
            return false;
        }
        PsiImportList importList = javaFile.getImportList();
        if (importList == null) {
            return false;
        }
        String expectedFqn = MYBATIS_ANNOTATIONS_PREFIX + refText;
        for (PsiImportStatement stmt : importList.getImportStatements()) {
            String qName = stmt.getQualifiedName();
            if (qName == null) {
                continue;
            }
            if (stmt.isOnDemand() && MYBATIS_ANNOTATIONS_PKG.equals(qName)) {
                return true;
            }
            if (!stmt.isOnDemand() && expectedFqn.equals(qName)) {
                return true;
            }
        }
        return false;
    }

    public static @Nullable String extractJavaAnnotationSqlText(@NotNull PsiAnnotation annotation) {
        PsiAnnotationMemberValue value = null;
        for (PsiNameValuePair pair : annotation.getParameterList().getAttributes()) {
            String name = pair.getName();
            if (name == null || "value".equals(name)) {
                value = pair.getValue();
                break;
            }
        }
        if (value == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        appendJavaAnnotationMemberValue(value, sb);
        return sb.length() == 0 ? null : sb.toString();
    }

    private static void appendJavaAnnotationMemberValue(@NotNull PsiAnnotationMemberValue value,
                                                        @NotNull StringBuilder out) {
        if (value instanceof PsiLiteralExpression literal) {
            if (literal.getValue() instanceof String s) {
                out.append(s);
            }
        } else if (value instanceof PsiArrayInitializerMemberValue array) {
            PsiAnnotationMemberValue[] inits = array.getInitializers();
            for (int i = 0; i < inits.length; i++) {
                int before = out.length();
                appendJavaAnnotationMemberValue(inits[i], out);
                if (i < inits.length - 1 && out.length() > before) {
                    out.append('\n');
                }
            }
        } else if (value instanceof PsiPolyadicExpression poly) {
            for (PsiElement operand : poly.getOperands()) {
                if (operand instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s) {
                    out.append(s);
                }
            }
        }
    }

    public static @NotNull String resolveAnnotationTagName(@NotNull PsiAnnotation annotation) {
        String qName = annotation.getQualifiedName();
        if (qName != null) {
            for (Annotation stmt : Annotation.STATEMENT_SYMMETRIES) {
                if (stmt.getQualifiedName().equals(qName)) {
                    int dot = qName.lastIndexOf('.');
                    String simple = dot >= 0 ? qName.substring(dot + 1) : qName;
                    return simple.toLowerCase(Locale.ROOT);
                }
            }
        }
        var ref = annotation.getNameReferenceElement();
        if (ref != null) {
            String text = ref.getText().trim();
            int dot = text.lastIndexOf('.');
            String simple = dot >= 0 ? text.substring(dot + 1) : text;
            String lower = simple.toLowerCase(Locale.ROOT);
            if ("select".equals(lower) || "insert".equals(lower) || "update".equals(lower) || "delete".equals(lower)) {
                return lower;
            }
        }
        return "select";
    }

    /**
     * Computes the anchor offset for the method-level "Run SQL" inlay hint: the first non-Javadoc,
     * non-whitespace element of {@code method} (right above {@code @Select/@Update}, {@code default},
     * or the method return type / modifier, aligned with IntelliJ Code Vision).
     */
    public static int computeMethodAnchorOffset(@NotNull PsiMethod method) {
        for (PsiElement child = method.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof PsiWhiteSpace || child instanceof PsiDocComment || child instanceof PsiComment) {
                continue;
            }
            if (child.getTextLength() == 0) {
                continue;
            }
            return child.getTextRange().getStartOffset();
        }
        return method.getTextRange().getStartOffset();
    }

    public static void resolveJavaMethodVarTypeHints(@NotNull Project project,
                                                     @NotNull PsiMethod method,
                                                     @NotNull String varPath,
                                                     @NotNull Map<String, SqlVariableType> javaTypeHints,
                                                     @NotNull Map<String, SqlVariableType> collectionElemHints,
                                                     @NotNull Map<String, String> javaDisplayNames) {
        try {
            PsiElement resolved = OgnlUtils.resolveTarget(method, varPath, project);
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
            SqlVariableType mapped = SqlVariableType.fromJavaTypeName(psiType.getCanonicalText());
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
            // Best-effort PSI type resolution
        }
    }

    public static @NotNull Map<String, String> collectMapperSqlFragments(@NotNull Project project,
                                                                         @NotNull String currentNamespace) {
        if (DumbService.isDumb(project)) {
            return Map.of();
        }
        Map<String, String> fragments = new LinkedHashMap<>();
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
                    String body = PsiXmlStatementExtractor.extractTagInnerText(sqlTag);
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
            // Best-effort
        }
        return fragments;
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
                PsiClass iterableClass = facade.findClass("java.lang.Iterable", GlobalSearchScope.allScope(project));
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

    private static @Nullable KotlinMapperMethodSqlSupport getKotlinSupport(@Nullable PsiFile file) {
        if (file == null) {
            return null;
        }
        boolean isKt = "kotlin".equalsIgnoreCase(file.getLanguage().getID());
        if (!isKt) {
            VirtualFile vf = file.getVirtualFile();
            isKt = vf != null && "kt".equalsIgnoreCase(vf.getExtension());
        }
        if (!isKt) {
            return null;
        }
        Project project = file.getProject();
        if (project.isDisposed()) {
            return null;
        }
        try {
            return project.getService(KotlinMapperMethodSqlSupport.class);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
