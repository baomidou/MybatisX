package com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor.CallerCallKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor.CallerTarget;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.DefaultMethodParseMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.EntityMetadataResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.EntityMetadataResolver.EntityMetadata;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.JavaWrapperPsiParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.KotlinCallerSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteConfig;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.Combinator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.CompareOp;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ConditionNode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.DynamicGuard;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OperationKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OrderByItem;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.PaginationSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.UpdateAssignment;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ValueExpr;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlRenderer;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtArrayAccessExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassLiteralExpression;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLambdaArgument;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtPrefixExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtThisExpression;
import org.jetbrains.kotlin.psi.ValueArgument;
import org.jetbrains.kotlin.psi.ValueArgumentName;
import org.jetbrains.uast.UCallExpression;
import org.jetbrains.uast.UExpression;
import org.jetbrains.uast.UastContextKt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * K1 & K2 compatible Kotlin caller-site SQL analyzer built on Kotlin PSI + UAST.
 * Supports MyBatis-Plus 2 & 3 {@code BaseMapper} CRUD calls, {@code KtQueryWrapper} /
 * {@code KtUpdateWrapper} / {@code LambdaQueryWrapper} / {@code EntityWrapper},
 * Service {@code ktQuery()} / {@code lambdaQuery()} chains, {@code Blog().apply { ... }},
 * named constructor properties, {@code mapOf(...)}, and custom Mapper calls with literal prefill.
 */
public final class KotlinCallerSqlSupportImpl implements KotlinCallerSqlSupport {

    private static final Pattern LIMIT_PATTERN = Pattern.compile("(?i)^\\s*limit\\s+(\\d+)\\s*$");

    private static final Set<String> SKIPPED_KT_CALL_NAMES = Set.of(
        "println", "print", "listOf", "mutableListOf", "setOf", "mutableSetOf", "arrayOf",
        "mapOf", "mutableMapOf", "hashMapOf", "linkedMapOf", "emptyList", "emptySet", "emptyMap",
        "let", "also", "apply", "run", "with", "takeIf", "takeUnless", "to",
        "equals", "hashCode", "toString", "isNullOrEmpty", "isNullOrBlank", "isEmpty", "isNotEmpty"
    );

    private static final Set<String> KT_LIST_FACTORIES = Set.of(
        "listOf", "mutableListOf", "setOf", "mutableSetOf", "arrayOf", "asList", "of", "singletonList"
    );

    private static final Set<String> KT_MAP_FACTORIES = Set.of(
        "mapOf", "mutableMapOf", "hashMapOf", "linkedMapOf", "singletonMap", "of"
    );

    private static final Map<String, CompareOp> COMPARE_METHODS = Map.ofEntries(
        Map.entry("eq", CompareOp.EQ),
        Map.entry("ne", CompareOp.NE),
        Map.entry("gt", CompareOp.GT),
        Map.entry("ge", CompareOp.GE),
        Map.entry("lt", CompareOp.LT),
        Map.entry("le", CompareOp.LE),
        Map.entry("like", CompareOp.LIKE),
        Map.entry("notLike", CompareOp.NOT_LIKE),
        Map.entry("likeLeft", CompareOp.LIKE_LEFT),
        Map.entry("likeRight", CompareOp.LIKE_RIGHT)
    );

    private static final Map<String, CompareOp> IF_PRESENT_COMPARE_METHODS = Map.ofEntries(
        Map.entry("eqIfPresent", CompareOp.EQ),
        Map.entry("neIfPresent", CompareOp.NE),
        Map.entry("gtIfPresent", CompareOp.GT),
        Map.entry("geIfPresent", CompareOp.GE),
        Map.entry("ltIfPresent", CompareOp.LT),
        Map.entry("leIfPresent", CompareOp.LE),
        Map.entry("likeIfPresent", CompareOp.LIKE),
        Map.entry("notLikeIfPresent", CompareOp.NOT_LIKE),
        Map.entry("likeLeftIfPresent", CompareOp.LIKE_LEFT),
        Map.entry("likeRightIfPresent", CompareOp.LIKE_RIGHT)
    );

    private static final Set<String> DS_SIMPLE_NAMES = Set.of("DS", "DataSource", "TargetDataSource");

    @Override
    public @Nullable CallerTarget inspectLeafIdentifier(@NotNull PsiElement leafIdentifier) {
        if (leafIdentifier.getFirstChild() != null) {
            return null;
        }
        PsiElement parent = leafIdentifier.getParent();
        if (!(parent instanceof KtNameReferenceExpression nameRef)) {
            return null;
        }
        PsiElement grand = nameRef.getParent();
        if (!(grand instanceof KtCallExpression ktCall) || ktCall.getCalleeExpression() != nameRef) {
            return null;
        }
        return classifyKotlinCall(ktCall);
    }

    @Override
    public @Nullable CallerTarget findEnclosingCallAtOffset(@NotNull PsiFile file, int hostOffset) {
        if (!(file instanceof KtFile ktFile) || !ktFile.isValid()) {
            return null;
        }
        int len = ktFile.getTextLength();
        if (len <= 0) {
            return null;
        }
        int clamped = Math.max(0, Math.min(hostOffset, len - 1));
        CallerTarget found = findEnclosingFromLeaf(ktFile.findElementAt(clamped));
        if (found == null && clamped > 0) {
            found = findEnclosingFromLeaf(ktFile.findElementAt(clamped - 1));
        }
        return found;
    }

    private @Nullable CallerTarget findEnclosingFromLeaf(@Nullable PsiElement start) {
        PsiElement cur = start;
        while (cur != null && !(cur instanceof KtNamedFunction) && !(cur instanceof KtClass) && !(cur instanceof KtFile)) {
            if (cur instanceof KtCallExpression ktCall) {
                CallerTarget target = classifyKotlinCall(ktCall);
                if (target != null) {
                    return target;
                }
            }
            cur = cur.getParent();
        }
        return null;
    }

    public @Nullable CallerTarget classifyKotlinCall(@Nullable KtCallExpression ktCall) {
        if (ktCall == null || !ktCall.isValid()) {
            return null;
        }
        Project project = ktCall.getProject();
        if (project.isDisposed() || DumbService.isDumb(project)) {
            return null;
        }
        KtExpression callee = ktCall.getCalleeExpression();
        if (!(callee instanceof KtNameReferenceExpression nameRef)) {
            return null;
        }
        String methodName = nameRef.getReferencedName();
        if (methodName.isBlank() || SKIPPED_KT_CALL_NAMES.contains(methodName)) {
            return null;
        }

        KtExpression receiverExpr = getReceiverExpression(ktCall);
        PsiType receiverType = resolveReceiverPsiType(ktCall, receiverExpr);

        // 1. ChainWrapper terminal call (.list(), .one(), .page(), .update(), .remove())
        if (receiverExpr != null && JavaWrapperPsiParser.CHAIN_TERMINAL_METHOD_NAMES.contains(methodName)) {
            if (EntityMetadataResolver.isChainWrapperType(receiverType) || looksLikeKtChainStarter(receiverExpr)) {
                return buildKtCallerTarget(project, ktCall, CallerCallKind.CHAIN_WRAPPER, methodName, null);
            }
        }

        // 2. Resolve receiver interface
        PsiClass receiverInterface = resolveKtReceiverMapperInterface(ktCall, receiverExpr, receiverType);
        if (receiverInterface == null) {
            return null;
        }

        UCallExpression uCall = toUCall(ktCall);
        PsiMethod resolved = uCall != null ? uCall.resolve() : null;

        // 3. Inherited MP2 / MP3 BaseMapper & BaseMapperX terminal call
        if (JavaWrapperPsiParser.TERMINAL_METHOD_NAMES.contains(methodName)
            && EntityMetadataResolver.isInheritorOfBaseMapper(receiverInterface)) {
            if (isOverriddenCustomMethod(project, resolved)) {
                return buildKtCallerTarget(project, ktCall, CallerCallKind.CUSTOM_MAPPER_METHOD, methodName, receiverInterface);
            }
            return buildKtCallerTarget(project, ktCall, CallerCallKind.MP_INHERITED, methodName, receiverInterface);
        }

        // 4. Custom Mapper method (Kotlin or Java Mapper interface)
        if (resolved != null && isRunnableCustomMapperMethod(resolved)) {
            return buildKtCallerTarget(project, ktCall, CallerCallKind.CUSTOM_MAPPER_METHOD, methodName, receiverInterface);
        }
        return null;
    }

    private static boolean isRunnableCustomMapperMethod(@NotNull PsiMethod resolved) {
        PsiElement nav = resolved.getNavigationElement();
        if (nav instanceof KtNamedFunction ktFn) {
            if (KotlinMapperMethodSqlSupportImpl.classifyKotlinFunction(ktFn) != null) {
                return true;
            }
        }
        return MapperMethodSqlExtractor.classifyJavaMethod(resolved, DefaultMethodParseMode.LENIENT) != null;
    }

    private static boolean isOverriddenCustomMethod(@NotNull Project project, @Nullable PsiMethod resolved) {
        if (resolved == null) {
            return false;
        }
        PsiClass declaring = resolved.getContainingClass();
        if (declaring == null || EntityMetadataResolver.isKnownBaseMapperClass(declaring)) {
            return false;
        }
        PsiElement nav = resolved.getNavigationElement();
        if (nav instanceof KtNamedFunction ktFn) {
            return KotlinMapperMethodSqlSupportImpl.classifyKotlinFunction(ktFn) != null;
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

    private static @Nullable PsiClass resolveKtReceiverMapperInterface(@NotNull KtCallExpression ktCall,
                                                                       @Nullable KtExpression receiverExpr,
                                                                       @Nullable PsiType receiverType) {
        if (receiverExpr != null && !(receiverExpr instanceof KtThisExpression)) {
            if (!(receiverType instanceof PsiClassType classType)) {
                return null;
            }
            PsiClass cls = classType.resolve();
            return CallerSqlExtractor.isCandidateMapperInterface(cls) ? cls : null;
        }
        KtClass enclosingKtCls = PsiTreeUtil.getParentOfType(ktCall, KtClass.class, true);
        if (enclosingKtCls != null && enclosingKtCls.isInterface()) {
            PsiClass psiCls = KotlinPsiUtils.toPsiClass(enclosingKtCls).orElse(null);
            return CallerSqlExtractor.isCandidateMapperInterface(psiCls) ? psiCls : null;
        }
        return null;
    }

    private static @NotNull CallerTarget buildKtCallerTarget(@NotNull Project project,
                                                             @NotNull KtCallExpression ktCall,
                                                             @NotNull CallerCallKind kind,
                                                             @NotNull String methodName,
                                                             @Nullable PsiClass receiverInterface) {
        PsiElement fullExpr = ktCall.getParent() instanceof KtQualifiedExpression qe && qe.getSelectorExpression() == ktCall
            ? qe
            : ktCall;
        int line = CallerSqlExtractor.computeLineNumber(project, fullExpr);
        String display = CallerSqlExtractor.buildDisplaySummary(
            fullExpr.getText(),
            receiverInterface != null ? receiverInterface.getName() : null,
            methodName
        );
        SmartPsiElementPointer<PsiElement> ptr = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(ktCall);
        return new CallerTarget(ptr, kind, methodName, display, line, true);
    }

    @Override
    public @Nullable MapperMethodSqlExtractor.ExtractedTarget extract(@NotNull Project project,
                                                                      @NotNull PsiElement ktCallElement) {
        if (!(ktCallElement instanceof KtCallExpression ktCall) || !ktCall.isValid()) {
            return null;
        }
        CallerTarget classified = classifyKotlinCall(ktCall);
        if (classified == null) {
            return null;
        }
        Set<String> callerDsHints = collectKtEnclosingDsAnnotations(ktCall);
        PsiFile callerFile = ktCall.getContainingFile();
        VirtualFile callerVf = callerFile != null ? callerFile.getVirtualFile() : null;
        String callerPath = callerVf != null ? callerVf.getPath() : (callerFile != null ? callerFile.getName() : "caller.kt");
        int line = classified.lineNumber();

        UCallExpression uCall = toUCall(ktCall);
        PsiMethod resolved = uCall != null ? uCall.resolve() : null;

        if (classified.kind() == CallerCallKind.CUSTOM_MAPPER_METHOD) {
            if (resolved == null) {
                return null;
            }
            MapperMethodSqlExtractor.ExtractedTarget base = null;
            PsiElement nav = resolved.getNavigationElement();
            if (nav instanceof KtNamedFunction ktMapperFn) {
                base = MapperMethodSqlExtractor.extractKotlin(project, ktMapperFn);
            }
            if (base == null) {
                base = MapperMethodSqlExtractor.extract(project, resolved);
            }
            if (base == null) {
                return null;
            }
            Map<String, String> callerDefaults = extractKotlinCallLiteralDefaults(ktCall, resolved);
            String scopedKey = callerDefaults.isEmpty()
                ? base.source().getStatementKey()
                : callerPath + ":" + (line + 1) + "#" + base.source().getStatementKey();
            SqlStatementSource enriched = base.source().withCallerContext(scopedKey, callerDefaults, callerDsHints);
            VirtualFile targetVf = base.virtualFile() != null ? base.virtualFile() : callerVf;
            return new MapperMethodSqlExtractor.ExtractedTarget(enriched, targetVf);
        }

        // MP_INHERITED or CHAIN_WRAPPER
        KtExpression receiverExpr = getReceiverExpression(ktCall);
        PsiType receiverType = resolveReceiverPsiType(ktCall, receiverExpr);
        EntityMetadataResolver.ResolvedMapperContext rx;
        if (receiverType != null) {
            rx = EntityMetadataResolver.resolveMapperAndEntityFromType(project, receiverType);
        } else {
            KtClass enclosingKtCls = PsiTreeUtil.getParentOfType(ktCall, KtClass.class, true);
            PsiClass enclosingPsi = KotlinPsiUtils.toPsiClass(enclosingKtCls).orElse(null);
            rx = EntityMetadataResolver.resolveMapperAndEntityFromEnclosingClass(project, enclosingPsi);
        }

        String stmtId = classified.kind() == CallerCallKind.CHAIN_WRAPPER
            ? buildKtChainStatementId(ktCall, classified.methodName())
            : classified.methodName();

        KtCallerAnalyzer analyzer = new KtCallerAnalyzer(project, rx.mapperClass(), rx.entityClass(), ktCall, stmtId);
        Optional<WrapperSqlIr> irOpt = analyzer.analyze();
        if (irOpt.isEmpty()) {
            return null;
        }
        WrapperSqlIr ir = irOpt.get();
        LogicDeleteMode initialMode = MybatisXDataSourceState.resolveDefaultMethodLogicDeleteModeSafe();
        SqlStatementSource rawSource = WrapperSqlRenderer.toStatementSource(
            ir, initialMode, SqlStatementSource.SourceKind.CALLER_MP
        );
        String callKey = callerPath + ":" + (line + 1) + "#" + ir.namespace() + "." + stmtId;
        SqlStatementSource enriched = rawSource.withCallerContext(callKey, null, callerDsHints);
        VirtualFile bestVf = CallerSqlExtractor.resolveBestContextVirtualFile(project, ir.namespace(), rx.mapperClass(), callerVf);
        return new MapperMethodSqlExtractor.ExtractedTarget(enriched, bestVf);
    }

    private static @NotNull String buildKtChainStatementId(@NotNull KtCallExpression ktCall,
                                                           @NotNull String terminalName) {
        KtExpression cur = getReceiverExpression(ktCall);
        while (cur != null) {
            KtCallExpression stepCall = extractSelectorCall(cur);
            if (stepCall != null) {
                String name = getCallName(stepCall);
                if (name != null && JavaWrapperPsiParser.CHAIN_STARTER_METHOD_NAMES.contains(name)) {
                    return name + "." + terminalName;
                }
            }
            cur = cur instanceof KtQualifiedExpression qe ? unwrapKtParens(qe.getReceiverExpression()) : null;
        }
        return terminalName;
    }

    private static @NotNull Map<String, String> extractKotlinCallLiteralDefaults(@NotNull KtCallExpression ktCall,
                                                                                 @NotNull PsiMethod resolved) {
        Map<String, String> defaults = new LinkedHashMap<>();
        List<? extends ValueArgument> args = ktCall.getValueArguments();
        PsiParameter[] params = resolved.getParameterList().getParameters();
        for (int i = 0; i < args.size(); i++) {
            ValueArgument arg = args.get(i);
            KtExpression argExpr = unwrapKtParens(arg.getArgumentExpression());
            String rawVal = evaluateKtStaticDefault(argExpr);
            if (rawVal == null) {
                continue;
            }
            ValueArgumentName argName = arg.getArgumentName();
            PsiParameter matchedParam = null;
            int paramIdx = i;
            if (argName != null) {
                String named = argName.getAsName().asString();
                for (int p = 0; p < params.length; p++) {
                    if (named.equals(params[p].getName())) {
                        matchedParam = params[p];
                        paramIdx = p;
                        break;
                    }
                }
                defaults.put(named, rawVal);
            } else if (i < params.length) {
                matchedParam = params[i];
            }
            if (matchedParam != null) {
                for (PsiAnnotation ann : matchedParam.getAnnotations()) {
                    if (Annotation.PARAM.getQualifiedName().equals(ann.getQualifiedName())) {
                        String pVal = EntityMetadataResolver.readStringAttribute(ann, "value");
                        if (pVal != null && !pVal.isBlank()) {
                            defaults.put(pVal.trim(), rawVal);
                        }
                    }
                }
                String pName = matchedParam.getName();
                if (!pName.isBlank()) {
                    defaults.putIfAbsent(pName, rawVal);
                }
                defaults.putIfAbsent("param" + (paramIdx + 1), rawVal);
                defaults.putIfAbsent("arg" + paramIdx, rawVal);
                if (params.length == 1) {
                    defaults.putIfAbsent("value", rawVal);
                }
            }
        }
        return defaults;
    }

    private static @Nullable String evaluateKtStaticDefault(@Nullable KtExpression expr) {
        if (expr == null) {
            return null;
        }
        if (expr instanceof KtConstantExpression constExpr) {
            String text = constExpr.getText().trim();
            if ("null".equals(text)) {
                return null;
            }
            if ((text.endsWith("L") || text.endsWith("l")) && text.length() > 1) {
                text = text.substring(0, text.length() - 1);
            }
            return text.replace("_", "");
        }
        if (expr instanceof KtPrefixExpression prefix && prefix.getOperationToken() == KtTokens.MINUS) {
            String inner = evaluateKtStaticDefault(unwrapKtParens(prefix.getBaseExpression()));
            return inner != null ? "-" + inner : null;
        }
        if (expr instanceof KtStringTemplateExpression strExpr) {
            return readPlainKtString(strExpr);
        }
        if (expr instanceof KtCallExpression call) {
            String name = getCallName(call);
            if (name != null && KT_LIST_FACTORIES.contains(name)) {
                List<String> items = new ArrayList<>();
                for (ValueArgument va : call.getValueArguments()) {
                    String item = evaluateKtStaticDefault(unwrapKtParens(va.getArgumentExpression()));
                    if (item == null) {
                        return null;
                    }
                    items.add(item);
                }
                return String.join(", ", items);
            }
        }
        UExpression uExpr = UastContextKt.toUElement(expr, UExpression.class);
        if (uExpr != null) {
            Object evaluated = uExpr.evaluate();
            if (evaluated instanceof String || evaluated instanceof Number || evaluated instanceof Boolean) {
                return String.valueOf(evaluated);
            }
        }
        return null;
    }

    private static @NotNull Set<String> collectKtEnclosingDsAnnotations(@NotNull PsiElement ktCall) {
        Set<String> hints = new LinkedHashSet<>();
        KtNamedFunction fn = PsiTreeUtil.getParentOfType(ktCall, KtNamedFunction.class, true);
        if (fn != null) {
            extractKtDsEntries(fn.getAnnotationEntries(), hints);
        }
        KtClass cls = PsiTreeUtil.getParentOfType(ktCall, KtClass.class, true);
        while (cls != null) {
            extractKtDsEntries(cls.getAnnotationEntries(), hints);
            cls = PsiTreeUtil.getParentOfType(cls, KtClass.class, true);
        }
        return hints;
    }

    private static void extractKtDsEntries(@NotNull List<KtAnnotationEntry> entries, @NotNull Set<String> out) {
        for (KtAnnotationEntry entry : entries) {
            String shortName = entry.getShortName() != null ? entry.getShortName().asString() : null;
            if (shortName == null || !DS_SIMPLE_NAMES.contains(shortName)) {
                continue;
            }
            for (ValueArgument arg : entry.getValueArguments()) {
                String val = evaluateKtStaticDefault(unwrapKtParens(arg.getArgumentExpression()));
                if (val != null && !val.isBlank()) {
                    out.add(val.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
    }

    private static @Nullable UCallExpression toUCall(@NotNull KtCallExpression ktCall) {
        UCallExpression uCall = UastContextKt.toUElement(ktCall, UCallExpression.class);
        if (uCall != null) {
            return uCall;
        }
        if (ktCall.getParent() instanceof KtQualifiedExpression qe && qe.getSelectorExpression() == ktCall) {
            return UastContextKt.toUElement(qe, UCallExpression.class);
        }
        return null;
    }

    private static @Nullable KtExpression getReceiverExpression(@NotNull KtCallExpression ktCall) {
        if (ktCall.getParent() instanceof KtQualifiedExpression qe && qe.getSelectorExpression() == ktCall) {
            return unwrapKtParens(qe.getReceiverExpression());
        }
        return null;
    }

    private static @Nullable PsiType resolveReceiverPsiType(@NotNull KtCallExpression ktCall,
                                                            @Nullable KtExpression receiverExpr) {
        if (receiverExpr != null) {
            UExpression uRecv = UastContextKt.toUElement(receiverExpr, UExpression.class);
            if (uRecv != null && uRecv.getExpressionType() != null) {
                return uRecv.getExpressionType();
            }
        }
        UCallExpression uCall = toUCall(ktCall);
        return uCall != null ? uCall.getReceiverType() : null;
    }

    private static @Nullable PsiType resolveKtExprPsiType(@Nullable KtExpression expr) {
        if (expr == null) {
            return null;
        }
        UExpression uExpr = UastContextKt.toUElement(expr, UExpression.class);
        return uExpr != null ? uExpr.getExpressionType() : null;
    }

    private static @Nullable String getCallName(@NotNull KtCallExpression call) {
        KtExpression callee = call.getCalleeExpression();
        return callee instanceof KtNameReferenceExpression ref ? ref.getReferencedName() : null;
    }

    private static @Nullable KtCallExpression extractSelectorCall(@Nullable KtExpression expr) {
        KtExpression unwrapped = unwrapKtParens(expr);
        if (unwrapped instanceof KtCallExpression c) {
            return c;
        }
        if (unwrapped instanceof KtQualifiedExpression qe && qe.getSelectorExpression() instanceof KtCallExpression c) {
            return c;
        }
        return null;
    }

    private static boolean looksLikeKtChainStarter(@NotNull KtExpression expr) {
        KtExpression cur = unwrapKtParens(expr);
        while (cur instanceof KtQualifiedExpression qe) {
            if (qe.getSelectorExpression() instanceof KtCallExpression c) {
                String name = getCallName(c);
                if (name != null && JavaWrapperPsiParser.CHAIN_STARTER_METHOD_NAMES.contains(name)) {
                    return true;
                }
            }
            cur = unwrapKtParens(qe.getReceiverExpression());
        }
        if (cur instanceof KtCallExpression c) {
            String name = getCallName(c);
            return name != null && JavaWrapperPsiParser.CHAIN_STARTER_METHOD_NAMES.contains(name);
        }
        return false;
    }

    private static @Nullable KtExpression unwrapKtParens(@Nullable KtExpression expr) {
        KtExpression cur = expr;
        while (cur instanceof KtParenthesizedExpression p) {
            cur = p.getExpression();
        }
        return cur;
    }

    private static @Nullable String readPlainKtString(@NotNull KtStringTemplateExpression strExpr) {
        StringBuilder sb = new StringBuilder();
        for (KtStringTemplateEntry entry : strExpr.getEntries()) {
            if (entry instanceof KtStringTemplateEntryWithExpression) {
                return null;
            }
            sb.append(entry.getText());
        }
        return sb.toString();
    }

    // =========================================================================
    // Scoped Kotlin Caller Method Body & Wrapper / Entity / Map / Page Analyzer
    // =========================================================================

    private static final class KtCallerAnalyzer {

        private static final class WrapperState {
            final List<ConditionNode> currentAndGroup = new ArrayList<>();
            final List<List<ConditionNode>> orGroups = new ArrayList<>();
            final List<String> explicitSelectColumns = new ArrayList<>();
            final List<UpdateAssignment> insertAssignments = new ArrayList<>();
            final List<UpdateAssignment> updateAssignments = new ArrayList<>();
            final List<String> groupByColumns = new ArrayList<>();
            final List<OrderByItem> orderByItems = new ArrayList<>();
            @Nullable PsiClass explicitEntityClass;
            @Nullable String havingSql;
            @Nullable Integer limit;
            @Nullable PaginationSpec pagination;
            @Nullable String rawLastSql;
            boolean hasFlatOr;

            void recordFlatOr() {
                hasFlatOr = true;
                if (!currentAndGroup.isEmpty()) {
                    orGroups.add(new ArrayList<>(currentAndGroup));
                    currentAndGroup.clear();
                }
            }

            List<ConditionNode> buildConditions() {
                if (!hasFlatOr) {
                    return new ArrayList<>(currentAndGroup);
                }
                List<List<ConditionNode>> all = new ArrayList<>(orGroups);
                if (!currentAndGroup.isEmpty()) {
                    all.add(new ArrayList<>(currentAndGroup));
                }
                List<ConditionNode> orChildren = new ArrayList<>();
                for (List<ConditionNode> g : all) {
                    if (g.isEmpty()) {
                        continue;
                    }
                    orChildren.add(g.size() == 1 ? g.get(0) : new ConditionNode.LogicalGroup(Combinator.AND, List.copyOf(g), DynamicGuard.ALWAYS));
                }
                if (orChildren.isEmpty()) {
                    return List.of();
                }
                return orChildren.size() == 1
                    ? orChildren
                    : List.of(new ConditionNode.LogicalGroup(Combinator.OR, List.copyOf(orChildren), DynamicGuard.ALWAYS));
            }

            void mergeFrom(@NotNull WrapperState other) {
                if (this.explicitEntityClass == null && other.explicitEntityClass != null) {
                    this.explicitEntityClass = other.explicitEntityClass;
                }
                this.currentAndGroup.addAll(other.buildConditions());
                this.explicitSelectColumns.addAll(other.explicitSelectColumns);
                this.insertAssignments.addAll(other.insertAssignments);
                this.updateAssignments.addAll(other.updateAssignments);
                this.groupByColumns.addAll(other.groupByColumns);
                this.orderByItems.addAll(other.orderByItems);
                if (this.havingSql == null) {
                    this.havingSql = other.havingSql;
                }
                if (this.limit == null) {
                    this.limit = other.limit;
                }
                if (this.pagination == null) {
                    this.pagination = other.pagination;
                }
                if (this.rawLastSql == null) {
                    this.rawLastSql = other.rawLastSql;
                }
            }
        }

        private static final class EntityVarState {
            final List<UpdateAssignment> assignments = new ArrayList<>();
            @Nullable PsiClass entityClass;
        }

        private static final class MapVarState {
            record EntrySpec(@NotNull String col, @NotNull ValueExpr val, @NotNull DynamicGuard guard) {
            }

            final List<EntrySpec> entries = new ArrayList<>();
        }

        private static final class PageVarState {
            @Nullable KtExpression currentOrOffset;
            @Nullable KtExpression sizeOrLimit;
            boolean isRowBounds;
        }

        private final Project project;
        private @Nullable PsiClass mapperClass;
        private @Nullable PsiClass detectedEntityClass;
        private @Nullable EntityMetadata cachedEntityMeta;
        private final KtCallExpression targetCall;
        private final String statementId;
        private final Map<String, PsiType> paramsByName = new LinkedHashMap<>();
        private final Map<String, WrapperState> wrapperVars = new HashMap<>();
        private final Map<String, EntityVarState> entityVars = new HashMap<>();
        private final Map<String, MapVarState> mapVars = new HashMap<>();
        private final Map<String, PageVarState> pageVars = new HashMap<>();
        private final Map<String, KtExpression> simpleLocalVars = new HashMap<>();
        private final Map<String, SqlVariableType> javaTypeHints = new LinkedHashMap<>();
        private final Map<String, SqlVariableType> collectionElementHints = new LinkedHashMap<>();
        private final Map<String, String> javaTypeDisplayNames = new LinkedHashMap<>();
        private final List<String> warnings = new ArrayList<>();
        private final Set<String> syntheticVarNames = new HashSet<>();
        private boolean hasUnsupportedLogic;
        private @Nullable String activeApplyReceiverVar;

        KtCallerAnalyzer(@NotNull Project project,
                         @Nullable PsiClass mapperClass,
                         @Nullable PsiClass explicitEntityClass,
                         @NotNull KtCallExpression targetCall,
                         @NotNull String statementId) {
            this.project = project;
            this.mapperClass = mapperClass;
            this.detectedEntityClass = explicitEntityClass;
            this.targetCall = targetCall;
            this.statementId = statementId;

            KtNamedFunction enclosingFn = PsiTreeUtil.getParentOfType(targetCall, KtNamedFunction.class, true);
            if (enclosingFn != null) {
                Optional<PsiMethod> lightMethod = KotlinPsiUtils.toPsiMethod(enclosingFn);
                if (lightMethod.isPresent()) {
                    for (PsiParameter p : lightMethod.get().getParameterList().getParameters()) {
                        paramsByName.put(p.getName(), p.getType());
                    }
                } else {
                    for (KtParameter kp : enclosingFn.getValueParameters()) {
                        if (kp.getName() != null) {
                            paramsByName.put(kp.getName(), null);
                        }
                    }
                }
            }
        }

        private EntityMetadata entityMeta() {
            if (cachedEntityMeta == null || (detectedEntityClass != null && cachedEntityMeta.entityClass() == null)) {
                cachedEntityMeta = EntityMetadataResolver.resolve(project, mapperClass, detectedEntityClass);
            }
            return cachedEntityMeta;
        }

        private void noteEntityClass(@Nullable PsiClass cls) {
            if (cls != null && this.detectedEntityClass == null) {
                this.detectedEntityClass = cls;
                this.cachedEntityMeta = null;
            }
        }

        private void noteMapperClass(@Nullable PsiClass cls) {
            if (cls != null && (this.mapperClass == null || EntityMetadataResolver.isKnownBaseMapperClass(this.mapperClass))) {
                this.mapperClass = cls;
            }
        }

        Optional<WrapperSqlIr> analyze() {
            KtNamedFunction enclosingFn = PsiTreeUtil.getParentOfType(targetCall, KtNamedFunction.class, true);
            if (enclosingFn != null && enclosingFn.getBodyBlockExpression() != null) {
                scanBlockUpToTarget(enclosingFn.getBodyBlockExpression(), DynamicGuard.ALWAYS);
            }

            String methodName = getCallName(targetCall);
            if (methodName == null) {
                return Optional.empty();
            }
            WrapperState ws = new WrapperState();
            OperationKind op = evaluateTerminalCall(methodName, ws);
            if (op == null) {
                return Optional.empty();
            }

            noteEntityClass(ws.explicitEntityClass);
            EntityMetadata meta = entityMeta();
            PsiFile file = targetCall.getContainingFile();
            VirtualFile vf = file != null ? file.getVirtualFile() : null;
            LogicDeleteConfig logicDelete = LogicDeleteResolver.resolve(project, meta, vf);

            String namespace = "";
            if (mapperClass != null) {
                namespace = mapperClass.getQualifiedName() != null
                    ? mapperClass.getQualifiedName()
                    : (mapperClass.getName() != null ? mapperClass.getName() : "");
            } else if (meta.entityClass() != null && meta.entityClass().getName() != null) {
                namespace = meta.entityClass().getName();
            }
            String filePath = vf != null ? vf.getPath() : (file != null ? file.getName() : null);

            return Optional.of(new WrapperSqlIr(
                namespace,
                statementId,
                filePath,
                op,
                meta.tableName(),
                meta.columns(),
                ws.explicitSelectColumns,
                false,
                ws.insertAssignments,
                ws.updateAssignments,
                ws.buildConditions(),
                ws.groupByColumns,
                ws.havingSql,
                ws.orderByItems,
                ws.limit,
                ws.pagination,
                ws.rawLastSql,
                logicDelete,
                javaTypeHints,
                collectionElementHints,
                javaTypeDisplayNames,
                warnings,
                hasUnsupportedLogic
            ));
        }

        private void scanBlockUpToTarget(@NotNull KtBlockExpression block, @NotNull DynamicGuard activeGuard) {
            int targetStart = targetCall.getTextRange().getStartOffset();
            for (KtExpression stmt : block.getStatements()) {
                int start = stmt.getTextRange().getStartOffset();
                int end = stmt.getTextRange().getEndOffset();
                if (end <= targetStart) {
                    analyzeKtStatement(stmt, activeGuard);
                } else if (PsiTreeUtil.isAncestor(stmt, targetCall, false)) {
                    if (stmt instanceof KtIfExpression ifExpr) {
                        if (ifExpr.getThen() instanceof KtBlockExpression thenB && PsiTreeUtil.isAncestor(thenB, targetCall, false)) {
                            scanBlockUpToTarget(thenB, activeGuard);
                        } else if (ifExpr.getElse() instanceof KtBlockExpression elseB && PsiTreeUtil.isAncestor(elseB, targetCall, false)) {
                            scanBlockUpToTarget(elseB, activeGuard);
                        }
                    } else if (stmt instanceof KtBlockExpression nested) {
                        scanBlockUpToTarget(nested, activeGuard);
                    }
                    break;
                } else if (start > targetStart) {
                    break;
                }
            }
        }

        private void analyzeKtStatement(@Nullable KtExpression rawStmt, @NotNull DynamicGuard activeGuard) {
            KtExpression stmt = unwrapKtParens(rawStmt);
            if (stmt == null) {
                return;
            }
            if (stmt instanceof KtBlockExpression block) {
                for (KtExpression child : block.getStatements()) {
                    analyzeKtStatement(child, activeGuard);
                }
                return;
            }
            if (stmt instanceof KtProperty prop) {
                String varName = prop.getName();
                KtExpression init = unwrapKtParens(prop.getInitializer());
                if (varName == null || init == null) {
                    return;
                }
                PsiType initType = resolveKtExprPsiType(init);
                if (isKtWrapperTypeOrExpr(init, initType)) {
                    WrapperState st = new WrapperState();
                    extractGenericEntity(initType).ifPresent(cls -> {
                        st.explicitEntityClass = cls;
                        noteEntityClass(cls);
                    });
                    parseKtWrapperExpr(init, st, activeGuard);
                    wrapperVars.put(varName, st);
                    return;
                }
                MapVarState ms = tryParseKtMapInit(init, activeGuard);
                if (ms != null) {
                    mapVars.put(varName, ms);
                    return;
                }
                PageVarState ps = tryParseKtPageInit(init, initType);
                if (ps != null) {
                    pageVars.put(varName, ps);
                    return;
                }
                EntityVarState es = tryParseKtEntityInit(init, initType, activeGuard);
                if (es != null) {
                    entityVars.put(varName, es);
                    return;
                }
                simpleLocalVars.put(varName, init);
                return;
            }
            if (stmt instanceof KtIfExpression ifExpr) {
                KtExpression cond = unwrapKtParens(ifExpr.getCondition());
                DynamicGuard condGuard = cond != null ? parseKtConditionGuard(cond, false) : DynamicGuard.ALWAYS;
                analyzeKtStatement(ifExpr.getThen(), DynamicGuard.And.combine(activeGuard, condGuard));
                if (ifExpr.getElse() != null) {
                    DynamicGuard elseGuard = cond != null ? parseKtConditionGuard(cond, true) : DynamicGuard.ALWAYS;
                    analyzeKtStatement(ifExpr.getElse(), DynamicGuard.And.combine(activeGuard, elseGuard));
                }
                return;
            }
            if (stmt instanceof KtBinaryExpression bin && bin.getOperationToken() == KtTokens.EQ) {
                KtExpression left = unwrapKtParens(bin.getLeft());
                KtExpression right = unwrapKtParens(bin.getRight());
                if (right == null) {
                    return;
                }
                // Property assignment: blog.title = "a" or inside apply { title = "a" }
                if (left instanceof KtDotQualifiedExpression dot && dot.getReceiverExpression() instanceof KtNameReferenceExpression recvRef) {
                    String varName = recvRef.getReferencedName();
                    if (entityVars.containsKey(varName) && dot.getSelectorExpression() instanceof KtNameReferenceExpression propRef) {
                        addEntityPropAssignment(entityVars.get(varName), propRef.getReferencedName(), right, activeGuard);
                        return;
                    }
                } else if (left instanceof KtNameReferenceExpression bareRef && activeApplyReceiverVar != null
                    && entityVars.containsKey(activeApplyReceiverVar)) {
                    addEntityPropAssignment(entityVars.get(activeApplyReceiverVar), bareRef.getReferencedName(), right, activeGuard);
                    return;
                } else if (left instanceof KtArrayAccessExpression arrAccess
                    && arrAccess.getArrayExpression() instanceof KtNameReferenceExpression mapRef
                    && mapVars.containsKey(mapRef.getReferencedName())
                    && arrAccess.getIndexExpressions().size() == 1) {
                    addKtMapEntry(mapVars.get(mapRef.getReferencedName()), arrAccess.getIndexExpressions().get(0), right, activeGuard);
                    return;
                }
            }
            // Method call mutation: w.eq(...) / blog.setTitle(...) / map.put(...) / w.apply { ... }
            String rootVar = findKtRootVarName(stmt);
            if (rootVar == null && activeApplyReceiverVar != null) {
                rootVar = activeApplyReceiverVar;
            }
            if (rootVar != null) {
                if (wrapperVars.containsKey(rootVar)) {
                    parseKtWrapperExpr(stmt, wrapperVars.get(rootVar), activeGuard);
                } else if (entityVars.containsKey(rootVar)) {
                    parseKtEntityChain(stmt, entityVars.get(rootVar), rootVar, activeGuard);
                } else if (mapVars.containsKey(rootVar)) {
                    parseKtMapMutation(stmt, mapVars.get(rootVar), activeGuard);
                }
            }
        }

        private @Nullable OperationKind evaluateTerminalCall(@NotNull String name, @NotNull WrapperState ws) {
            KtExpression recv = getReceiverExpression(targetCall);
            PsiType recvType = resolveReceiverPsiType(targetCall, recv);
            List<? extends ValueArgument> vArgs = targetCall.getValueArguments();

            // 1. ChainWrapper terminal call
            if (recv != null && JavaWrapperPsiParser.CHAIN_TERMINAL_METHOD_NAMES.contains(name)
                && (EntityMetadataResolver.isChainWrapperType(recvType) || looksLikeKtChainStarter(recv))) {
                parseKtWrapperExpr(recv, ws, DynamicGuard.ALWAYS);
                return switch (name) {
                    case "list" -> OperationKind.SELECT_LIST;
                    case "one", "oneOpt" -> OperationKind.SELECT_ONE;
                    case "count" -> OperationKind.SELECT_COUNT;
                    case "exists" -> OperationKind.SELECT_EXISTS;
                    case "page" -> {
                        if (!vArgs.isEmpty() && vArgs.get(0).getArgumentExpression() != null) {
                            ws.pagination = resolveKtPagination(vArgs.get(0).getArgumentExpression());
                        }
                        yield OperationKind.SELECT_PAGE;
                    }
                    case "update" -> {
                        if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                            extractKtEntityAssignments(vArgs.get(0).getArgumentExpression(), ws.updateAssignments, true, false);
                        }
                        yield OperationKind.UPDATE;
                    }
                    case "remove" -> OperationKind.DELETE;
                    default -> null;
                };
            }

            // 2. Direct BaseMapper / BaseMapperX terminal call
            return switch (name) {
                case "insert", "insertOrUpdate" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        extractKtEntityAssignments(vArgs.get(0).getArgumentExpression(), ws.insertAssignments, false, false);
                        yield OperationKind.INSERT;
                    }
                    yield null;
                }
                case "insertAllColumn" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        extractKtEntityAssignments(vArgs.get(0).getArgumentExpression(), ws.insertAssignments, false, true);
                        yield OperationKind.INSERT;
                    }
                    yield null;
                }
                case "selectById" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        ws.currentAndGroup.add(new ConditionNode.Comparison(
                            resolvePkCol(), CompareOp.EQ, resolveKtValue(vArgs.get(0).getArgumentExpression(), "id"), DynamicGuard.ALWAYS
                        ));
                        yield OperationKind.SELECT_ONE;
                    }
                    yield null;
                }
                case "selectBatchIds", "selectByIds" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        ValueExpr val = resolveKtValue(vArgs.get(0).getArgumentExpression(), "ids");
                        if (val instanceof ValueExpr.Variable v) {
                            javaTypeHints.put(v.name(), SqlVariableType.COLLECTION);
                        }
                        ws.currentAndGroup.add(new ConditionNode.In(resolvePkCol(), false, val, DynamicGuard.ALWAYS));
                        yield OperationKind.SELECT_LIST;
                    }
                    yield null;
                }
                case "selectByMap" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        applyKtMapConditions(vArgs.get(0).getArgumentExpression(), ws);
                        yield OperationKind.SELECT_LIST;
                    }
                    yield null;
                }
                case "selectList", "selectMaps", "selectObjs" -> {
                    if (vArgs.isEmpty()) {
                        yield OperationKind.SELECT_LIST;
                    }
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        resolveKtWrapperArg(vArgs.get(0).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        yield OperationKind.SELECT_LIST;
                    }
                    yield null;
                }
                case "selectOne" -> {
                    if (!vArgs.isEmpty() && vArgs.get(0).getArgumentExpression() != null) {
                        KtExpression a0 = unwrapKtParens(vArgs.get(0).getArgumentExpression());
                        PsiType a0Type = resolveKtExprPsiType(a0);
                        if (vArgs.size() == 1 && a0 != null && !"null".equals(a0.getText()) && !isKtWrapperTypeOrExpr(a0, a0Type)) {
                            applyKtEntityWhere(a0, ws);
                        } else if (a0 != null) {
                            resolveKtWrapperArg(a0, ws, DynamicGuard.ALWAYS);
                        }
                        yield OperationKind.SELECT_ONE;
                    }
                    yield null;
                }
                case "selectFirstOne" -> {
                    if (!vArgs.isEmpty() && vArgs.get(0).getArgumentExpression() != null) {
                        resolveKtWrapperArg(vArgs.get(0).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        yield OperationKind.SELECT_FIRST_ONE;
                    }
                    yield null;
                }
                case "selectCount" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        resolveKtWrapperArg(vArgs.get(0).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                    }
                    yield OperationKind.SELECT_COUNT;
                }
                case "exists" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        resolveKtWrapperArg(vArgs.get(0).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        yield OperationKind.SELECT_EXISTS;
                    }
                    yield null;
                }
                case "selectPage", "selectMapsPage" -> {
                    if (vArgs.size() >= 2) {
                        if (vArgs.get(0).getArgumentExpression() != null) {
                            ws.pagination = resolveKtPagination(vArgs.get(0).getArgumentExpression());
                        }
                        KtExpression wArg = vArgs.get(vArgs.size() - 1).getArgumentExpression();
                        if (wArg != null) {
                            resolveKtWrapperArg(wArg, ws, DynamicGuard.ALWAYS);
                        }
                        yield OperationKind.SELECT_PAGE;
                    }
                    yield null;
                }
                case "deleteById" -> {
                    if (!vArgs.isEmpty() && vArgs.get(0).getArgumentExpression() != null) {
                        ws.currentAndGroup.add(new ConditionNode.Comparison(
                            resolvePkCol(), CompareOp.EQ, resolveKtPkOrEntityId(vArgs.get(0).getArgumentExpression()), DynamicGuard.ALWAYS
                        ));
                        yield OperationKind.DELETE;
                    }
                    yield null;
                }
                case "deleteBatchIds", "deleteByIds" -> {
                    if (!vArgs.isEmpty() && vArgs.get(0).getArgumentExpression() != null) {
                        ValueExpr val = resolveKtValue(vArgs.get(0).getArgumentExpression(), "ids");
                        if (val instanceof ValueExpr.Variable v) {
                            javaTypeHints.put(v.name(), SqlVariableType.COLLECTION);
                        }
                        ws.currentAndGroup.add(new ConditionNode.In(resolvePkCol(), false, val, DynamicGuard.ALWAYS));
                        yield OperationKind.DELETE;
                    }
                    yield null;
                }
                case "deleteByMap" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        applyKtMapConditions(vArgs.get(0).getArgumentExpression(), ws);
                        yield OperationKind.DELETE;
                    }
                    yield null;
                }
                case "delete" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        resolveKtWrapperArg(vArgs.get(0).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        yield OperationKind.DELETE;
                    }
                    yield null;
                }
                case "updateById", "updateAllColumnById" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        boolean allCols = "updateAllColumnById".equals(name);
                        KtExpression ent = vArgs.get(0).getArgumentExpression();
                        extractKtEntityAssignments(ent, ws.updateAssignments, true, allCols);
                        ws.currentAndGroup.add(new ConditionNode.Comparison(
                            resolvePkCol(), CompareOp.EQ, resolveKtEntityPkValue(ent), DynamicGuard.ALWAYS
                        ));
                        yield OperationKind.UPDATE;
                    }
                    yield null;
                }
                case "update" -> {
                    if (vArgs.size() == 1 && vArgs.get(0).getArgumentExpression() != null) {
                        resolveKtWrapperArg(vArgs.get(0).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        yield OperationKind.UPDATE;
                    }
                    if (vArgs.size() == 2) {
                        if (vArgs.get(0).getArgumentExpression() != null) {
                            extractKtEntityAssignments(vArgs.get(0).getArgumentExpression(), ws.updateAssignments, true, false);
                        }
                        if (vArgs.get(1).getArgumentExpression() != null) {
                            resolveKtWrapperArg(vArgs.get(1).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        }
                        yield OperationKind.UPDATE;
                    }
                    yield null;
                }
                case "updateForSet" -> {
                    if (vArgs.size() == 2 && vArgs.get(0).getArgumentExpression() != null && vArgs.get(1).getArgumentExpression() != null) {
                        String setSql = evaluateKtStaticDefault(unwrapKtParens(vArgs.get(0).getArgumentExpression()));
                        if (setSql != null && !setSql.isBlank()) {
                            ws.updateAssignments.add(new UpdateAssignment("", null, setSql.trim(), DynamicGuard.ALWAYS));
                        }
                        resolveKtWrapperArg(vArgs.get(1).getArgumentExpression(), ws, DynamicGuard.ALWAYS);
                        yield OperationKind.UPDATE;
                    }
                    yield null;
                }
                default -> null;
            };
        }

        private void resolveKtWrapperArg(@NotNull KtExpression rawArg,
                                         @NotNull WrapperState target,
                                         @NotNull DynamicGuard activeGuard) {
            KtExpression arg = unwrapKtParens(rawArg);
            if (arg == null || "null".equals(arg.getText())) {
                return;
            }
            if (arg instanceof KtNameReferenceExpression ref) {
                String name = ref.getReferencedName();
                if (wrapperVars.containsKey(name)) {
                    target.mergeFrom(wrapperVars.get(name));
                    return;
                }
            }
            parseKtWrapperExpr(arg, target, activeGuard);
        }

        private void parseKtWrapperExpr(@NotNull KtExpression rawExpr,
                                        @NotNull WrapperState state,
                                        @NotNull DynamicGuard activeGuard) {
            KtExpression expr = unwrapKtParens(rawExpr);
            if (expr == null) {
                return;
            }
            if (expr instanceof KtNameReferenceExpression ref && wrapperVars.containsKey(ref.getReferencedName())) {
                WrapperState tracked = wrapperVars.get(ref.getReferencedName());
                if (tracked != state) {
                    state.mergeFrom(tracked);
                }
                return;
            }
            List<KtCallExpression> chain = collectKtCallChain(expr);
            if (chain.isEmpty()) {
                return;
            }
            KtCallExpression first = chain.get(0);
            String firstName = getCallName(first);
            KtExpression rootRecv = getReceiverExpression(first);
            if (rootRecv instanceof KtNameReferenceExpression rootRef && wrapperVars.containsKey(rootRef.getReferencedName())) {
                WrapperState tracked = wrapperVars.get(rootRef.getReferencedName());
                if (tracked != state) {
                    state.mergeFrom(tracked);
                }
            }
            int startIdx = 0;
            if (firstName != null && (firstName.contains("Wrapper")
                || JavaWrapperPsiParser.CHAIN_STARTER_METHOD_NAMES.contains(firstName)
                || "create".equals(firstName) || "wrapper".equals(firstName))) {
                PsiType firstType = resolveKtExprPsiType(first);
                extractGenericEntity(firstType).ifPresent(cls -> {
                    state.explicitEntityClass = cls;
                    noteEntityClass(cls);
                });
                if (rootRecv != null) {
                    EntityMetadataResolver.ResolvedMapperContext rx =
                        EntityMetadataResolver.resolveMapperAndEntityFromType(project, resolveKtExprPsiType(rootRecv));
                    noteMapperClass(rx.mapperClass());
                    noteEntityClass(rx.entityClass());
                } else {
                    KtClass encCls = PsiTreeUtil.getParentOfType(first, KtClass.class, true);
                    PsiClass encPsi = KotlinPsiUtils.toPsiClass(encCls).orElse(null);
                    EntityMetadataResolver.ResolvedMapperContext rx =
                        EntityMetadataResolver.resolveMapperAndEntityFromEnclosingClass(project, encPsi);
                    noteMapperClass(rx.mapperClass());
                    noteEntityClass(rx.entityClass());
                }
                List<? extends ValueArgument> ctorArgs = first.getValueArguments();
                if (ctorArgs.size() == 1 && ctorArgs.get(0).getArgumentExpression() != null) {
                    KtExpression cArg = unwrapKtParens(ctorArgs.get(0).getArgumentExpression());
                    PsiClass classLit = resolveKtClassLiteral(cArg);
                    if (classLit != null) {
                        state.explicitEntityClass = classLit;
                        noteEntityClass(classLit);
                    } else if (cArg != null && !"null".equals(cArg.getText())) {
                        PsiType cType = resolveKtExprPsiType(cArg);
                        EntityMetadataResolver.ResolvedMapperContext argRx =
                            EntityMetadataResolver.resolveMapperAndEntityFromType(project, cType);
                        if (argRx.mapperClass() != null) {
                            noteMapperClass(argRx.mapperClass());
                            noteEntityClass(argRx.entityClass());
                        } else {
                            applyKtEntityWhere(cArg, state);
                        }
                    }
                }
                startIdx = 1;
            }

            for (int i = startIdx; i < chain.size(); i++) {
                parseKtWrapperStep(chain.get(i), state, activeGuard);
            }
        }

        private void parseKtWrapperStep(@NotNull KtCallExpression step,
                                        @NotNull WrapperState state,
                                        @NotNull DynamicGuard activeGuard) {
            String name = getCallName(step);
            if (name == null) {
                return;
            }
            if ("apply".equals(name) || "also".equals(name)) {
                KtLambdaExpression lambda = extractTrailingOrArgLambda(step);
                if (lambda != null && lambda.getBodyExpression() != null) {
                    String tmpVar = "__kt_wrapper_apply__";
                    WrapperState prev = wrapperVars.put(tmpVar, state);
                    String prevRecv = activeApplyReceiverVar;
                    activeApplyReceiverVar = tmpVar;
                    try {
                        for (KtExpression st : lambda.getBodyExpression().getStatements()) {
                            analyzeKtStatement(st, activeGuard);
                        }
                    } finally {
                        activeApplyReceiverVar = prevRecv;
                        if (prev != null) {
                            wrapperVars.put(tmpVar, prev);
                        } else {
                            wrapperVars.remove(tmpVar);
                        }
                    }
                }
                return;
            }

            List<KtExpression> args = extractArgExpressions(step);
            CompareOp stdOp = COMPARE_METHODS.get(name);
            if (stdOp != null) {
                handleKtCompare(stdOp, args, false, state, activeGuard);
                return;
            }
            CompareOp ifPresOp = IF_PRESENT_COMPARE_METHODS.get(name);
            if (ifPresOp != null) {
                handleKtCompare(ifPresOp, args, true, state, activeGuard);
                return;
            }

            switch (name) {
                case "in", "notIn", "inIfPresent", "notInIfPresent" -> {
                    boolean neg = name.startsWith("not");
                    boolean ifPres = name.endsWith("IfPresent");
                    int colIdx = (!ifPres && args.size() >= 3 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    DynamicGuard guard = colIdx == 1
                        ? DynamicGuard.And.combine(activeGuard, parseKtConditionGuard(args.get(0), false))
                        : activeGuard;
                    if (colIdx + 1 < args.size()) {
                        String col = resolveKtColumn(args.get(colIdx), state);
                        if (col != null) {
                            ValueExpr val = resolveKtValue(args.get(colIdx + 1), col + "List");
                            if (val instanceof ValueExpr.Variable v) {
                                javaTypeHints.put(v.name(), SqlVariableType.COLLECTION);
                                if (ifPres) {
                                    guard = DynamicGuard.And.combine(guard, new DynamicGuard.NotEmptyCollection(v.name()));
                                }
                            }
                            state.currentAndGroup.add(new ConditionNode.In(col, neg, val, guard));
                        }
                    }
                }
                case "between", "notBetween", "betweenIfPresent", "notBetweenIfPresent" -> {
                    boolean neg = name.startsWith("not");
                    boolean ifPres = name.endsWith("IfPresent");
                    int colIdx = (!ifPres && args.size() == 4 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    DynamicGuard guard = colIdx == 1
                        ? DynamicGuard.And.combine(activeGuard, parseKtConditionGuard(args.get(0), false))
                        : activeGuard;
                    if (colIdx + 2 < args.size()) {
                        String col = resolveKtColumn(args.get(colIdx), state);
                        if (col != null) {
                            ValueExpr s = resolveKtValue(args.get(colIdx + 1), col + "Start");
                            ValueExpr e = resolveKtValue(args.get(colIdx + 2), col + "End");
                            state.currentAndGroup.add(new ConditionNode.Between(col, neg, s, e, ifPres, guard));
                        }
                    }
                }
                case "isNull", "isNotNull" -> {
                    boolean isNull = "isNull".equals(name);
                    int colIdx = (args.size() == 2 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    DynamicGuard guard = colIdx == 1
                        ? DynamicGuard.And.combine(activeGuard, parseKtConditionGuard(args.get(0), false))
                        : activeGuard;
                    if (colIdx < args.size()) {
                        String col = resolveKtColumn(args.get(colIdx), state);
                        if (col != null) {
                            state.currentAndGroup.add(new ConditionNode.NullCheck(col, isNull, guard));
                        }
                    }
                }
                case "or", "orNew" -> {
                    KtLambdaExpression lambda = extractTrailingOrArgLambda(step);
                    if (lambda != null) {
                        handleKtNestedLambda(Combinator.OR, lambda, state, activeGuard);
                    } else {
                        state.recordFlatOr();
                    }
                }
                case "and", "nested" -> {
                    KtLambdaExpression lambda = extractTrailingOrArgLambda(step);
                    if (lambda != null) {
                        handleKtNestedLambda(Combinator.AND, lambda, state, activeGuard);
                    }
                }
                case "select", "setSqlSelect" -> {
                    for (KtExpression arg : args) {
                        String raw = evaluateKtStaticDefault(arg);
                        if (raw != null && raw.contains(",")) {
                            for (String p : JavaWrapperPsiParser.splitTopLevelCommaColumns(raw)) {
                                if (!p.isBlank()) {
                                    state.explicitSelectColumns.add(p);
                                }
                            }
                            continue;
                        }
                        String col = resolveKtColumn(arg, state);
                        if (col != null) {
                            state.explicitSelectColumns.add(col);
                        }
                    }
                }
                case "orderByAsc", "orderByDesc" -> {
                    boolean asc = "orderByAsc".equals(name);
                    int start = (args.size() >= 2 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    DynamicGuard guard = start == 1
                        ? DynamicGuard.And.combine(activeGuard, parseKtConditionGuard(args.get(0), false))
                        : activeGuard;
                    for (int i = start; i < args.size(); i++) {
                        String col = resolveKtColumn(args.get(i), state);
                        if (col != null) {
                            state.orderByItems.add(new OrderByItem(col, asc, guard));
                        }
                    }
                }
                case "groupBy" -> {
                    int start = (args.size() >= 2 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    for (int i = start; i < args.size(); i++) {
                        String col = resolveKtColumn(args.get(i), state);
                        if (col != null) {
                            state.groupByColumns.add(col);
                        }
                    }
                }
                case "last" -> {
                    int idx = (args.size() >= 2 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    if (idx < args.size()) {
                        String sql = evaluateKtStaticDefault(args.get(idx));
                        if (sql != null) {
                            Matcher m = LIMIT_PATTERN.matcher(sql);
                            if (m.matches()) {
                                state.limit = Integer.parseInt(m.group(1));
                            } else {
                                state.rawLastSql = sql;
                            }
                        }
                    }
                }
                case "set", "setIfPresent" -> {
                    boolean ifPres = "setIfPresent".equals(name);
                    int colIdx = (!ifPres && args.size() >= 3 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    DynamicGuard guard = colIdx == 1
                        ? DynamicGuard.And.combine(activeGuard, parseKtConditionGuard(args.get(0), false))
                        : activeGuard;
                    if (colIdx + 1 < args.size()) {
                        String col = resolveKtColumn(args.get(colIdx), state);
                        if (col != null) {
                            ValueExpr val = resolveKtValue(args.get(colIdx + 1), col);
                            if (ifPres && val instanceof ValueExpr.Variable v) {
                                guard = DynamicGuard.And.combine(guard, new DynamicGuard.NotNull(v.name()));
                            }
                            state.updateAssignments.add(new UpdateAssignment(col, val, null, guard));
                        }
                    }
                }
                case "setSql" -> {
                    int idx = (args.size() >= 2 && isKtBooleanArg(args.get(0))) ? 1 : 0;
                    if (idx < args.size()) {
                        String sql = evaluateKtStaticDefault(args.get(idx));
                        if (sql != null) {
                            state.updateAssignments.add(new UpdateAssignment("", null, sql, activeGuard));
                        }
                    }
                }
                default -> {
                }
            }
        }

        private void handleKtCompare(@NotNull CompareOp op,
                                     @NotNull List<KtExpression> args,
                                     boolean ifPresent,
                                     @NotNull WrapperState state,
                                     @NotNull DynamicGuard activeGuard) {
            int colIdx = 0;
            DynamicGuard guard = activeGuard;
            if (!ifPresent && args.size() == 3) {
                guard = DynamicGuard.And.combine(activeGuard, parseKtConditionGuard(args.get(0), false));
                colIdx = 1;
            } else if (args.size() != 2) {
                return;
            }
            String col = resolveKtColumn(args.get(colIdx), state);
            if (col == null) {
                return;
            }
            ValueExpr val = resolveKtValue(args.get(colIdx + 1), col);
            if (ifPresent && val instanceof ValueExpr.Variable v) {
                SqlVariableType t = v.typeHint() != null ? v.typeHint() : javaTypeHints.get(v.name());
                guard = DynamicGuard.And.combine(
                    guard,
                    t == SqlVariableType.STRING ? new DynamicGuard.NotBlank(v.name()) : new DynamicGuard.NotNull(v.name())
                );
            }
            state.currentAndGroup.add(new ConditionNode.Comparison(col, op, val, guard));
        }

        private void handleKtNestedLambda(@NotNull Combinator combinator,
                                          @NotNull KtLambdaExpression lambda,
                                          @NotNull WrapperState state,
                                          @NotNull DynamicGuard activeGuard) {
            if (lambda.getBodyExpression() == null) {
                return;
            }
            WrapperState nested = new WrapperState();
            nested.explicitEntityClass = state.explicitEntityClass;
            List<KtParameter> lParams = lambda.getValueParameters();
            String paramName = lParams.isEmpty() ? "it" : lParams.get(0).getName();
            WrapperState prev = paramName != null ? wrapperVars.put(paramName, nested) : null;
            try {
                for (KtExpression st : lambda.getBodyExpression().getStatements()) {
                    parseKtWrapperExpr(st, nested, DynamicGuard.ALWAYS);
                }
            } finally {
                if (paramName != null) {
                    if (prev != null) {
                        wrapperVars.put(paramName, prev);
                    } else {
                        wrapperVars.remove(paramName);
                    }
                }
            }
            List<ConditionNode> children = nested.buildConditions();
            if (!children.isEmpty()) {
                state.currentAndGroup.add(new ConditionNode.LogicalGroup(Combinator.AND, children, activeGuard));
                if (combinator == Combinator.OR) {
                    ConditionNode last = state.currentAndGroup.remove(state.currentAndGroup.size() - 1);
                    state.recordFlatOr();
                    state.currentAndGroup.add(last);
                }
            }
        }

        private @Nullable String resolveKtColumn(@Nullable KtExpression rawArg, @NotNull WrapperState state) {
            KtExpression arg = unwrapKtParens(rawArg);
            if (arg == null) {
                return null;
            }
            if (arg instanceof KtCallableReferenceExpression callRef) {
                KtExpression lhs = callRef.getReceiverExpression();
                if (lhs != null) {
                    UExpression uLhs = UastContextKt.toUElement(lhs, UExpression.class);
                    if (uLhs != null && uLhs.getExpressionType() instanceof PsiClassType ct && ct.resolve() != null) {
                        state.explicitEntityClass = ct.resolve();
                        noteEntityClass(state.explicitEntityClass);
                    }
                }
                String refName = callRef.getCallableReference().getReferencedName();
                String prop = EntityMetadataResolver.extractPropertyNameFromAccessor(refName);
                return entityMeta().resolveColumnForProperty(prop);
            }
            String str = evaluateKtStaticDefault(arg);
            return str != null && !str.isBlank() ? str.trim() : null;
        }

        private @NotNull ValueExpr resolveKtValue(@Nullable KtExpression rawExpr, @NotNull String fallbackHint) {
            KtExpression expr = unwrapKtParens(rawExpr);
            if (expr == null || "null".equals(expr.getText())) {
                return new ValueExpr.Literal("NULL");
            }
            ValueExpr lit = tryResolveKtSqlLiteral(expr);
            if (lit != null) {
                return lit;
            }
            if (expr instanceof KtCallExpression call && KT_LIST_FACTORIES.contains(getCallName(call))) {
                List<String> lits = new ArrayList<>();
                boolean allLit = true;
                for (ValueArgument va : call.getValueArguments()) {
                    ValueExpr item = tryResolveKtSqlLiteral(unwrapKtParens(va.getArgumentExpression()));
                    if (item instanceof ValueExpr.Literal l) {
                        lits.add(l.sqlLiteral());
                    } else {
                        allLit = false;
                        break;
                    }
                }
                if (allLit) {
                    return new ValueExpr.LiteralList(lits);
                }
            }
            if (expr instanceof KtNameReferenceExpression ref) {
                String name = ref.getReferencedName();
                if (paramsByName.containsKey(name)) {
                    return createVariable(name, paramsByName.get(name));
                }
                if (simpleLocalVars.containsKey(name)) {
                    return resolveKtValue(simpleLocalVars.get(name), name);
                }
            }
            String propPath = tryResolveKtParamPropPath(expr);
            if (propPath != null) {
                return createVariable(propPath, resolveKtExprPsiType(expr));
            }
            String synth = allocateVar(fallbackHint);
            return createVariable(synth, resolveKtExprPsiType(expr));
        }

        private @Nullable ValueExpr tryResolveKtSqlLiteral(@Nullable KtExpression expr) {
            if (expr == null) {
                return null;
            }
            if (expr instanceof KtStringTemplateExpression strExpr) {
                String s = readPlainKtString(strExpr);
                return s != null ? new ValueExpr.Literal("'" + s.replace("'", "''") + "'") : null;
            }
            if (expr instanceof KtConstantExpression constExpr) {
                String t = constExpr.getText().trim().replace("_", "");
                if ("null".equals(t)) {
                    return new ValueExpr.Literal("NULL");
                }
                if ("true".equals(t) || "false".equals(t)) {
                    return new ValueExpr.Literal(t);
                }
                if ((t.endsWith("L") || t.endsWith("l")) && t.length() > 1) {
                    t = t.substring(0, t.length() - 1);
                }
                return new ValueExpr.Literal(t);
            }
            if (expr instanceof KtPrefixExpression prefix && prefix.getOperationToken() == KtTokens.MINUS) {
                ValueExpr inner = tryResolveKtSqlLiteral(unwrapKtParens(prefix.getBaseExpression()));
                if (inner instanceof ValueExpr.Literal l && !l.sqlLiteral().startsWith("'")) {
                    return new ValueExpr.Literal("-" + l.sqlLiteral());
                }
            }
            UExpression uExpr = UastContextKt.toUElement(expr, UExpression.class);
            if (uExpr != null) {
                Object eval = uExpr.evaluate();
                if (eval instanceof String s) {
                    return new ValueExpr.Literal("'" + s.replace("'", "''") + "'");
                }
                if (eval instanceof Number || eval instanceof Boolean) {
                    return new ValueExpr.Literal(String.valueOf(eval));
                }
            }
            return null;
        }

        private @Nullable String tryResolveKtParamPropPath(@NotNull KtExpression expr) {
            List<String> segs = new ArrayList<>();
            KtExpression cur = expr;
            while (cur instanceof KtQualifiedExpression qe) {
                KtExpression sel = qe.getSelectorExpression();
                if (sel instanceof KtNameReferenceExpression propRef) {
                    segs.add(propRef.getReferencedName());
                } else if (sel instanceof KtCallExpression c && c.getValueArguments().isEmpty()) {
                    String mName = getCallName(c);
                    if (mName == null || (!mName.startsWith("get") && !mName.startsWith("is"))) {
                        return null;
                    }
                    segs.add(EntityMetadataResolver.extractPropertyNameFromAccessor(mName));
                } else {
                    return null;
                }
                cur = unwrapKtParens(qe.getReceiverExpression());
            }
            if (cur instanceof KtNameReferenceExpression root && paramsByName.containsKey(root.getReferencedName()) && !segs.isEmpty()) {
                Collections.reverse(segs);
                return root.getReferencedName() + "." + String.join(".", segs);
            }
            return null;
        }

        private @Nullable EntityVarState tryParseKtEntityInit(@NotNull KtExpression expr,
                                                              @Nullable PsiType exprType,
                                                              @NotNull DynamicGuard activeGuard) {
            List<KtCallExpression> chain = collectKtCallChain(expr);
            if (chain.isEmpty()) {
                return null;
            }
            KtCallExpression first = chain.get(0);
            PsiType firstType = resolveKtExprPsiType(first);
            PsiClass cls = firstType instanceof PsiClassType ct ? ct.resolve() : (exprType instanceof PsiClassType ct2 ? ct2.resolve() : null);
            if (cls == null || isHelperNonEntityClass(cls)) {
                return null;
            }
            // Verify first call is a constructor or builder (capitalized class name)
            String firstName = getCallName(first);
            if (firstName == null || !Character.isUpperCase(firstName.charAt(0))) {
                return null;
            }
            EntityVarState st = new EntityVarState();
            st.entityClass = cls;
            noteEntityClass(cls);

            // Named or positional constructor arguments: Blog(title = "a", age = 20)
            PsiMethod resolvedCtor = null;
            UCallExpression uFirst = toUCall(first);
            if (uFirst != null) {
                resolvedCtor = uFirst.resolve();
            }
            PsiParameter[] ctorParams = resolvedCtor != null ? resolvedCtor.getParameterList().getParameters() : PsiParameter.EMPTY_ARRAY;
            List<? extends ValueArgument> vArgs = first.getValueArguments();
            for (int i = 0; i < vArgs.size(); i++) {
                ValueArgument va = vArgs.get(i);
                KtExpression valExpr = unwrapKtParens(va.getArgumentExpression());
                if (valExpr == null || "null".equals(valExpr.getText())) {
                    continue;
                }
                String propName = va.getArgumentName() != null
                    ? va.getArgumentName().getAsName().asString()
                    : (i < ctorParams.length ? ctorParams[i].getName() : null);
                if (propName != null && !propName.isBlank()) {
                    addEntityPropAssignment(st, propName, valExpr, activeGuard);
                }
            }

            // Chained .apply { title = "a" } or setter calls
            String tmpVar = "__kt_entity_init__";
            entityVars.put(tmpVar, st);
            try {
                for (int i = 1; i < chain.size(); i++) {
                    parseKtEntityStep(chain.get(i), st, tmpVar, activeGuard);
                }
            } finally {
                entityVars.remove(tmpVar);
            }
            return st;
        }

        private void parseKtEntityChain(@NotNull KtExpression expr,
                                        @NotNull EntityVarState st,
                                        @NotNull String varName,
                                        @NotNull DynamicGuard activeGuard) {
            for (KtCallExpression step : collectKtCallChain(expr)) {
                parseKtEntityStep(step, st, varName, activeGuard);
            }
        }

        private void parseKtEntityStep(@NotNull KtCallExpression step,
                                       @NotNull EntityVarState st,
                                       @NotNull String varName,
                                       @NotNull DynamicGuard activeGuard) {
            String name = getCallName(step);
            if (name == null) {
                return;
            }
            if ("apply".equals(name) || "also".equals(name)) {
                KtLambdaExpression lambda = extractTrailingOrArgLambda(step);
                if (lambda != null && lambda.getBodyExpression() != null) {
                    String prev = activeApplyReceiverVar;
                    activeApplyReceiverVar = varName;
                    try {
                        for (KtExpression bodyStmt : lambda.getBodyExpression().getStatements()) {
                            analyzeKtStatement(bodyStmt, activeGuard);
                        }
                    } finally {
                        activeApplyReceiverVar = prev;
                    }
                }
                return;
            }
            List<KtExpression> args = extractArgExpressions(step);
            if (name.startsWith("set") && name.length() > 3 && args.size() == 1) {
                String prop = EntityMetadataResolver.extractPropertyNameFromAccessor(name);
                addEntityPropAssignment(st, prop, args.get(0), activeGuard);
            }
        }

        private void addEntityPropAssignment(@NotNull EntityVarState st,
                                             @NotNull String propName,
                                             @NotNull KtExpression valExpr,
                                             @NotNull DynamicGuard guard) {
            String col = entityMeta().resolveColumnForProperty(propName);
            ValueExpr val = resolveKtValue(valExpr, propName);
            st.assignments.add(new UpdateAssignment(col, val, null, guard));
        }

        private void extractKtEntityAssignments(@NotNull KtExpression rawEnt,
                                                @NotNull List<UpdateAssignment> targetList,
                                                boolean skipPk,
                                                boolean allColumns) {
            KtExpression ent = unwrapKtParens(rawEnt);
            if (ent == null || "null".equals(ent.getText())) {
                return;
            }
            EntityVarState tracked = ent instanceof KtNameReferenceExpression ref ? entityVars.get(ref.getReferencedName()) : null;
            if (tracked == null) {
                tracked = tryParseKtEntityInit(ent, resolveKtExprPsiType(ent), DynamicGuard.ALWAYS);
            }
            if (tracked != null) {
                noteEntityClass(tracked.entityClass);
                if (!allColumns && !tracked.assignments.isEmpty()) {
                    targetList.addAll(tracked.assignments);
                    return;
                }
                if (allColumns && !tracked.assignments.isEmpty()) {
                    Map<String, UpdateAssignment> byCol = new LinkedHashMap<>();
                    for (UpdateAssignment a : tracked.assignments) {
                        byCol.put(a.column(), a);
                    }
                    String pk = entityMeta().primaryKeyColumn();
                    for (String col : entityMeta().columns()) {
                        if (skipPk && col.equals(pk)) {
                            continue;
                        }
                        UpdateAssignment ex = byCol.get(col);
                        targetList.add(ex != null
                            ? new UpdateAssignment(col, ex.value(), null, DynamicGuard.ALWAYS)
                            : new UpdateAssignment(col, new ValueExpr.Literal("NULL"), null, DynamicGuard.ALWAYS));
                    }
                    return;
                }
            }
            PsiType entType = resolveKtExprPsiType(ent);
            if (entType instanceof PsiClassType ct && ct.resolve() != null && !isHelperNonEntityClass(ct.resolve())) {
                noteEntityClass(ct.resolve());
            }
            String prefix = ent instanceof KtNameReferenceExpression ref ? ref.getReferencedName() : "entity";
            EntityMetadata meta = entityMeta();
            String pk = meta.primaryKeyColumn();
            Set<String> seen = new HashSet<>();
            for (Map.Entry<String, String> e : meta.propertyToColumn().entrySet()) {
                String prop = e.getKey();
                String col = e.getValue();
                if ((skipPk && col.equals(pk)) || !seen.add(col)) {
                    continue;
                }
                String full = prefix + "." + prop;
                PsiField f = meta.entityClass() != null ? meta.entityClass().findFieldByName(prop, true) : null;
                ValueExpr.Variable v = createVariable(full, f != null ? f.getType() : null);
                DynamicGuard g = allColumns ? DynamicGuard.ALWAYS : new DynamicGuard.NotNull(full);
                targetList.add(new UpdateAssignment(col, v, null, g));
            }
        }

        private void applyKtEntityWhere(@NotNull KtExpression rawEnt, @NotNull WrapperState ws) {
            List<UpdateAssignment> assigns = new ArrayList<>();
            extractKtEntityAssignments(rawEnt, assigns, false, false);
            for (UpdateAssignment a : assigns) {
                if (a.value() != null) {
                    ws.currentAndGroup.add(new ConditionNode.Comparison(a.column(), CompareOp.EQ, a.value(), a.guard()));
                }
            }
        }

        private @NotNull ValueExpr resolveKtPkOrEntityId(@NotNull KtExpression rawArg) {
            KtExpression arg = unwrapKtParens(rawArg);
            if (arg == null) {
                return new ValueExpr.Literal("NULL");
            }
            if (arg instanceof KtNameReferenceExpression ref && entityVars.containsKey(ref.getReferencedName())) {
                return resolveKtEntityPkValue(arg);
            }
            PsiType t = resolveKtExprPsiType(arg);
            PsiClass argCls = t instanceof PsiClassType ct ? ct.resolve() : null;
            if (argCls != null && entityMeta().entityClass() != null && argCls.isEquivalentTo(entityMeta().entityClass())) {
                return resolveKtEntityPkValue(arg);
            }
            return resolveKtValue(arg, "id");
        }

        private @NotNull ValueExpr resolveKtEntityPkValue(@NotNull KtExpression rawEnt) {
            KtExpression ent = unwrapKtParens(rawEnt);
            String pkCol = resolvePkCol();
            EntityVarState st = ent instanceof KtNameReferenceExpression ref ? entityVars.get(ref.getReferencedName()) : null;
            if (st == null && ent != null) {
                st = tryParseKtEntityInit(ent, resolveKtExprPsiType(ent), DynamicGuard.ALWAYS);
            }
            if (st != null) {
                for (int i = st.assignments.size() - 1; i >= 0; i--) {
                    UpdateAssignment a = st.assignments.get(i);
                    if (pkCol.equals(a.column()) && a.value() != null) {
                        return a.value();
                    }
                }
            }
            String pkProp = resolvePkProp();
            String varName = ent instanceof KtNameReferenceExpression ref ? ref.getReferencedName() + "." + pkProp : "id";
            return createVariable(varName, null);
        }

        private @Nullable MapVarState tryParseKtMapInit(@NotNull KtExpression expr, @NotNull DynamicGuard guard) {
            if (expr instanceof KtCallExpression call) {
                String name = getCallName(call);
                if (name != null && (KT_MAP_FACTORIES.contains(name) || "HashMap".equals(name) || "LinkedHashMap".equals(name))) {
                    MapVarState st = new MapVarState();
                    for (ValueArgument va : call.getValueArguments()) {
                        KtExpression argExpr = unwrapKtParens(va.getArgumentExpression());
                        if (argExpr instanceof KtBinaryExpression bin && "to".equals(bin.getOperationReference().getText())) {
                            addKtMapEntry(st, bin.getLeft(), bin.getRight(), guard);
                        }
                    }
                    return st;
                }
            }
            return null;
        }

        private void parseKtMapMutation(@NotNull KtExpression expr, @NotNull MapVarState st, @NotNull DynamicGuard guard) {
            for (KtCallExpression step : collectKtCallChain(expr)) {
                String name = getCallName(step);
                List<KtExpression> args = extractArgExpressions(step);
                if (("put".equals(name) || "putIfAbsent".equals(name)) && args.size() == 2) {
                    addKtMapEntry(st, args.get(0), args.get(1), guard);
                }
            }
        }

        private void addKtMapEntry(@NotNull MapVarState st,
                                   @Nullable KtExpression keyExpr,
                                   @Nullable KtExpression valExpr,
                                   @NotNull DynamicGuard guard) {
            String key = evaluateKtStaticDefault(unwrapKtParens(keyExpr));
            if (key != null && !key.isBlank() && valExpr != null) {
                st.entries.add(new MapVarState.EntrySpec(key.trim(), resolveKtValue(valExpr, key.trim()), guard));
            }
        }

        private void applyKtMapConditions(@NotNull KtExpression rawMapArg, @NotNull WrapperState ws) {
            KtExpression arg = unwrapKtParens(rawMapArg);
            MapVarState st = arg instanceof KtNameReferenceExpression ref ? mapVars.get(ref.getReferencedName()) : null;
            if (st == null && arg != null) {
                st = tryParseKtMapInit(arg, DynamicGuard.ALWAYS);
            }
            if (st != null && !st.entries.isEmpty()) {
                for (MapVarState.EntrySpec e : st.entries) {
                    ws.currentAndGroup.add(new ConditionNode.Comparison(e.col(), CompareOp.EQ, e.val(), e.guard()));
                }
                return;
            }
            String prefix = arg instanceof KtNameReferenceExpression ref ? ref.getReferencedName() : "columnMap";
            Set<String> seen = new HashSet<>();
            for (String col : entityMeta().columns()) {
                if (seen.add(col)) {
                    String full = prefix + "." + col;
                    ws.currentAndGroup.add(new ConditionNode.Comparison(
                        col, CompareOp.EQ, createVariable(full, null), new DynamicGuard.NotNull(full)
                    ));
                }
            }
        }

        private @Nullable PageVarState tryParseKtPageInit(@NotNull KtExpression expr, @Nullable PsiType type) {
            KtCallExpression call = extractSelectorCall(expr);
            if (call == null) {
                return null;
            }
            String name = getCallName(call);
            String typeText = type != null ? type.getPresentableText() : "";
            boolean isRowBounds = "RowBounds".equals(name) || typeText.endsWith("RowBounds");
            boolean isPage = isRowBounds || "Page".equals(name) || "PageDTO".equals(name)
                || ("of".equals(name) && typeText.contains("Page"));
            if (!isPage) {
                return null;
            }
            PageVarState st = new PageVarState();
            st.isRowBounds = isRowBounds;
            List<KtExpression> args = extractArgExpressions(call);
            if (args.size() >= 2) {
                st.currentOrOffset = args.get(0);
                st.sizeOrLimit = args.get(1);
            }
            return st;
        }

        private @Nullable PaginationSpec resolveKtPagination(@NotNull KtExpression rawPageArg) {
            KtExpression arg = unwrapKtParens(rawPageArg);
            PageVarState st = arg instanceof KtNameReferenceExpression ref ? pageVars.get(ref.getReferencedName()) : null;
            if (st == null && arg != null) {
                st = tryParseKtPageInit(arg, resolveKtExprPsiType(arg));
            }
            if (st == null || st.sizeOrLimit == null) {
                return null;
            }
            Long staticSize = parseStaticLong(st.sizeOrLimit);
            Long staticCur = st.currentOrOffset != null ? parseStaticLong(st.currentOrOffset) : 0L;
            if (st.isRowBounds) {
                if (staticSize != null && (staticSize <= 0 || staticSize >= Integer.MAX_VALUE)) {
                    return null;
                }
                ValueExpr lim = staticSize != null ? new ValueExpr.Literal(String.valueOf(staticSize)) : resolveKtValue(st.sizeOrLimit, "limit");
                ValueExpr off = null;
                if (st.currentOrOffset != null) {
                    if (staticCur != null) {
                        if (staticCur > 0) {
                            off = new ValueExpr.Literal(String.valueOf(staticCur));
                        }
                    } else {
                        off = resolveKtValue(st.currentOrOffset, "offset");
                    }
                }
                return new PaginationSpec(lim, off);
            }
            if (staticSize != null && staticSize <= 0) {
                return null;
            }
            ValueExpr lim = staticSize != null ? new ValueExpr.Literal(String.valueOf(staticSize)) : resolveKtValue(st.sizeOrLimit, "pageSize");
            if (staticCur != null && staticSize != null) {
                long offset = (Math.max(1L, staticCur) - 1L) * staticSize;
                return new PaginationSpec(lim, offset > 0 ? new ValueExpr.Literal(String.valueOf(offset)) : null);
            }
            if (staticCur != null && staticCur <= 1L) {
                return new PaginationSpec(lim, null);
            }
            return new PaginationSpec(lim, createVariable(allocateVar("pageOffset"), PsiTypes.longType()));
        }

        private @Nullable Long parseStaticLong(@NotNull KtExpression expr) {
            String s = evaluateKtStaticDefault(expr);
            if (s == null) {
                return null;
            }
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        private @NotNull DynamicGuard parseKtConditionGuard(@NotNull KtExpression rawCond, boolean negated) {
            KtExpression cond = unwrapKtParens(rawCond);
            if (cond == null) {
                return DynamicGuard.ALWAYS;
            }
            if (cond instanceof KtPrefixExpression p && p.getOperationToken() == KtTokens.EXCL && p.getBaseExpression() != null) {
                return parseKtConditionGuard(p.getBaseExpression(), !negated);
            }
            if (cond instanceof KtBinaryExpression bin) {
                KtExpression l = unwrapKtParens(bin.getLeft());
                KtExpression r = unwrapKtParens(bin.getRight());
                if (l != null && r != null) {
                    if (bin.getOperationToken() == KtTokens.ANDAND && !negated) {
                        return DynamicGuard.And.combine(parseKtConditionGuard(l, false), parseKtConditionGuard(r, false));
                    }
                    if (bin.getOperationToken() == KtTokens.EXCLEQ || bin.getOperationToken() == KtTokens.EQEQ) {
                        boolean ne = (bin.getOperationToken() == KtTokens.EXCLEQ) ^ negated;
                        if ("null".equals(r.getText())) {
                            String v = resolveKtGuardVar(l);
                            if (v != null) {
                                return ne ? new DynamicGuard.NotNull(v) : new DynamicGuard.CustomOgnl(v + " == null");
                            }
                        }
                    }
                }
            }
            if (cond instanceof KtQualifiedExpression qe && qe.getSelectorExpression() instanceof KtCallExpression c) {
                String mName = getCallName(c);
                String v = resolveKtGuardVar(qe.getReceiverExpression());
                if (v != null && mName != null) {
                    if ("isNullOrBlank".equals(mName) || "isBlank".equals(mName)) {
                        return negated ? new DynamicGuard.NotBlank(v) : new DynamicGuard.CustomOgnl(v + " == null or " + v + " == ''");
                    }
                    if ("isNotBlank".equals(mName)) {
                        return negated ? new DynamicGuard.CustomOgnl(v + " == null or " + v + " == ''") : new DynamicGuard.NotBlank(v);
                    }
                    if ("isNullOrEmpty".equals(mName) || "isEmpty".equals(mName)) {
                        return negated ? new DynamicGuard.NotEmptyCollection(v) : new DynamicGuard.CustomOgnl(v + " == null or " + v + ".size() == 0");
                    }
                    if ("isNotEmpty".equals(mName)) {
                        return negated ? new DynamicGuard.CustomOgnl(v + " == null or " + v + ".size() == 0") : new DynamicGuard.NotEmptyCollection(v);
                    }
                }
            }
            return DynamicGuard.ALWAYS;
        }

        private @Nullable String resolveKtGuardVar(@Nullable KtExpression raw) {
            KtExpression expr = unwrapKtParens(raw);
            if (expr instanceof KtNameReferenceExpression ref && paramsByName.containsKey(ref.getReferencedName())) {
                createVariable(ref.getReferencedName(), paramsByName.get(ref.getReferencedName()));
                return ref.getReferencedName();
            }
            String path = expr != null ? tryResolveKtParamPropPath(expr) : null;
            if (path != null) {
                createVariable(path, resolveKtExprPsiType(expr));
            }
            return path;
        }

        private @NotNull ValueExpr.Variable createVariable(@NotNull String name, @Nullable PsiType psiType) {
            SqlVariableType mapped = null;
            if (psiType != null) {
                javaTypeDisplayNames.putIfAbsent(name, psiType.getPresentableText());
                mapped = SqlVariableType.fromJavaTypeName(psiType.getCanonicalText());
                if (mapped != null) {
                    javaTypeHints.putIfAbsent(name, mapped);
                }
            }
            return new ValueExpr.Variable(name, mapped, null, psiType != null ? psiType.getPresentableText() : null);
        }

        private @NotNull String allocateVar(@NotNull String hint) {
            String clean = hint.replaceAll("[^A-Za-z0-9_]", "");
            if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) {
                clean = "param";
            }
            String candidate = clean;
            int idx = 2;
            while (syntheticVarNames.contains(candidate) || paramsByName.containsKey(candidate)) {
                candidate = clean + idx++;
            }
            syntheticVarNames.add(candidate);
            return candidate;
        }

        private @NotNull String resolvePkCol() {
            String pk = entityMeta().primaryKeyColumn();
            return pk != null && !pk.isBlank() ? pk : "id";
        }

        private @NotNull String resolvePkProp() {
            EntityMetadata meta = entityMeta();
            String pk = meta.primaryKeyColumn();
            if (pk != null) {
                for (Map.Entry<String, String> e : meta.propertyToColumn().entrySet()) {
                    if (pk.equals(e.getValue())) {
                        return e.getKey();
                    }
                }
            }
            return "id";
        }

        private static boolean isKtWrapperTypeOrExpr(@NotNull KtExpression expr, @Nullable PsiType type) {
            if (type != null) {
                String t = type.getPresentableText();
                if (t.contains("Wrapper") || t.startsWith("Condition") || EntityMetadataResolver.isChainWrapperType(type)) {
                    return true;
                }
            }
            String text = expr.getText();
            return text.contains("Wrapper") || text.contains("Wrappers.") || text.contains("Condition.")
                || looksLikeKtChainStarter(expr);
        }

        private static boolean isKtBooleanArg(@NotNull KtExpression expr) {
            String t = expr.getText().trim();
            if ("true".equals(t) || "false".equals(t)) {
                return true;
            }
            PsiType pt = resolveKtExprPsiType(expr);
            return pt != null && (PsiTypes.booleanType().equals(pt) || "java.lang.Boolean".equals(pt.getCanonicalText()));
        }

        private static boolean isHelperNonEntityClass(@NotNull PsiClass cls) {
            String q = cls.getQualifiedName() == null ? "" : cls.getQualifiedName();
            String s = cls.getName() == null ? "" : cls.getName();
            return s.contains("Wrapper") || EntityMetadataResolver.isChainWrapperClass(cls)
                || q.startsWith("java.") || q.startsWith("kotlin.")
                || "Page".equals(s) || "PageDTO".equals(s) || "IPage".equals(s) || "RowBounds".equals(s);
        }

        private static @Nullable PsiClass resolveKtClassLiteral(@Nullable KtExpression expr) {
            if (expr == null) {
                return null;
            }
            // Blog::class.java or Blog::class
            KtClassLiteralExpression clsLit = expr instanceof KtClassLiteralExpression cl ? cl
                : PsiTreeUtil.findChildOfType(expr, KtClassLiteralExpression.class, false);
            if (clsLit != null && clsLit.getReceiverExpression() != null) {
                UExpression uRecv = UastContextKt.toUElement(clsLit.getReceiverExpression(), UExpression.class);
                if (uRecv != null && uRecv.getExpressionType() instanceof PsiClassType ct) {
                    return ct.resolve();
                }
            }
            return null;
        }

        private static @NotNull Optional<PsiClass> extractGenericEntity(@Nullable PsiType type) {
            if (type instanceof PsiClassType ct && ct.getParameters().length >= 1
                && ct.getParameters()[0] instanceof PsiClassType argCt) {
                PsiClass cls = argCt.resolve();
                if (cls != null && !"java.lang.Object".equals(cls.getQualifiedName())) {
                    return Optional.of(cls);
                }
            }
            return Optional.empty();
        }

        private static @NotNull List<KtCallExpression> collectKtCallChain(@NotNull KtExpression outer) {
            List<KtCallExpression> chain = new ArrayList<>();
            KtExpression cur = unwrapKtParens(outer);
            while (cur != null) {
                if (cur instanceof KtCallExpression c) {
                    chain.add(c);
                    break;
                }
                if (cur instanceof KtQualifiedExpression qe) {
                    if (qe.getSelectorExpression() instanceof KtCallExpression c) {
                        chain.add(c);
                    }
                    cur = unwrapKtParens(qe.getReceiverExpression());
                } else {
                    break;
                }
            }
            Collections.reverse(chain);
            return chain;
        }

        private static @Nullable String findKtRootVarName(@NotNull KtExpression expr) {
            KtExpression cur = unwrapKtParens(expr);
            while (cur instanceof KtQualifiedExpression qe) {
                cur = unwrapKtParens(qe.getReceiverExpression());
            }
            return cur instanceof KtNameReferenceExpression ref ? ref.getReferencedName() : null;
        }

        private static @NotNull List<KtExpression> extractArgExpressions(@NotNull KtCallExpression call) {
            List<KtExpression> list = new ArrayList<>();
            for (ValueArgument va : call.getValueArguments()) {
                KtExpression e = unwrapKtParens(va.getArgumentExpression());
                if (e != null && !(e instanceof KtLambdaExpression)) {
                    list.add(e);
                }
            }
            return list;
        }

        private static @Nullable KtLambdaExpression extractTrailingOrArgLambda(@NotNull KtCallExpression call) {
            for (KtLambdaArgument la : call.getLambdaArguments()) {
                if (la.getLambdaExpression() != null) {
                    return la.getLambdaExpression();
                }
            }
            for (ValueArgument va : call.getValueArguments()) {
                KtExpression e = unwrapKtParens(va.getArgumentExpression());
                if (e instanceof KtLambdaExpression le) {
                    return le;
                }
            }
            return null;
        }
    }
}
