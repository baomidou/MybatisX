package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.JavaTokenType;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerExpression;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiIdentifier;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiNewExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParenthesizedExpression;
import com.intellij.psi.PsiPrefixExpression;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeCastExpression;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Unified caller-site detector and SQL extractor for Java (and bridged Kotlin) method calls:
 * <ul>
 *     <li>Inherited MyBatis-Plus 2 ({@code com.baomidou.mybatisplus.mapper.BaseMapper}) and
 *         MyBatis-Plus 3 ({@code com.baomidou.mybatisplus.core.mapper.BaseMapper} / {@code BaseMapperX})
 *         CRUD methods, including {@code ServiceImpl.baseMapper} / {@code getBaseMapper()}</li>
 *     <li>Service layer & {@code ChainWrappers} / {@code Db} Lambda and Chain terminal calls
 *         ({@code lambdaQuery()...list()/one()/count()/exists()/page()}, {@code lambdaUpdate()...update()/remove()}, etc.)</li>
 *     <li>Custom Mapper interface methods (XML-bound, {@code @Select/@Insert/@Update/@Delete}, or {@code default} methods),
 *         pre-populating caller literal/constant arguments into the dialog variable table</li>
 * </ul>
 */
public final class CallerSqlExtractor {

    private static final Set<String> DS_ANNOTATION_SIMPLE_NAMES = Set.of(
        "DS", "DataSource", "TargetDataSource"
    );

    private static final Set<String> SKIPPED_COMMON_METHOD_NAMES = Set.of(
        "equals", "hashCode", "toString", "getClass", "notify", "notifyAll", "wait",
        "println", "print", "printf", "format", "valueOf", "of", "asList", "singletonList",
        "emptyList", "emptySet", "emptyMap", "stream", "parallelStream", "map", "flatMap",
        "filter", "forEach", "collect", "toList", "toSet", "orElse", "orElseGet", "orElseThrow",
        "isPresent", "isEmpty", "isBlank", "isNotBlank", "size", "length", "append",
        "put", "putAll", "add", "addAll", "contains", "containsKey", "builder", "build"
    );

    private static final Set<String> LIST_FACTORY_METHODS = Set.of(
        "of", "asList", "singletonList", "singleton", "newArrayList", "newHashSet", "newLinkedHashSet"
    );

    public enum CallerCallKind {
        MP_INHERITED,
        CHAIN_WRAPPER,
        CUSTOM_MAPPER_METHOD
    }

    public record CallerTarget(
        @NotNull SmartPsiElementPointer<PsiElement> callPointer,
        @NotNull CallerCallKind kind,
        @NotNull String methodName,
        @NotNull String displaySummary,
        int lineNumber,
        boolean kotlin
    ) {
    }

    private CallerSqlExtractor() {
    }

    /**
     * Inspects a leaf {@link PsiElement} for Gutter LineMarker rendering (Java or bridged Kotlin).
     */
    public static @Nullable CallerTarget inspectLeafElement(@NotNull PsiElement leaf) {
        Project project = leaf.getProject();
        if (project.isDisposed() || DumbService.isDumb(project)) {
            return null;
        }
        if (leaf instanceof PsiIdentifier) {
            PsiElement parent = leaf.getParent();
            if (!(parent instanceof PsiReferenceExpression refExpr)
                || refExpr.getReferenceNameElement() != leaf
                || !(refExpr.getParent() instanceof PsiMethodCallExpression call)
                || call.getMethodExpression() != refExpr) {
                return null;
            }
            return classifyJavaCall(call);
        }
        KotlinCallerSqlSupport kotlin = getKotlinSupport(leaf.getContainingFile());
        return kotlin != null ? kotlin.inspectLeafIdentifier(leaf) : null;
    }

    /**
     * Finds the innermost enclosing runnable caller call expression at {@code caretOffset}
     * in a Java or Kotlin file.
     */
    public static @Nullable CallerTarget findEnclosingCallerTarget(@Nullable PsiFile psiFile, int caretOffset) {
        if (psiFile == null || !psiFile.isValid()) {
            return null;
        }
        Project project = psiFile.getProject();
        if (project.isDisposed() || DumbService.isDumb(project)) {
            return null;
        }
        if (psiFile instanceof PsiJavaFile) {
            int len = psiFile.getTextLength();
            if (len <= 0) {
                return null;
            }
            int clamped = Math.max(0, Math.min(caretOffset, len - 1));
            PsiElement leaf = psiFile.findElementAt(clamped);
            CallerTarget found = findEnclosingJavaCallFromElement(leaf);
            if (found == null && clamped > 0) {
                found = findEnclosingJavaCallFromElement(psiFile.findElementAt(clamped - 1));
            }
            return found;
        }
        KotlinCallerSqlSupport kotlin = getKotlinSupport(psiFile);
        return kotlin != null ? kotlin.findEnclosingCallAtOffset(psiFile, caretOffset) : null;
    }

    private static @Nullable CallerTarget findEnclosingJavaCallFromElement(@Nullable PsiElement start) {
        PsiElement cur = start;
        while (cur != null && !(cur instanceof PsiMethod) && !(cur instanceof PsiClass) && !(cur instanceof PsiFile)) {
            if (cur instanceof PsiMethodCallExpression call) {
                CallerTarget target = classifyJavaCall(call);
                if (target != null) {
                    return target;
                }
            }
            cur = cur.getParent();
        }
        return null;
    }

    /**
     * Fast-filtered Java method call classifier. Rejects non-Mapper/non-Chain calls in O(1)
     * before performing full method or XML index resolution.
     */
    public static @Nullable CallerTarget classifyJavaCall(@Nullable PsiMethodCallExpression call) {
        if (call == null || !call.isValid()) {
            return null;
        }
        String methodName = call.getMethodExpression().getReferenceName();
        if (methodName == null || methodName.isBlank()) {
            return null;
        }
        Project project = call.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }

        PsiExpression qual = unwrapJavaParens(call.getMethodExpression().getQualifierExpression());

        // 1. Check MyBatis-Plus Service / ChainWrappers / Db ChainWrapper terminal call (.list(), .one(), .page(), .update(), .remove())
        if (qual != null && JavaWrapperPsiParser.CHAIN_TERMINAL_METHOD_NAMES.contains(methodName)) {
            PsiType qualType = qual.getType();
            if (EntityMetadataResolver.isChainWrapperType(qualType)) {
                return buildJavaCallerTarget(project, call, CallerCallKind.CHAIN_WRAPPER, methodName, null);
            }
        }

        if (SKIPPED_COMMON_METHOD_NAMES.contains(methodName)) {
            return null;
        }

        // 2. Resolve receiver interface class (fast-rejects static calls & concrete non-interface classes!)
        PsiClass receiverInterface = resolveReceiverMapperInterface(call, qual);
        if (receiverInterface == null) {
            return null;
        }

        // 3. Check inherited MP2 / MP3 BaseMapper & BaseMapperX terminal calls
        if (JavaWrapperPsiParser.TERMINAL_METHOD_NAMES.contains(methodName)
            && EntityMetadataResolver.isInheritorOfBaseMapper(receiverInterface)) {
            PsiMethod resolved = call.resolveMethod();
            if (isOverriddenCustomMapperMethod(project, resolved)) {
                return buildJavaCallerTarget(project, call, CallerCallKind.CUSTOM_MAPPER_METHOD, methodName, receiverInterface);
            }
            return buildJavaCallerTarget(project, call, CallerCallKind.MP_INHERITED, methodName, receiverInterface);
        }

        // 4. Check custom Mapper method (@Select/@Update/@Insert/@Delete, default Wrapper method, or XML-bound abstract method)
        PsiMethod resolved = call.resolveMethod();
        if (resolved != null) {
            MapperMethodSqlExtractor.MethodSqlKind customKind =
                MapperMethodSqlExtractor.classifyJavaMethod(resolved, DefaultMethodParseMode.LENIENT);
            if (customKind != null) {
                return buildJavaCallerTarget(project, call, CallerCallKind.CUSTOM_MAPPER_METHOD, methodName, receiverInterface);
            }
        }
        return null;
    }

    private static boolean isOverriddenCustomMapperMethod(@NotNull Project project, @Nullable PsiMethod resolved) {
        if (resolved == null) {
            return false;
        }
        PsiClass declaring = resolved.getContainingClass();
        if (declaring == null || EntityMetadataResolver.isKnownBaseMapperClass(declaring)) {
            return false;
        }
        if (MapperMethodSqlExtractor.findStatementAnnotation(resolved) != null) {
            return true;
        }
        if (resolved.getBody() == null) {
            JavaService javaService = JavaService.getInstance(project);
            return javaService != null && javaService.hasStatement(resolved);
        }
        return false;
    }

    private static @Nullable PsiClass resolveReceiverMapperInterface(@NotNull PsiMethodCallExpression call,
                                                                     @Nullable PsiExpression qual) {
        if (qual != null) {
            if ("this".equals(qual.getText())) {
                PsiClass enclosing = PsiTreeUtil.getParentOfType(call, PsiClass.class, true);
                return isCandidateMapperInterface(enclosing) ? enclosing : null;
            }
            PsiType qualType = qual.getType();
            if (!(qualType instanceof PsiClassType classType)) {
                return null;
            }
            PsiClass cls = classType.resolve();
            return isCandidateMapperInterface(cls) ? cls : null;
        }
        // Unqualified call inside a Mapper default method
        PsiClass enclosing = PsiTreeUtil.getParentOfType(call, PsiClass.class, true);
        return isCandidateMapperInterface(enclosing) ? enclosing : null;
    }

    public static boolean isCandidateMapperInterface(@Nullable PsiClass cls) {
        if (cls == null || !cls.isInterface() || cls.isAnnotationType()) {
            return false;
        }
        String qName = cls.getQualifiedName();
        if (qName != null) {
            if (qName.startsWith("java.")
                || qName.startsWith("javax.")
                || qName.startsWith("jakarta.")
                || qName.startsWith("kotlin.")
                || qName.startsWith("org.slf4j.")
                || qName.startsWith("org.apache.logging.")
                || qName.startsWith("org.springframework.")) {
                return false;
            }
        }
        return true;
    }

    private static @NotNull CallerTarget buildJavaCallerTarget(@NotNull Project project,
                                                               @NotNull PsiMethodCallExpression call,
                                                               @NotNull CallerCallKind kind,
                                                               @NotNull String methodName,
                                                               @Nullable PsiClass receiverInterface) {
        int line = computeLineNumber(project, call);
        String display = buildDisplaySummary(call.getText(), receiverInterface != null ? receiverInterface.getName() : null, methodName);
        SmartPsiElementPointer<PsiElement> ptr = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(call);
        return new CallerTarget(ptr, kind, methodName, display, line, false);
    }

    /**
     * Extracts a {@link MapperMethodSqlExtractor.ExtractedTarget} from a Java or Kotlin call expression.
     * Must be invoked inside a read action.
     */
    public static @Nullable MapperMethodSqlExtractor.ExtractedTarget extract(@NotNull Project project,
                                                                             @NotNull PsiElement callElement) {
        if (!callElement.isValid() || project.isDisposed()) {
            return null;
        }
        if (callElement instanceof PsiMethodCallExpression javaCall) {
            return extractJavaCall(project, javaCall);
        }
        KotlinCallerSqlSupport kotlin = getKotlinSupport(callElement.getContainingFile());
        return kotlin != null ? kotlin.extract(project, callElement) : null;
    }

    private static @Nullable MapperMethodSqlExtractor.ExtractedTarget extractJavaCall(@NotNull Project project,
                                                                                      @NotNull PsiMethodCallExpression call) {
        CallerTarget classified = classifyJavaCall(call);
        if (classified == null) {
            return null;
        }
        Set<String> callerDsHints = collectEnclosingDsAnnotations(call);
        PsiFile callerFile = call.getContainingFile();
        VirtualFile callerVf = callerFile != null ? callerFile.getVirtualFile() : null;
        String callerPath = callerVf != null ? callerVf.getPath() : (callerFile != null ? callerFile.getName() : "caller");
        int line = classified.lineNumber();

        if (classified.kind() == CallerCallKind.CUSTOM_MAPPER_METHOD) {
            PsiMethod resolved = call.resolveMethod();
            if (resolved == null) {
                return null;
            }
            MapperMethodSqlExtractor.ExtractedTarget base = resolveCustomMethodTarget(project, resolved);
            if (base == null) {
                return null;
            }
            Map<String, String> callerDefaults = extractJavaCallLiteralDefaults(project, call, resolved);
            String scopedKey = callerDefaults.isEmpty()
                ? base.source().getStatementKey()
                : callerPath + ":" + (line + 1) + "#" + base.source().getStatementKey();
            SqlStatementSource enriched = base.source().withCallerContext(scopedKey, callerDefaults, callerDsHints);
            VirtualFile targetVf = base.virtualFile() != null ? base.virtualFile() : callerVf;
            return new MapperMethodSqlExtractor.ExtractedTarget(enriched, targetVf);
        }

        // MP_INHERITED or CHAIN_WRAPPER
        PsiExpression qual = unwrapJavaParens(call.getMethodExpression().getQualifierExpression());
        EntityMetadataResolver.ResolvedMapperContext rx = qual != null
            ? EntityMetadataResolver.resolveMapperAndEntityFromType(project, qual.getType())
            : EntityMetadataResolver.resolveMapperAndEntityFromEnclosingClass(
                project, PsiTreeUtil.getParentOfType(call, PsiClass.class, true));

        String stmtMethodName = classified.kind() == CallerCallKind.CHAIN_WRAPPER
            ? buildChainStatementId(call, classified.methodName())
            : classified.methodName();

        Optional<WrapperSqlIr> irOpt = JavaWrapperPsiParser.parseAtCallSite(
            call, rx.mapperClass(), rx.entityClass(), stmtMethodName
        );
        if (irOpt.isEmpty()) {
            return null;
        }
        WrapperSqlIr ir = irOpt.get();
        LogicDeleteMode initialMode = MybatisXDataSourceState.resolveDefaultMethodLogicDeleteModeSafe();
        SqlStatementSource rawSource = WrapperSqlRenderer.toStatementSource(
            ir, initialMode, SqlStatementSource.SourceKind.CALLER_MP
        );
        String callKey = callerPath + ":" + (line + 1) + "#" + ir.namespace() + "." + stmtMethodName;
        SqlStatementSource enriched = rawSource.withCallerContext(callKey, null, callerDsHints);
        VirtualFile bestVf = resolveBestContextVirtualFile(project, ir.namespace(), rx.mapperClass(), callerVf);
        return new MapperMethodSqlExtractor.ExtractedTarget(enriched, bestVf);
    }

    private static @Nullable MapperMethodSqlExtractor.ExtractedTarget resolveCustomMethodTarget(@NotNull Project project,
                                                                                                @NotNull PsiMethod resolved) {
        PsiElement nav = resolved.getNavigationElement();
        if (nav != null && nav != resolved && "kotlin".equalsIgnoreCase(nav.getLanguage().getID())) {
            MapperMethodSqlExtractor.ExtractedTarget ktExtracted = MapperMethodSqlExtractor.extractKotlin(project, nav);
            if (ktExtracted != null) {
                return ktExtracted;
            }
        }
        return MapperMethodSqlExtractor.extract(project, resolved);
    }

    /**
     * Resolves the best {@link VirtualFile} for DataSource binding and {@code .sqlformat} resolution:
     * prefers the Mapper's bound XML file (if any) so existing XML_FILE-scoped DataSource bindings
     * take effect automatically, falling back to the Mapper Java/Kotlin file or the caller file.
     */
    public static @Nullable VirtualFile resolveBestContextVirtualFile(@NotNull Project project,
                                                                      @Nullable String namespace,
                                                                      @Nullable PsiClass mapperClass,
                                                                      @Nullable VirtualFile callerVf) {
        if (namespace != null && !namespace.isBlank() && !DumbService.isDumb(project)) {
            try {
                Collection<Mapper> mappers = MapperUtils.findMappers(project, namespace);
                for (Mapper mapper : mappers) {
                    XmlElement xmlEl = mapper.getXmlElement();
                    if (xmlEl != null && xmlEl.getContainingFile() != null) {
                        VirtualFile xmlVf = xmlEl.getContainingFile().getVirtualFile();
                        if (xmlVf != null) {
                            return xmlVf;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // Fallback below
            }
        }
        if (mapperClass != null && !EntityMetadataResolver.isKnownBaseMapperClass(mapperClass)) {
            PsiElement nav = mapperClass.getNavigationElement();
            PsiFile mapperFile = nav != null ? nav.getContainingFile() : mapperClass.getContainingFile();
            if (mapperFile != null && mapperFile.getVirtualFile() != null && mapperFile.getVirtualFile().isInLocalFileSystem()) {
                return mapperFile.getVirtualFile();
            }
        }
        return callerVf;
    }

    private static @NotNull String buildChainStatementId(@NotNull PsiMethodCallExpression call,
                                                         @NotNull String terminalName) {
        PsiExpression cur = call;
        String starter = null;
        while (cur instanceof PsiMethodCallExpression c) {
            String name = c.getMethodExpression().getReferenceName();
            if (name != null && JavaWrapperPsiParser.CHAIN_STARTER_METHOD_NAMES.contains(name) && c != call) {
                starter = name;
                break;
            }
            cur = unwrapJavaParens(c.getMethodExpression().getQualifierExpression());
        }
        return starter != null ? starter + "." + terminalName : terminalName;
    }

    private static @NotNull Map<String, String> extractJavaCallLiteralDefaults(@NotNull Project project,
                                                                               @NotNull PsiMethodCallExpression call,
                                                                               @NotNull PsiMethod resolvedMethod) {
        Map<String, String> defaults = new LinkedHashMap<>();
        PsiExpression[] args = call.getArgumentList().getExpressions();
        PsiParameter[] params = resolvedMethod.getParameterList().getParameters();
        int count = Math.min(args.length, params.length);
        for (int i = 0; i < count; i++) {
            String rawVal = tryEvaluateJavaArgDefault(project, args[i]);
            if (rawVal == null) {
                continue;
            }
            PsiParameter param = params[i];
            String paramName = param.getName();
            String explicitParam = readParamAnnotationValue(param);
            if (explicitParam != null) {
                defaults.put(explicitParam, rawVal);
            }
            if (!paramName.isBlank()) {
                defaults.putIfAbsent(paramName, rawVal);
            }
            defaults.putIfAbsent("param" + (i + 1), rawVal);
            defaults.putIfAbsent("arg" + i, rawVal);
            if (params.length == 1) {
                defaults.putIfAbsent("value", rawVal);
            }
        }
        return defaults;
    }

    private static @Nullable String readParamAnnotationValue(@NotNull PsiParameter param) {
        for (PsiAnnotation ann : param.getAnnotations()) {
            String qName = ann.getQualifiedName();
            boolean match = Annotation.PARAM.getQualifiedName().equals(qName)
                || (qName == null && ann.getNameReferenceElement() != null
                    && "Param".equals(ann.getNameReferenceElement().getReferenceName()));
            if (match) {
                String val = EntityMetadataResolver.readStringAttribute(ann, "value");
                if (val != null && !val.isBlank()) {
                    return val.trim();
                }
            }
        }
        return null;
    }

    private static @Nullable String tryEvaluateJavaArgDefault(@NotNull Project project,
                                                              @Nullable PsiExpression rawExpr) {
        PsiExpression expr = unwrapJavaParens(rawExpr);
        if (expr == null) {
            return null;
        }
        if (expr instanceof PsiLiteralExpression lit) {
            Object v = lit.getValue();
            return v != null ? String.valueOf(v) : null;
        }
        if (expr instanceof PsiPrefixExpression prefix
            && (prefix.getOperationTokenType() == JavaTokenType.MINUS || prefix.getOperationTokenType() == JavaTokenType.PLUS)
            && unwrapJavaParens(prefix.getOperand()) instanceof PsiLiteralExpression lit
            && lit.getValue() instanceof Number num) {
            return (prefix.getOperationTokenType() == JavaTokenType.MINUS ? "-" : "") + num;
        }
        if (expr instanceof PsiReferenceExpression ref) {
            PsiElement resolved = ref.resolve();
            if (resolved instanceof PsiEnumConstant enumConst) {
                return enumConst.getName();
            }
            if (resolved instanceof PsiField field
                && field.hasModifierProperty(PsiModifier.STATIC)
                && field.hasModifierProperty(PsiModifier.FINAL)) {
                try {
                    PsiConstantEvaluationHelper helper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
                    Object val = helper.computeConstantExpression(expr);
                    if (val != null) {
                        return String.valueOf(val);
                    }
                } catch (RuntimeException ignored) {
                    // Fall through
                }
            }
        }
        if (expr instanceof PsiMethodCallExpression call) {
            String mName = call.getMethodExpression().getReferenceName();
            if (mName != null && LIST_FACTORY_METHODS.contains(mName)) {
                List<String> items = new ArrayList<>();
                for (PsiExpression itemExpr : call.getArgumentList().getExpressions()) {
                    String itemVal = tryEvaluateJavaArgDefault(project, itemExpr);
                    if (itemVal == null) {
                        return null;
                    }
                    items.add(itemVal);
                }
                return String.join(", ", items);
            }
        }
        if (expr instanceof PsiNewExpression newExpr && newExpr.getArrayInitializer() != null) {
            return evaluateJavaArrayInitializer(project, newExpr.getArrayInitializer());
        }
        if (expr instanceof PsiArrayInitializerExpression arrInit) {
            return evaluateJavaArrayInitializer(project, arrInit);
        }
        return null;
    }

    private static @Nullable String evaluateJavaArrayInitializer(@NotNull Project project,
                                                                 @NotNull PsiArrayInitializerExpression init) {
        List<String> items = new ArrayList<>();
        for (PsiExpression item : init.getInitializers()) {
            String v = tryEvaluateJavaArgDefault(project, item);
            if (v == null) {
                return null;
            }
            items.add(v);
        }
        return String.join(", ", items);
    }

    public static @NotNull Set<String> collectEnclosingDsAnnotations(@NotNull PsiElement callElement) {
        Set<String> hints = new LinkedHashSet<>();
        PsiMethod enclosingMethod = PsiTreeUtil.getParentOfType(callElement, PsiMethod.class, true);
        if (enclosingMethod != null) {
            extractDsFromOwner(enclosingMethod, hints);
        }
        PsiClass enclosingClass = PsiTreeUtil.getParentOfType(callElement, PsiClass.class, true);
        while (enclosingClass != null) {
            extractDsFromOwner(enclosingClass, hints);
            enclosingClass = enclosingClass.getContainingClass();
        }
        return hints;
    }

    private static void extractDsFromOwner(@NotNull PsiModifierListOwner owner, @NotNull Set<String> out) {
        var modList = owner.getModifierList();
        if (modList == null) {
            return;
        }
        for (PsiAnnotation ann : modList.getAnnotations()) {
            String qName = ann.getQualifiedName();
            String simple = null;
            if (qName != null) {
                int dot = qName.lastIndexOf('.');
                simple = dot >= 0 ? qName.substring(dot + 1) : qName;
            } else if (ann.getNameReferenceElement() != null) {
                simple = ann.getNameReferenceElement().getReferenceName();
            }
            if (simple == null || !DS_ANNOTATION_SIMPLE_NAMES.contains(simple)) {
                continue;
            }
            PsiAnnotationMemberValue val = ann.findAttributeValue("value");
            if (val == null) {
                val = ann.findAttributeValue("name");
            }
            if (val instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s && !s.isBlank()) {
                out.add(s.trim().toLowerCase(Locale.ROOT));
            } else if (val != null) {
                String raw = val.getText().replace("\"", "").trim();
                if (!raw.isEmpty() && !raw.contains("{")) {
                    out.add(raw.toLowerCase(Locale.ROOT));
                }
            }
        }
    }

    public static int computeLineNumber(@NotNull Project project, @NotNull PsiElement element) {
        PsiFile file = element.getContainingFile();
        if (file == null) {
            return 0;
        }
        Document doc = PsiDocumentManager.getInstance(project).getDocument(file);
        if (doc == null) {
            return 0;
        }
        int offset = Math.max(0, Math.min(element.getTextRange().getStartOffset(), doc.getTextLength()));
        return doc.getLineNumber(offset);
    }

    public static @NotNull String buildDisplaySummary(@NotNull String rawCallText,
                                                      @Nullable String receiverSimpleName,
                                                      @NotNull String methodName) {
        String normalized = rawCallText.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= 68) {
            return normalized;
        }
        String prefix = receiverSimpleName != null && !receiverSimpleName.isBlank()
            ? receiverSimpleName + "." + methodName
            : methodName;
        String truncated = normalized.substring(0, 65) + "...";
        return truncated.contains(methodName) ? truncated : prefix + "(...)";
    }

    private static @Nullable PsiExpression unwrapJavaParens(@Nullable PsiExpression expr) {
        PsiExpression cur = expr;
        while (cur != null) {
            if (cur instanceof PsiParenthesizedExpression p) {
                cur = p.getExpression();
            } else if (cur instanceof PsiTypeCastExpression c) {
                cur = c.getOperand();
            } else {
                break;
            }
        }
        return cur;
    }

    private static @Nullable KotlinCallerSqlSupport getKotlinSupport(@Nullable PsiFile file) {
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
            return project.getService(KotlinCallerSqlSupport.class);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
