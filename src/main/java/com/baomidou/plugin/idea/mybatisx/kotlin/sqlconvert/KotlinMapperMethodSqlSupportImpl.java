package com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.service.KotlinService;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.PsiXmlStatementExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.KotlinMapperMethodSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.ValueArgument;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Kotlin plugin implementation of {@link KotlinMapperMethodSqlSupport}.
 * Supports Kotlin Mapper interface functions annotated with {@code @Select/@Insert/@Update/@Delete}
 * as well as abstract interface functions bound to Mapper XML statements.
 */
public final class KotlinMapperMethodSqlSupportImpl implements KotlinMapperMethodSqlSupport {

    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations";
    private static final String MYBATIS_ANNOTATIONS_PREFIX = MYBATIS_ANNOTATIONS_PKG + ".";
    private static final Set<String> STATEMENT_NAMES = Set.of("Select", "Insert", "Update", "Delete");

    public enum KotlinMethodKind {
        ANNOTATION,
        XML_BOUND
    }

    @Override
    public @Nullable PsiElement findTargetFunctionAtOffset(@NotNull PsiFile file, int hostOffset) {
        if (!(file instanceof KtFile ktFile) || !ktFile.isValid()) {
            return null;
        }
        int len = ktFile.getTextLength();
        if (len <= 0) {
            return null;
        }
        int safe = Math.max(0, Math.min(hostOffset, len - 1));
        PsiElement leaf = ktFile.findElementAt(safe);
        KtNamedFunction fn = leaf != null ? PsiTreeUtil.getParentOfType(leaf, KtNamedFunction.class, false) : null;
        if (fn == null && safe > 0) {
            PsiElement prev = ktFile.findElementAt(safe - 1);
            fn = prev != null ? PsiTreeUtil.getParentOfType(prev, KtNamedFunction.class, false) : null;
        }
        if (fn == null) {
            return null;
        }
        return classifyKotlinFunction(fn) != null ? fn : null;
    }

    @Override
    public @Nullable ExtractedMethodTarget extract(@NotNull Project project, @NotNull PsiElement ktFunctionElement) {
        if (!(ktFunctionElement instanceof KtNamedFunction fn) || !fn.isValid()) {
            return null;
        }
        PsiFile containing = fn.getContainingFile();
        if (!(containing instanceof KtFile ktFile)) {
            return null;
        }
        KtAnnotationEntry stmtAnn = findStatementAnnotation(fn, ktFile);
        if (stmtAnn != null) {
            return extractFromAnnotationFunction(project, fn, ktFile, stmtAnn);
        }
        if (KotlinPsiUtils.isAbstractInterfaceFunction(fn)) {
            return extractFromXmlBoundFunction(project, fn);
        }
        return null;
    }

    public static @Nullable KotlinMethodKind classifyKotlinFunction(@Nullable KtNamedFunction fn) {
        if (fn == null || !fn.isValid()) {
            return null;
        }
        KtClass parentClass = PsiTreeUtil.getParentOfType(fn, KtClass.class);
        if (parentClass == null || !parentClass.isInterface()) {
            return null;
        }
        PsiFile file = fn.getContainingFile();
        if (file instanceof KtFile ktFile && findStatementAnnotation(fn, ktFile) != null) {
            return KotlinMethodKind.ANNOTATION;
        }
        if (KotlinPsiUtils.isAbstractInterfaceFunction(fn)) {
            KotlinService kotlinService = KotlinService.getInstance(fn.getProject());
            if (kotlinService != null && kotlinService.hasStatement(fn)) {
                return KotlinMethodKind.XML_BOUND;
            }
        }
        return null;
    }

    public static int computeFunctionAnchorOffset(@NotNull KtNamedFunction fn) {
        for (PsiElement child = fn.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof PsiWhiteSpace || child instanceof PsiComment || child.getTextLength() == 0) {
                continue;
            }
            return child.getTextRange().getStartOffset();
        }
        return fn.getTextRange().getStartOffset();
    }

    private static @Nullable KtAnnotationEntry findStatementAnnotation(@NotNull KtNamedFunction fn,
                                                                       @NotNull KtFile ktFile) {
        for (KtAnnotationEntry entry : fn.getAnnotationEntries()) {
            if (isKotlinStatementAnnotation(entry, ktFile)) {
                return entry;
            }
        }
        return null;
    }

    private static boolean isKotlinStatementAnnotation(@NotNull KtAnnotationEntry entry, @NotNull KtFile ktFile) {
        var callee = entry.getCalleeExpression();
        if (callee == null) {
            return false;
        }
        String text = callee.getText().trim();
        if (text.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
            return STATEMENT_NAMES.contains(text.substring(MYBATIS_ANNOTATIONS_PREFIX.length()));
        }
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if (MYBATIS_ANNOTATIONS_PKG.equals(fq) && directive.isAllUnder() && STATEMENT_NAMES.contains(text)) {
                return true;
            }
            if (fq.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
                String simple = fq.substring(MYBATIS_ANNOTATIONS_PREFIX.length());
                if (STATEMENT_NAMES.contains(simple)) {
                    String alias = directive.getAliasName();
                    String effective = (alias != null && !alias.isBlank()) ? alias : simple;
                    if (effective.equals(text)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static @Nullable KtExpression findAnnotationValueExpression(@NotNull KtAnnotationEntry entry) {
        for (ValueArgument arg : entry.getValueArguments()) {
            if (!arg.isNamed()
                || (arg.getArgumentName() != null && "value".equals(arg.getArgumentName().getAsName().asString()))) {
                return arg.getArgumentExpression();
            }
        }
        return null;
    }

    private static boolean appendKotlinSqlExpression(@Nullable KtExpression expr, @NotNull StringBuilder out) {
        if (expr instanceof KtStringTemplateExpression str) {
            for (KtStringTemplateEntry entry : str.getEntries()) {
                if (entry instanceof KtStringTemplateEntryWithExpression) {
                    return false;
                }
            }
            TextRange range = ElementManipulators.getValueTextRange(str);
            String hostText = str.getText();
            int start = Math.max(0, Math.min(range.getStartOffset(), hostText.length()));
            int end = Math.max(start, Math.min(range.getEndOffset(), hostText.length()));
            String raw = hostText.substring(start, end);
            boolean isRaw = hostText.startsWith("\"\"\"");
            out.append(isRaw ? raw : unescapeKotlinString(raw));
            return true;
        }
        if (expr instanceof KtCollectionLiteralExpression collection) {
            List<KtExpression> inner = collection.getInnerExpressions();
            for (int i = 0; i < inner.size(); i++) {
                if (!appendKotlinSqlExpression(inner.get(i), out)) {
                    return false;
                }
                if (i < inner.size() - 1) {
                    out.append('\n');
                }
            }
            return true;
        }
        if (expr instanceof KtCallExpression call) {
            KtExpression callee = call.getCalleeExpression();
            if (callee != null && "arrayOf".equals(callee.getText().trim())) {
                List<? extends ValueArgument> args = call.getValueArguments();
                for (int i = 0; i < args.size(); i++) {
                    if (!appendKotlinSqlExpression(args.get(i).getArgumentExpression(), out)) {
                        return false;
                    }
                    if (i < args.size() - 1) {
                        out.append('\n');
                    }
                }
                return true;
            }
            return false;
        }
        if (expr instanceof KtBinaryExpression bin && bin.getOperationToken() == KtTokens.PLUS) {
            return appendKotlinSqlExpression(bin.getLeft(), out) && appendKotlinSqlExpression(bin.getRight(), out);
        }
        return false;
    }

    private static @NotNull String unescapeKotlinString(@NotNull String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                char next = raw.charAt(++i);
                switch (next) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\'' -> sb.append('\'');
                    case '\\' -> sb.append('\\');
                    case '$' -> sb.append('$');
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static @Nullable ExtractedMethodTarget extractFromAnnotationFunction(@NotNull Project project,
                                                                                 @NotNull KtNamedFunction fn,
                                                                                 @NotNull KtFile ktFile,
                                                                                 @NotNull KtAnnotationEntry entry) {
        KtExpression valueExpr = findAnnotationValueExpression(entry);
        if (valueExpr == null) {
            return null;
        }
        StringBuilder rawBuilder = new StringBuilder();
        if (!appendKotlinSqlExpression(valueExpr, rawBuilder)) {
            return null;
        }
        String rawText = rawBuilder.toString();
        if (rawText.isBlank()) {
            return null;
        }
        boolean isScript = rawText.trim().toLowerCase(Locale.ROOT).startsWith("<script");
        String tagName = resolveAnnotationTagName(entry, ktFile);
        String xmlSafeBody = MapperMethodSqlExtractor.normalizeAnnotationSqlToXmlBody(rawText, isScript);

        KtClass parentClass = PsiTreeUtil.getParentOfType(fn, KtClass.class);
        String namespace = parentClass != null ? KotlinService.resolveCanonicalNamespace(parentClass) : "";
        String methodName = fn.getName() != null ? fn.getName().trim() : "";
        VirtualFile vf = ktFile.getVirtualFile();
        String filePath = vf != null ? vf.getPath() : ktFile.getName();
        String statementKey = filePath + "#" + methodName;

        Map<String, String> sqlFragments = isScript
            ? MapperMethodSqlExtractor.collectMapperSqlFragments(project, namespace)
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
            Optional<PsiMethod> lightMethod = KotlinPsiUtils.toPsiMethod(fn);
            for (SqlVariableSpec spec : prelimSpecs) {
                if (lightMethod.isPresent()) {
                    MapperMethodSqlExtractor.resolveJavaMethodVarTypeHints(
                        project, lightMethod.get(), spec.getName(),
                        javaTypeHints, collectionElemHints, javaDisplayNames
                    );
                }
                if (!javaTypeHints.containsKey(spec.getName())) {
                    resolveKotlinParamHintFallback(fn, spec.getName(), javaTypeHints, collectionElemHints, javaDisplayNames);
                }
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
        return new ExtractedMethodTarget(source, vf);
    }

    private static @Nullable ExtractedMethodTarget extractFromXmlBoundFunction(@NotNull Project project,
                                                                               @NotNull KtNamedFunction fn) {
        KotlinService kotlinService = KotlinService.getInstance(project);
        if (kotlinService == null) {
            return null;
        }
        List<XmlTag> tags = kotlinService.findStatementXmlTags(fn);
        if (tags.isEmpty()) {
            return null;
        }
        XmlTag tag = tags.get(0);
        if (!tag.isValid()) {
            return null;
        }
        PsiFile xmlFile = tag.getContainingFile();
        VirtualFile xmlVf = xmlFile != null ? xmlFile.getVirtualFile() : null;
        SqlStatementSource source = PsiXmlStatementExtractor.extract(project, tag);
        return new ExtractedMethodTarget(source, xmlVf);
    }

    private static void resolveKotlinParamHintFallback(@NotNull KtNamedFunction fn,
                                                       @NotNull String varName,
                                                       @NotNull Map<String, SqlVariableType> javaTypeHints,
                                                       @NotNull Map<String, SqlVariableType> collectionElemHints,
                                                       @NotNull Map<String, String> javaDisplayNames) {
        for (KtParameter param : fn.getValueParameters()) {
            String paramName = resolveKotlinParamName(param);
            if (!varName.equals(paramName)) {
                continue;
            }
            KtTypeReference typeRef = param.getTypeReference();
            if (typeRef == null) {
                return;
            }
            String typeText = typeRef.getText().trim();
            javaDisplayNames.putIfAbsent(varName, typeText);
            String clean = typeText.endsWith("?") ? typeText.substring(0, typeText.length() - 1).trim() : typeText;
            int lt = clean.indexOf('<');
            String raw = lt > 0 ? clean.substring(0, lt).trim() : clean;
            SqlVariableType mapped = mapKotlinTypeName(raw);
            if (mapped != null) {
                javaTypeHints.put(varName, mapped);
                if (mapped == SqlVariableType.COLLECTION && lt > 0 && clean.endsWith(">")) {
                    String inner = clean.substring(lt + 1, clean.length() - 1).trim();
                    if (inner.endsWith("?")) {
                        inner = inner.substring(0, inner.length() - 1).trim();
                    }
                    SqlVariableType elem = mapKotlinTypeName(inner);
                    if (elem != null) {
                        collectionElemHints.put(varName, elem);
                    }
                }
            }
            return;
        }
    }

    private static @Nullable SqlVariableType mapKotlinTypeName(@NotNull String rawType) {
        return switch (rawType) {
            case "String", "CharSequence", "Char" -> SqlVariableType.STRING;
            case "Int", "Long", "Short", "Byte", "Double", "Float", "BigDecimal", "BigInteger", "Number" ->
                SqlVariableType.NUMBER;
            case "Boolean" -> SqlVariableType.BOOLEAN;
            case "LocalDate" -> SqlVariableType.DATE;
            case "LocalDateTime", "Date", "Timestamp", "Instant", "OffsetDateTime", "ZonedDateTime" ->
                SqlVariableType.DATETIME;
            case "List", "MutableList", "Set", "MutableSet", "Collection", "MutableCollection", "Iterable", "Array" ->
                SqlVariableType.COLLECTION;
            default -> SqlVariableType.fromJavaTypeName(rawType);
        };
    }

    private static @Nullable String resolveKotlinParamName(@NotNull KtParameter param) {
        for (KtAnnotationEntry ann : param.getAnnotationEntries()) {
            var shortName = ann.getShortName();
            if (shortName != null && "Param".equals(shortName.asString())) {
                KtExpression expr = findAnnotationValueExpression(ann);
                if (expr != null) {
                    String text = expr.getText().trim();
                    if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
                        return text.substring(1, text.length() - 1);
                    }
                }
            }
        }
        return param.getName();
    }

    private static @NotNull String resolveAnnotationTagName(@NotNull KtAnnotationEntry entry,
                                                            @NotNull KtFile ktFile) {
        var callee = entry.getCalleeExpression();
        if (callee == null) {
            return "select";
        }
        String text = callee.getText().trim();
        if (text.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
            return text.substring(MYBATIS_ANNOTATIONS_PREFIX.length()).toLowerCase(Locale.ROOT);
        }
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if (fq.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
                String simple = fq.substring(MYBATIS_ANNOTATIONS_PREFIX.length());
                if (STATEMENT_NAMES.contains(simple)) {
                    String alias = directive.getAliasName();
                    String effective = (alias != null && !alias.isBlank()) ? alias : simple;
                    if (effective.equals(text)) {
                        return simple.toLowerCase(Locale.ROOT);
                    }
                }
            }
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if ("select".equals(lower) || "insert".equals(lower) || "update".equals(lower) || "delete".equals(lower)) {
            return lower;
        }
        return "select";
    }
}
