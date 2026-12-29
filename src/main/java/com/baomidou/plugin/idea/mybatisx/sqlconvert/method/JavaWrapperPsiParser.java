package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.EntityMetadataResolver.EntityMetadata;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.Combinator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.CompareOp;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ConditionNode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.DynamicGuard;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OperationKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OrderByItem;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.UpdateAssignment;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ValueExpr;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.JavaTokenType;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiArrayInitializerExpression;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiBinaryExpression;
import com.intellij.psi.PsiBlockStatement;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCodeBlock;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiDeclarationStatement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiExpressionList;
import com.intellij.psi.PsiExpressionStatement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiIfStatement;
import com.intellij.psi.PsiLambdaExpression;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiMethodReferenceExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiNewExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParenthesizedExpression;
import com.intellij.psi.PsiPrefixExpression;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiReturnStatement;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiTryStatement;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeCastExpression;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiVariable;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java PSI static analyzer for MyBatis-Plus {@code default} methods on Mapper interfaces.
 * Supports:
 * <ul>
 *     <li>{@code LambdaQueryWrapper} / {@code LambdaQueryWrapperX} / {@code LambdaUpdateWrapper} / {@code LambdaUpdateWrapperX}</li>
 *     <li>String-column {@code QueryWrapper} / {@code QueryWrapperX} / {@code UpdateWrapper} / {@code UpdateWrapperX}</li>
 *     <li>{@code Wrappers.lambdaQuery()} / {@code Wrappers.lambdaUpdate()} / {@code Wrappers.query()} / {@code Wrappers.update()}</li>
 *     <li>{@code BaseMapper} / {@code BaseMapperX} terminal and shortcut methods ({@code selectList}, {@code selectOne},
 *         {@code selectFirstOne}, {@code selectCount}, {@code exists}, {@code selectPage}, {@code update}, {@code delete}, etc.)</li>
 *     <li>Inline chains, local Wrapper variables, outer {@code if (...) { wrapper.eq(...); }} guards, nested {@code .and(w -> ...)}
 *         / {@code .or(w -> ...)} / flat {@code .or()}, compile-time constants & enum getters, and common Stream post-processing</li>
 * </ul>
 */
public final class JavaWrapperPsiParser {

    private static final Pattern LIMIT_PATTERN = Pattern.compile(
        "(?i)^\\s*limit\\s+(\\d+)\\s*$"
    );

    private static final Set<String> TERMINAL_METHOD_NAMES = Set.of(
        "selectList", "selectOne", "selectFirstOne", "selectCount", "exists",
        "selectPage", "selectById", "selectBatchIds", "selectObjs", "selectMaps",
        "delete", "deleteById", "deleteBatchIds", "update", "updateById"
    );

    private static final Set<String> WRAPPER_KEYWORDS = Set.of(
        "LambdaQueryWrapper", "LambdaUpdateWrapper", "QueryWrapper", "UpdateWrapper",
        "Wrappers", "selectList", "selectOne", "selectFirstOne", "selectCount",
        "selectPage", "selectById", "selectBatchIds", "selectObjs", "selectMaps",
        "exists", "delete(", "deleteById", "deleteBatchIds", "update(", "updateById"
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

    private static final Set<String> LIST_FACTORY_METHODS = Set.of(
        "of", "asList", "singletonList", "singleton", "newArrayList", "newHashSet", "newLinkedHashSet"
    );

    private JavaWrapperPsiParser() {
    }

    /**
     * Ultra-fast pre-filter for InlayHintsProvider before full PSI parsing.
     */
    public static boolean isCandidateDefaultMethod(@Nullable PsiMethod method) {
        if (method == null || !method.isValid()) {
            return false;
        }
        if (!method.hasModifierProperty(PsiModifier.DEFAULT)) {
            return false;
        }
        PsiCodeBlock body = method.getBody();
        if (body == null) {
            return false;
        }
        PsiClass containingClass = method.getContainingClass();
        if (containingClass == null || !containingClass.isInterface() || containingClass.isAnnotationType()) {
            return false;
        }
        String text = body.getText();
        for (String kw : WRAPPER_KEYWORDS) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether the "Run SQL" inlay hint should be rendered on this {@code default} method
     * under the configured {@link DefaultMethodParseMode}.
     */
    public static boolean shouldShowInlay(@NotNull PsiMethod method, @NotNull DefaultMethodParseMode parseMode) {
        if (!isCandidateDefaultMethod(method)) {
            return false;
        }
        Optional<WrapperSqlIr> parsed = parse(method);
        if (parsed.isEmpty()) {
            return false;
        }
        return parseMode != DefaultMethodParseMode.STRICT || !parsed.get().hasUnsupportedLogic();
    }

    public static @NotNull Optional<WrapperSqlIr> parse(@NotNull PsiMethod method) {
        if (!isCandidateDefaultMethod(method)) {
            return Optional.empty();
        }
        PsiCodeBlock body = method.getBody();
        PsiClass mapperClass = method.getContainingClass();
        if (body == null || mapperClass == null) {
            return Optional.empty();
        }
        ParserContext ctx = new ParserContext(method.getProject(), mapperClass, method);
        ctx.analyzeBlock(body, DynamicGuard.ALWAYS, false);
        return ctx.buildIr();
    }

    private static final class WrapperState {
        final List<ConditionNode> currentAndGroup = new ArrayList<>();
        final List<List<ConditionNode>> orGroups = new ArrayList<>();
        final List<String> explicitSelectColumns = new ArrayList<>();
        final List<UpdateAssignment> updateAssignments = new ArrayList<>();
        final List<String> groupByColumns = new ArrayList<>();
        final List<OrderByItem> orderByItems = new ArrayList<>();
        @Nullable PsiClass explicitEntityClass;
        @Nullable String havingSql;
        @Nullable Integer limit;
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
            List<List<ConditionNode>> allGroups = new ArrayList<>(orGroups);
            if (!currentAndGroup.isEmpty()) {
                allGroups.add(new ArrayList<>(currentAndGroup));
            }
            List<ConditionNode> orChildren = new ArrayList<>();
            for (List<ConditionNode> group : allGroups) {
                if (group.isEmpty()) {
                    continue;
                }
                if (group.size() == 1) {
                    orChildren.add(group.get(0));
                } else {
                    orChildren.add(new ConditionNode.LogicalGroup(Combinator.AND, List.copyOf(group), DynamicGuard.ALWAYS));
                }
            }
            if (orChildren.isEmpty()) {
                return List.of();
            }
            if (orChildren.size() == 1) {
                return orChildren;
            }
            return List.of(new ConditionNode.LogicalGroup(Combinator.OR, List.copyOf(orChildren), DynamicGuard.ALWAYS));
        }

        void mergeFrom(@NotNull WrapperState other) {
            if (this.explicitEntityClass == null && other.explicitEntityClass != null) {
                this.explicitEntityClass = other.explicitEntityClass;
            }
            List<ConditionNode> otherConds = other.buildConditions();
            this.currentAndGroup.addAll(otherConds);
            this.explicitSelectColumns.addAll(other.explicitSelectColumns);
            this.updateAssignments.addAll(other.updateAssignments);
            this.groupByColumns.addAll(other.groupByColumns);
            this.orderByItems.addAll(other.orderByItems);
            if (this.havingSql == null) {
                this.havingSql = other.havingSql;
            }
            if (this.limit == null) {
                this.limit = other.limit;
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

    private static final class ParserContext {
        final Project project;
        final PsiClass mapperClass;
        final PsiMethod method;
        final Map<String, PsiParameter> paramsByName = new LinkedHashMap<>();
        final Map<String, String> paramSqlNames = new LinkedHashMap<>();
        final Map<String, WrapperState> wrapperVars = new HashMap<>();
        final Map<String, EntityVarState> entityVars = new HashMap<>();
        final Map<String, PsiExpression> simpleLocalVars = new HashMap<>();
        final Map<String, TerminalResult> resultVars = new HashMap<>();
        final Map<String, SqlVariableType> javaTypeHints = new LinkedHashMap<>();
        final Map<String, SqlVariableType> collectionElementHints = new LinkedHashMap<>();
        final Map<String, String> javaTypeDisplayNames = new LinkedHashMap<>();
        final List<String> warnings = new ArrayList<>();
        final Set<String> syntheticVarNames = new HashSet<>();
        boolean hasUnsupportedLogic;
        @Nullable TerminalResult terminalResult;
        @Nullable EntityMetadata cachedEntityMeta;
        @Nullable PsiClass detectedEntityClass;
        int helperDepth;

        record TerminalResult(
            @NotNull OperationKind operation,
            @NotNull WrapperState wrapperState,
            boolean distinct
        ) {
        }

        ParserContext(@NotNull Project project, @NotNull PsiClass mapperClass, @NotNull PsiMethod method) {
            this.project = project;
            this.mapperClass = mapperClass;
            this.method = method;
            for (PsiParameter param : method.getParameterList().getParameters()) {
                String javaName = param.getName();
                paramsByName.put(javaName, param);
                paramSqlNames.put(javaName, resolveParamSqlName(param));
            }
        }

        EntityMetadata entityMeta() {
            if (cachedEntityMeta == null
                || (detectedEntityClass != null && cachedEntityMeta.entityClass() == null)) {
                cachedEntityMeta = EntityMetadataResolver.resolve(project, mapperClass, detectedEntityClass);
            }
            return cachedEntityMeta;
        }

        void noteEntityClass(@Nullable PsiClass entityClass) {
            if (entityClass != null && this.detectedEntityClass == null) {
                this.detectedEntityClass = entityClass;
                this.cachedEntityMeta = null;
            }
        }

        void warn(@NotNull String message, boolean unsupported) {
            if (!warnings.contains(message)) {
                warnings.add(message);
            }
            if (unsupported) {
                hasUnsupportedLogic = true;
            }
        }

        void analyzeBlock(@NotNull PsiCodeBlock block, @NotNull DynamicGuard activeGuard, boolean insideConditional) {
            for (PsiStatement stmt : block.getStatements()) {
                analyzeStatement(stmt, activeGuard, insideConditional);
            }
        }

        void analyzeStatement(@Nullable PsiStatement stmt, @NotNull DynamicGuard activeGuard, boolean insideConditional) {
            if (stmt == null) {
                return;
            }
            if (stmt instanceof PsiBlockStatement blockStmt) {
                analyzeBlock(blockStmt.getCodeBlock(), activeGuard, insideConditional);
                return;
            }
            if (stmt instanceof PsiDeclarationStatement decl) {
                for (PsiElement el : decl.getDeclaredElements()) {
                    if (el instanceof PsiLocalVariable localVar) {
                        handleLocalVariable(localVar, activeGuard);
                    }
                }
                return;
            }
            if (stmt instanceof PsiExpressionStatement exprStmt) {
                handleExpressionStatement(exprStmt.getExpression(), activeGuard);
                return;
            }
            if (stmt instanceof PsiReturnStatement retStmt) {
                handleReturnStatement(retStmt, activeGuard, insideConditional);
                return;
            }
            if (stmt instanceof PsiIfStatement ifStmt) {
                handleIfStatement(ifStmt, activeGuard);
                return;
            }
            if (stmt instanceof PsiTryStatement tryStmt) {
                warn("Skipped try/catch control flow around SQL execution.", true);
                if (tryStmt.getTryBlock() != null) {
                    analyzeBlock(tryStmt.getTryBlock(), activeGuard, true);
                }
                return;
            }
            // Loops, switch, throw, etc.
            warn("Unsupported Java control flow statement skipped: " + stmt.getClass().getSimpleName(), true);
        }

        private void handleLocalVariable(@NotNull PsiLocalVariable var, @NotNull DynamicGuard activeGuard) {
            String varName = var.getName();
            PsiExpression init = unwrapParens(var.getInitializer());
            if (init == null) {
                return;
            }
            if (isWrapperType(var.getType()) || isWrapperExpression(init)) {
                WrapperState state = new WrapperState();
                extractWrapperGenericEntity(var.getType()).ifPresent(cls -> {
                    state.explicitEntityClass = cls;
                    noteEntityClass(cls);
                });
                parseWrapperExpression(init, state, activeGuard);
                wrapperVars.put(varName, state);
                return;
            }
            TerminalResult term = tryParseTerminalWithPostProcessing(init, activeGuard);
            if (term != null) {
                resultVars.put(varName, term);
                if (terminalResult == null) {
                    terminalResult = term;
                }
                return;
            }
            EntityVarState entityState = tryParseEntityBuilder(init, var.getType(), activeGuard);
            if (entityState != null) {
                entityVars.put(varName, entityState);
                return;
            }
            simpleLocalVars.put(varName, init);
        }

        private void handleExpressionStatement(@NotNull PsiExpression rawExpr, @NotNull DynamicGuard activeGuard) {
            PsiExpression expr = unwrapParens(rawExpr);
            if (expr == null) {
                return;
            }
            if (expr instanceof PsiMethodCallExpression call) {
                // Check if mutating a tracked Wrapper variable: wrapper.eq(...).eqIfPresent(...)
                String rootVar = findRootVariableName(call);
                if (rootVar != null && wrapperVars.containsKey(rootVar)) {
                    parseWrapperExpression(call, wrapperVars.get(rootVar), activeGuard);
                    return;
                }
                if (rootVar != null && entityVars.containsKey(rootVar)) {
                    parseEntitySetterChain(call, entityVars.get(rootVar), activeGuard);
                    return;
                }
                TerminalResult term = tryParseTerminalWithPostProcessing(call, activeGuard);
                if (term != null) {
                    terminalResult = term;
                    return;
                }
            }
        }

        private void handleReturnStatement(@NotNull PsiReturnStatement retStmt,
                                           @NotNull DynamicGuard activeGuard,
                                           boolean insideConditional) {
            PsiExpression val = unwrapParens(retStmt.getReturnValue());
            if (val == null) {
                return;
            }
            TerminalResult term = tryParseTerminalWithPostProcessing(val, activeGuard);
            if (term != null) {
                terminalResult = term;
                return;
            }
            // Check post-processing on a local variable holding a terminal result: return list.stream().map(...).toList();
            TerminalResult fromLocal = tryParsePostProcessingOnResultVar(val);
            if (fromLocal != null) {
                terminalResult = fromLocal;
                return;
            }
            if (insideConditional && terminalResult == null) {
                warn("Skipped early-return guard: return " + summarizeExpr(val), true);
            }
        }

        private void handleIfStatement(@NotNull PsiIfStatement ifStmt, @NotNull DynamicGuard activeGuard) {
            PsiExpression condition = unwrapParens(ifStmt.getCondition());
            PsiStatement thenBranch = ifStmt.getThenBranch();
            PsiStatement elseBranch = ifStmt.getElseBranch();

            // Detect early-return guard: if (CollUtil.isEmpty(ids)) { return Collections.emptyList(); }
            if (isPureEarlyReturn(thenBranch) && elseBranch == null) {
                String condSummary = condition != null ? summarizeExpr(condition) : "...";
                warn("Skipped early-return guard: if (" + condSummary + ") return ...", true);
                return;
            }

            DynamicGuard condGuard = condition != null ? parseConditionToGuard(condition, false) : DynamicGuard.ALWAYS;
            if (condition != null && condGuard instanceof DynamicGuard.Always) {
                warn("Could not statically translate Java if-condition (" + summarizeExpr(condition) + ") into OGNL; conditions inside block treated as unconditional.", true);
            }
            analyzeStatement(thenBranch, DynamicGuard.And.combine(activeGuard, condGuard), true);

            if (elseBranch != null) {
                DynamicGuard elseGuard = condition != null ? parseConditionToGuard(condition, true) : DynamicGuard.ALWAYS;
                if (condition != null && elseGuard instanceof DynamicGuard.Always) {
                    warn("Could not statically translate else-branch of if (" + summarizeExpr(condition) + "); treated as unconditional.", true);
                }
                analyzeStatement(elseBranch, DynamicGuard.And.combine(activeGuard, elseGuard), true);
            }
        }

        private boolean isPureEarlyReturn(@Nullable PsiStatement stmt) {
            if (stmt == null) {
                return false;
            }
            if (stmt instanceof PsiReturnStatement ret) {
                PsiExpression v = unwrapParens(ret.getReturnValue());
                return v == null || !containsMapperTerminalCall(v);
            }
            if (stmt instanceof PsiBlockStatement block) {
                PsiStatement[] stmts = block.getCodeBlock().getStatements();
                if (stmts.length == 1 && stmts[0] instanceof PsiReturnStatement ret) {
                    PsiExpression v = unwrapParens(ret.getReturnValue());
                    return v == null || !containsMapperTerminalCall(v);
                }
            }
            return false;
        }

        private boolean containsMapperTerminalCall(@NotNull PsiExpression expr) {
            for (PsiMethodCallExpression call : PsiTreeUtil.findChildrenOfType(expr, PsiMethodCallExpression.class)) {
                String name = call.getMethodExpression().getReferenceName();
                if (name != null && TERMINAL_METHOD_NAMES.contains(name)) {
                    return true;
                }
            }
            if (expr instanceof PsiMethodCallExpression call) {
                String name = call.getMethodExpression().getReferenceName();
                return name != null && TERMINAL_METHOD_NAMES.contains(name);
            }
            return false;
        }

        private @Nullable TerminalResult tryParsePostProcessingOnResultVar(@NotNull PsiExpression expr) {
            if (expr instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                String name = ref.getReferenceName();
                if (name != null && resultVars.containsKey(name)) {
                    return resultVars.get(name);
                }
                return null;
            }
            if (expr instanceof PsiMethodCallExpression call) {
                return unwrapPostProcessing(call, DynamicGuard.ALWAYS, true);
            }
            return null;
        }

        private @Nullable TerminalResult tryParseTerminalWithPostProcessing(@NotNull PsiExpression expr,
                                                                            @NotNull DynamicGuard activeGuard) {
            if (!(expr instanceof PsiMethodCallExpression call)) {
                return null;
            }
            return unwrapPostProcessing(call, activeGuard, false);
        }

        private @Nullable TerminalResult unwrapPostProcessing(@NotNull PsiMethodCallExpression outerCall,
                                                              @NotNull DynamicGuard activeGuard,
                                                              boolean allowResultVarRoot) {
            // Check wrapper helper like CollUtil.getFirst(selectList(w)) or Optional.ofNullable(selectOne(w))
            String outerName = outerCall.getMethodExpression().getReferenceName();
            PsiExpression[] outerArgs = outerCall.getArgumentList().getExpressions();
            if (("getFirst".equals(outerName) || "first".equals(outerName)) && outerArgs.length == 1) {
                PsiExpression arg = unwrapParens(outerArgs[0]);
                TerminalResult inner = arg != null ? tryParseTerminalWithPostProcessing(arg, activeGuard) : null;
                if (inner == null && allowResultVarRoot && arg != null) {
                    inner = tryParsePostProcessingOnResultVar(arg);
                }
                if (inner != null) {
                    if (inner.wrapperState().limit == null) {
                        inner.wrapperState().limit = 1;
                    }
                    return new TerminalResult(OperationKind.SELECT_FIRST_ONE, inner.wrapperState(), inner.distinct());
                }
            }

            // Collect chained calls from root to outermost
            List<PsiMethodCallExpression> chain = collectCallChain(outerCall);
            int terminalIdx = -1;
            TerminalResult baseResult = null;
            for (int i = 0; i < chain.size(); i++) {
                PsiMethodCallExpression c = chain.get(i);
                TerminalResult candidate = tryParseDirectTerminalCall(c, activeGuard);
                if (candidate != null) {
                    terminalIdx = i;
                    baseResult = candidate;
                    break;
                }
            }
            if (baseResult == null && allowResultVarRoot && !chain.isEmpty()) {
                PsiExpression rootQual = unwrapParens(chain.get(0).getMethodExpression().getQualifierExpression());
                if (rootQual instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                    String varName = ref.getReferenceName();
                    if (varName != null && resultVars.containsKey(varName)) {
                        baseResult = resultVars.get(varName);
                        terminalIdx = -1; // all chain calls are post-processing
                    }
                }
            }
            if (baseResult == null) {
                return null;
            }

            OperationKind op = baseResult.operation();
            WrapperState ws = baseResult.wrapperState();
            boolean distinct = baseResult.distinct();

            for (int i = terminalIdx + 1; i < chain.size(); i++) {
                PsiMethodCallExpression step = chain.get(i);
                String name = step.getMethodExpression().getReferenceName();
                if (name == null) {
                    continue;
                }
                PsiExpression[] args = step.getArgumentList().getExpressions();
                switch (name) {
                    case "stream", "toList", "collect" -> {
                        if ("collect".equals(name) && args.length == 1) {
                            String argText = args[0].getText();
                            if (!argText.contains("toList") && !argText.contains("toSet")) {
                                warn("Skipped Java stream collector: .collect(" + summarizeExpr(args[0]) + ")", true);
                            }
                        }
                    }
                    case "distinct" -> distinct = true;
                    case "map" -> {
                        if (args.length == 1) {
                            String col = resolveColumnArg(args[0], ws);
                            if (col != null) {
                                if (ws.explicitSelectColumns.isEmpty()) {
                                    ws.explicitSelectColumns.add(col);
                                }
                            } else {
                                warn("Skipped Java .map(" + summarizeExpr(args[0]) + ") post-processing.", true);
                            }
                        }
                    }
                    case "findFirst", "findAny" -> {
                        op = OperationKind.SELECT_FIRST_ONE;
                        if (ws.limit == null) {
                            ws.limit = 1;
                        }
                    }
                    case "orElse", "orElseGet", "orElseThrow", "get", "isPresent", "isEmpty" -> {
                        // Safe Optional unwrap after findFirst()
                    }
                    default -> warn("Skipped Java post-processing call: ." + name + "(...)", true);
                }
            }

            return new TerminalResult(op, ws, distinct);
        }

        private @Nullable TerminalResult tryParseDirectTerminalCall(@NotNull PsiMethodCallExpression call,
                                                                    @NotNull DynamicGuard activeGuard) {
            PsiExpression qual = unwrapParens(call.getMethodExpression().getQualifierExpression());
            // Terminal calls on BaseMapper/BaseMapperX are unqualified (`selectList(...)`) or `this.selectList(...)`
            if (qual != null && !"this".equals(qual.getText())) {
                return null;
            }
            String name = call.getMethodExpression().getReferenceName();
            if (name == null || !TERMINAL_METHOD_NAMES.contains(name)) {
                return null;
            }
            PsiExpression[] args = call.getArgumentList().getExpressions();
            WrapperState ws = new WrapperState();

            switch (name) {
                case "selectList" -> {
                    if (args.length == 0) {
                        return new TerminalResult(OperationKind.SELECT_LIST, ws, false);
                    }
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_LIST, ws, false);
                    }
                    if (args.length == 2 || args.length == 4) {
                        parseShortcutEqualityPairs(args, ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_LIST, ws, false);
                    }
                    return null;
                }
                case "selectOne" -> {
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_ONE, ws, false);
                    }
                    if (args.length == 2 && isWrapperOrNullArg(args[0]) && isBooleanArg(args[1])) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_ONE, ws, false);
                    }
                    if (args.length == 2 || args.length == 4 || args.length == 6) {
                        parseShortcutEqualityPairs(args, ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_ONE, ws, false);
                    }
                    return null;
                }
                case "selectFirstOne" -> {
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_FIRST_ONE, ws, false);
                    }
                    if (args.length == 2 || args.length == 4 || args.length == 6) {
                        parseShortcutEqualityPairs(args, ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_FIRST_ONE, ws, false);
                    }
                    return null;
                }
                case "selectCount" -> {
                    if (args.length == 0) {
                        return new TerminalResult(OperationKind.SELECT_COUNT, ws, false);
                    }
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_COUNT, ws, false);
                    }
                    if (args.length == 2 || args.length == 4) {
                        parseShortcutEqualityPairs(args, ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_COUNT, ws, false);
                    }
                    return null;
                }
                case "exists" -> {
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_EXISTS, ws, false);
                    }
                    return null;
                }
                case "selectPage" -> {
                    if (args.length >= 2) {
                        resolveWrapperArg(args[args.length - 1], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_PAGE, ws, false);
                    }
                    return null;
                }
                case "selectObjs", "selectMaps" -> {
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.SELECT_LIST, ws, false);
                    }
                    return null;
                }
                case "selectById" -> {
                    if (args.length == 1) {
                        String pk = resolvePrimaryKeyColumn();
                        ValueExpr val = resolveValueExpr(args[0], "id");
                        ws.currentAndGroup.add(new ConditionNode.Comparison(pk, CompareOp.EQ, val, activeGuard));
                        return new TerminalResult(OperationKind.SELECT_ONE, ws, false);
                    }
                    return null;
                }
                case "selectBatchIds" -> {
                    if (args.length == 1) {
                        String pk = resolvePrimaryKeyColumn();
                        ValueExpr val = resolveValueExpr(args[0], "ids");
                        ws.currentAndGroup.add(new ConditionNode.In(pk, false, val, activeGuard));
                        return new TerminalResult(OperationKind.SELECT_LIST, ws, false);
                    }
                    return null;
                }
                case "delete" -> {
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.DELETE, ws, false);
                    }
                    if (args.length == 2 || args.length == 4) {
                        parseShortcutEqualityPairs(args, ws, activeGuard);
                        return new TerminalResult(OperationKind.DELETE, ws, false);
                    }
                    return null;
                }
                case "deleteById" -> {
                    if (args.length == 1) {
                        String pk = resolvePrimaryKeyColumn();
                        ValueExpr val = resolveValueExpr(args[0], "id");
                        ws.currentAndGroup.add(new ConditionNode.Comparison(pk, CompareOp.EQ, val, activeGuard));
                        return new TerminalResult(OperationKind.DELETE, ws, false);
                    }
                    return null;
                }
                case "deleteBatchIds" -> {
                    if (args.length == 1) {
                        String pk = resolvePrimaryKeyColumn();
                        ValueExpr val = resolveValueExpr(args[0], "ids");
                        ws.currentAndGroup.add(new ConditionNode.In(pk, false, val, activeGuard));
                        return new TerminalResult(OperationKind.DELETE, ws, false);
                    }
                    return null;
                }
                case "update" -> {
                    if (args.length == 1) {
                        resolveWrapperArg(args[0], ws, activeGuard);
                        return new TerminalResult(OperationKind.UPDATE, ws, false);
                    }
                    if (args.length == 2) {
                        extractUpdateEntityAssignments(args[0], ws, activeGuard);
                        resolveWrapperArg(args[1], ws, activeGuard);
                        return new TerminalResult(OperationKind.UPDATE, ws, false);
                    }
                    return null;
                }
                case "updateById" -> {
                    if (args.length == 1) {
                        extractUpdateEntityAssignments(args[0], ws, activeGuard);
                        String pk = resolvePrimaryKeyColumn();
                        PsiExpression entityExpr = unwrapParens(args[0]);
                        String pkVar = (entityExpr instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null)
                            ? resolveVarDisplayName(ref.getReferenceName()) + "." + resolvePrimaryKeyProperty()
                            : "id";
                        ValueExpr pkExpr = new ValueExpr.Variable(pkVar, null, null, null);
                        ws.currentAndGroup.add(new ConditionNode.Comparison(pk, CompareOp.EQ, pkExpr, activeGuard));
                        return new TerminalResult(OperationKind.UPDATE, ws, false);
                    }
                    return null;
                }
                default -> {
                    return null;
                }
            }
        }

        private void parseShortcutEqualityPairs(@NotNull PsiExpression[] args,
                                                @NotNull WrapperState ws,
                                                @NotNull DynamicGuard activeGuard) {
            for (int i = 0; i + 1 < args.length; i += 2) {
                String col = resolveColumnArg(args[i], ws);
                if (col == null) {
                    warn("Could not resolve column argument: " + summarizeExpr(args[i]), true);
                    continue;
                }
                ValueExpr val = resolveValueExpr(args[i + 1], col);
                ws.currentAndGroup.add(new ConditionNode.Comparison(col, CompareOp.EQ, val, activeGuard));
            }
        }

        private void extractUpdateEntityAssignments(@NotNull PsiExpression rawEntityArg,
                                                    @NotNull WrapperState ws,
                                                    @NotNull DynamicGuard activeGuard) {
            PsiExpression entityArg = unwrapParens(rawEntityArg);
            if (entityArg == null || isNullLiteral(entityArg)) {
                return;
            }
            if (entityArg instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                String varName = ref.getReferenceName();
                if (varName != null && entityVars.containsKey(varName)) {
                    EntityVarState st = entityVars.get(varName);
                    noteEntityClass(st.entityClass);
                    ws.updateAssignments.addAll(st.assignments);
                    return;
                }
                if (varName != null && paramsByName.containsKey(varName)) {
                    // Method parameter entity: expand dynamic SET columns for non-PK fields
                    String sqlParam = paramSqlNames.getOrDefault(varName, varName);
                    EntityMetadata meta = entityMeta();
                    String pk = meta.primaryKeyColumn();
                    for (Map.Entry<String, String> entry : meta.propertyToColumn().entrySet()) {
                        String prop = entry.getKey();
                        String col = entry.getValue();
                        if (col.equals(pk)) {
                            continue;
                        }
                        String fullVar = sqlParam + "." + prop;
                        ws.updateAssignments.add(new UpdateAssignment(
                            col,
                            new ValueExpr.Variable(fullVar, null, null, null),
                            null,
                            DynamicGuard.And.combine(activeGuard, new DynamicGuard.NotNull(fullVar))
                        ));
                    }
                    warn("Entity parameter '" + varName + "' expanded to dynamic SET clauses (MyBatis-Plus @TableField(fill=...) auto-fill is not simulated).", false);
                    return;
                }
            }
            EntityVarState inlineState = tryParseEntityBuilder(entityArg, entityArg.getType(), activeGuard);
            if (inlineState != null && !inlineState.assignments.isEmpty()) {
                noteEntityClass(inlineState.entityClass);
                ws.updateAssignments.addAll(inlineState.assignments);
            } else {
                warn("Could not extract SET assignments from entity argument: " + summarizeExpr(entityArg), true);
            }
        }

        private @Nullable EntityVarState tryParseEntityBuilder(@NotNull PsiExpression expr,
                                                               @Nullable PsiType expectedType,
                                                               @NotNull DynamicGuard activeGuard) {
            PsiExpression unwrapped = unwrapParens(expr);
            if (unwrapped instanceof PsiNewExpression newExpr) {
                PsiClass cls = resolveClassFromType(newExpr.getType());
                if (cls != null && !isWrapperClass(cls)) {
                    EntityVarState state = new EntityVarState();
                    state.entityClass = cls;
                    return state;
                }
                return null;
            }
            if (unwrapped instanceof PsiMethodCallExpression call) {
                List<PsiMethodCallExpression> chain = collectCallChain(call);
                if (chain.isEmpty()) {
                    return null;
                }
                PsiExpression root = unwrapParens(chain.get(0).getMethodExpression().getQualifierExpression());
                if (root instanceof PsiNewExpression newExpr) {
                    PsiClass cls = resolveClassFromType(newExpr.getType());
                    if (cls != null && !isWrapperClass(cls)) {
                        EntityVarState state = new EntityVarState();
                        state.entityClass = cls;
                        noteEntityClass(cls);
                        for (PsiMethodCallExpression step : chain) {
                            parseEntitySetterStep(step, state, activeGuard);
                        }
                        return state;
                    }
                }
            }
            return null;
        }

        private void parseEntitySetterChain(@NotNull PsiMethodCallExpression call,
                                            @NotNull EntityVarState state,
                                            @NotNull DynamicGuard activeGuard) {
            for (PsiMethodCallExpression step : collectCallChain(call)) {
                parseEntitySetterStep(step, state, activeGuard);
            }
        }

        private void parseEntitySetterStep(@NotNull PsiMethodCallExpression step,
                                           @NotNull EntityVarState state,
                                           @NotNull DynamicGuard activeGuard) {
            String name = step.getMethodExpression().getReferenceName();
            PsiExpression[] args = step.getArgumentList().getExpressions();
            if (name != null && name.startsWith("set") && name.length() > 3 && args.length == 1) {
                String prop = EntityMetadataResolver.extractPropertyNameFromAccessor(name);
                String col = entityMeta().resolveColumnForProperty(prop);
                ValueExpr val = resolveValueExpr(args[0], prop);
                state.assignments.add(new UpdateAssignment(col, val, null, activeGuard));
            }
        }

        private void resolveWrapperArg(@NotNull PsiExpression rawArg,
                                       @NotNull WrapperState target,
                                       @NotNull DynamicGuard activeGuard) {
            PsiExpression arg = unwrapParens(rawArg);
            if (arg == null || isNullLiteral(arg)) {
                return;
            }
            if (arg instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                String name = ref.getReferenceName();
                if (name != null && wrapperVars.containsKey(name)) {
                    target.mergeFrom(wrapperVars.get(name));
                    return;
                }
            }
            parseWrapperExpression(arg, target, activeGuard);
        }

        private void parseWrapperExpression(@NotNull PsiExpression rawExpr,
                                            @NotNull WrapperState state,
                                            @NotNull DynamicGuard activeGuard) {
            PsiExpression expr = unwrapParens(rawExpr);
            if (expr == null) {
                return;
            }
            if (expr instanceof PsiNewExpression newExpr) {
                extractWrapperGenericEntity(newExpr.getType()).ifPresent(cls -> {
                    state.explicitEntityClass = cls;
                    noteEntityClass(cls);
                });
                return;
            }
            if (!(expr instanceof PsiMethodCallExpression outerCall)) {
                return;
            }
            List<PsiMethodCallExpression> chain = collectCallChain(outerCall);
            if (chain.isEmpty()) {
                return;
            }
            // Check root qualifier: `new LambdaQueryWrapperX<DO>()`, tracked var, or 1-level helper call
            PsiMethodCallExpression first = chain.get(0);
            PsiExpression rootQual = unwrapParens(first.getMethodExpression().getQualifierExpression());
            int startIdx = 0;
            if (rootQual instanceof PsiNewExpression newExpr) {
                extractWrapperGenericEntity(newExpr.getType()).ifPresent(cls -> {
                    state.explicitEntityClass = cls;
                    noteEntityClass(cls);
                });
            } else if (rootQual instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                String refName = ref.getReferenceName();
                if (refName != null && wrapperVars.containsKey(refName) && wrapperVars.get(refName) != state) {
                    state.mergeFrom(wrapperVars.get(refName));
                } else if ("Wrappers".equals(refName)) {
                    // Wrappers.lambdaQuery() / Wrappers.<DO>lambdaQuery() / Wrappers.lambdaUpdate()
                    extractWrapperGenericEntity(first.getType()).ifPresent(cls -> {
                        state.explicitEntityClass = cls;
                        noteEntityClass(cls);
                    });
                    startIdx = 1;
                }
            } else if (rootQual == null) {
                // Might be a same-Mapper helper method call returning a Wrapper: buildWrapper(reqVO)
                PsiMethod resolvedHelper = first.resolveMethod();
                if (resolvedHelper != null
                    && resolvedHelper != method
                    && helperDepth < 1
                    && mapperClass.equals(resolvedHelper.getContainingClass())
                    && resolvedHelper.getBody() != null) {
                    inlineWrapperHelper(resolvedHelper, state, activeGuard);
                    startIdx = 1;
                }
            }

            for (int i = startIdx; i < chain.size(); i++) {
                parseWrapperStep(chain.get(i), state, activeGuard);
            }
        }

        private void inlineWrapperHelper(@NotNull PsiMethod helper,
                                         @NotNull WrapperState target,
                                         @NotNull DynamicGuard activeGuard) {
            helperDepth++;
            try {
                PsiCodeBlock body = helper.getBody();
                if (body == null) {
                    return;
                }
                ParserContext sub = new ParserContext(project, mapperClass, helper);
                sub.helperDepth = this.helperDepth;
                sub.detectedEntityClass = this.detectedEntityClass;
                for (PsiStatement st : body.getStatements()) {
                    if (st instanceof PsiReturnStatement ret && ret.getReturnValue() != null) {
                        sub.resolveWrapperArg(ret.getReturnValue(), target, activeGuard);
                    } else {
                        sub.analyzeStatement(st, activeGuard, false);
                    }
                }
                this.javaTypeHints.putAll(sub.javaTypeHints);
                this.collectionElementHints.putAll(sub.collectionElementHints);
                this.javaTypeDisplayNames.putAll(sub.javaTypeDisplayNames);
                for (String w : sub.warnings) {
                    warn(w, false);
                }
                if (sub.hasUnsupportedLogic) {
                    this.hasUnsupportedLogic = true;
                }
                noteEntityClass(sub.detectedEntityClass);
            } finally {
                helperDepth--;
            }
        }

        private void parseWrapperStep(@NotNull PsiMethodCallExpression step,
                                      @NotNull WrapperState state,
                                      @NotNull DynamicGuard activeGuard) {
            String name = step.getMethodExpression().getReferenceName();
            if (name == null) {
                return;
            }
            PsiExpression[] args = step.getArgumentList().getExpressions();

            // 1. Standard comparison predicates (2-arg or 3-arg with boolean condition)
            CompareOp stdOp = COMPARE_METHODS.get(name);
            if (stdOp != null) {
                handleComparisonStep(stdOp, args, false, state, activeGuard);
                return;
            }

            // 2. LambdaX *IfPresent comparison predicates
            CompareOp ifPresentOp = IF_PRESENT_COMPARE_METHODS.get(name);
            if (ifPresentOp != null) {
                handleComparisonStep(ifPresentOp, args, true, state, activeGuard);
                return;
            }

            switch (name) {
                case "in", "notIn", "inIfPresent", "notInIfPresent" -> {
                    boolean negated = name.startsWith("not");
                    boolean ifPresent = name.endsWith("IfPresent");
                    handleInStep(args, negated, ifPresent, state, activeGuard);
                }
                case "between", "notBetween", "betweenIfPresent", "notBetweenIfPresent" -> {
                    boolean negated = name.startsWith("not");
                    boolean ifPresent = name.endsWith("IfPresent");
                    handleBetweenStep(args, negated, ifPresent, state, activeGuard);
                }
                case "isNull", "isNotNull" -> {
                    boolean isNull = "isNull".equals(name);
                    DynamicGuard guard = activeGuard;
                    PsiExpression colArg;
                    if (args.length == 2) {
                        guard = combineConditionArg(args[0], activeGuard);
                        colArg = args[1];
                    } else if (args.length == 1) {
                        colArg = args[0];
                    } else {
                        return;
                    }
                    String col = resolveColumnArg(colArg, state);
                    if (col != null) {
                        state.currentAndGroup.add(new ConditionNode.NullCheck(col, isNull, guard));
                    } else {
                        warn("Could not resolve column in ." + name + "(...)", true);
                    }
                }
                case "or" -> {
                    if (args.length == 0) {
                        state.recordFlatOr();
                    } else if (args.length == 1 && isBooleanArg(args[0])) {
                        state.recordFlatOr();
                    } else {
                        handleNestedGroupStep(Combinator.OR, args, state, activeGuard);
                    }
                }
                case "and", "nested" -> handleNestedGroupStep(Combinator.AND, args, state, activeGuard);
                case "select" -> {
                    for (PsiExpression arg : args) {
                        String col = resolveColumnArg(arg, state);
                        if (col != null) {
                            state.explicitSelectColumns.add(col);
                        } else if (unwrapParens(arg) instanceof PsiLambdaExpression) {
                            warn("Dynamic Predicate in .select(...) cannot be evaluated statically; using entity columns.", true);
                        }
                    }
                }
                case "orderByAsc", "orderByDesc" -> {
                    boolean asc = "orderByAsc".equals(name);
                    int start = 0;
                    DynamicGuard guard = activeGuard;
                    if (args.length >= 2 && isBooleanArg(args[0])) {
                        guard = combineConditionArg(args[0], activeGuard);
                        start = 1;
                    }
                    for (int i = start; i < args.length; i++) {
                        String col = resolveColumnArg(args[i], state);
                        if (col != null) {
                            state.orderByItems.add(new OrderByItem(col, asc, guard));
                        }
                    }
                }
                case "orderBy" -> {
                    if (args.length >= 3) {
                        DynamicGuard guard = combineConditionArg(args[0], activeGuard);
                        boolean asc = resolveBooleanLiteral(args[1], true);
                        for (int i = 2; i < args.length; i++) {
                            String col = resolveColumnArg(args[i], state);
                            if (col != null) {
                                state.orderByItems.add(new OrderByItem(col, asc, guard));
                            }
                        }
                    }
                }
                case "groupBy" -> {
                    int start = (args.length >= 2 && isBooleanArg(args[0])) ? 1 : 0;
                    for (int i = start; i < args.length; i++) {
                        String col = resolveColumnArg(args[i], state);
                        if (col != null) {
                            state.groupByColumns.add(col);
                        }
                    }
                }
                case "having" -> {
                    int start = (args.length >= 2 && isBooleanArg(args[0])) ? 1 : 0;
                    if (start < args.length) {
                        String sql = resolveStringLiteral(args[start]);
                        if (sql != null) {
                            state.havingSql = sql;
                        } else {
                            warn("Dynamic .having(...) expression skipped.", true);
                        }
                    }
                }
                case "last" -> {
                    int start = (args.length >= 2 && isBooleanArg(args[0])) ? 1 : 0;
                    if (start < args.length) {
                        String sql = resolveStringLiteral(args[start]);
                        if (sql != null) {
                            Matcher m = LIMIT_PATTERN.matcher(sql);
                            if (m.matches()) {
                                state.limit = Integer.parseInt(m.group(1));
                            } else {
                                state.rawLastSql = sql;
                                warn("Raw .last(\"" + sql + "\") appended directly to SQL.", false);
                            }
                        } else {
                            warn("Dynamic .last(...) expression could not be resolved.", true);
                        }
                    }
                }
                case "apply" -> {
                    int start = 0;
                    DynamicGuard guard = activeGuard;
                    if (args.length >= 2 && isBooleanArg(args[0])) {
                        guard = combineConditionArg(args[0], activeGuard);
                        start = 1;
                    }
                    if (start < args.length) {
                        String sql = resolveStringLiteral(args[start]);
                        if (sql != null) {
                            List<ValueExpr> applyParams = new ArrayList<>();
                            for (int i = start + 1; i < args.length; i++) {
                                applyParams.add(resolveValueExpr(args[i], "applyParam" + (i - start)));
                            }
                            state.currentAndGroup.add(new ConditionNode.RawSql(sql, applyParams, guard));
                        } else {
                            warn("Dynamic .apply(...) SQL could not be statically resolved.", true);
                        }
                    }
                }
                case "set", "setIfPresent" -> {
                    boolean ifPresent = "setIfPresent".equals(name);
                    DynamicGuard guard = activeGuard;
                    int colIdx = 0;
                    if (!ifPresent && args.length >= 3 && isBooleanArg(args[0])) {
                        guard = combineConditionArg(args[0], activeGuard);
                        colIdx = 1;
                    }
                    if (colIdx + 1 < args.length) {
                        String col = resolveColumnArg(args[colIdx], state);
                        if (col != null) {
                            ValueExpr val = resolveValueExpr(args[colIdx + 1], col);
                            if (ifPresent && val instanceof ValueExpr.Variable v) {
                                guard = DynamicGuard.And.combine(guard, buildIfPresentGuard(v, args[colIdx + 1].getType()));
                            }
                            state.updateAssignments.add(new UpdateAssignment(col, val, null, guard));
                        }
                    }
                }
                case "setSql" -> {
                    DynamicGuard guard = activeGuard;
                    int idx = 0;
                    if (args.length >= 2 && isBooleanArg(args[0])) {
                        guard = combineConditionArg(args[0], activeGuard);
                        idx = 1;
                    }
                    if (idx < args.length) {
                        String sql = resolveStringLiteral(args[idx]);
                        if (sql != null) {
                            state.updateAssignments.add(new UpdateAssignment("", null, sql, guard));
                        } else {
                            warn("Dynamic .setSql(...) could not be statically resolved.", true);
                        }
                    }
                }
                case "setIncrBy", "setDecrBy" -> {
                    String sign = "setIncrBy".equals(name) ? " + " : " - ";
                    DynamicGuard guard = activeGuard;
                    int idx = 0;
                    if (args.length >= 3 && isBooleanArg(args[0])) {
                        guard = combineConditionArg(args[0], activeGuard);
                        idx = 1;
                    }
                    if (idx + 1 < args.length) {
                        String col = resolveColumnArg(args[idx], state);
                        if (col != null) {
                            ValueExpr val = resolveValueExpr(args[idx + 1], col);
                            String rhs = val instanceof ValueExpr.Literal lit
                                ? lit.sqlLiteral()
                                : (val instanceof ValueExpr.Variable v ? "#{" + v.name() + "}" : "1");
                            state.updateAssignments.add(new UpdateAssignment(col, null, col + " = " + col + sign + rhs, guard));
                        }
                    }
                }
                case "lambda" -> {
                    // QueryWrapper.lambda() / UpdateWrapper.lambda() transitions to LambdaWrapper; keep state!
                }
                default -> warn("Unrecognized Wrapper method skipped: ." + name + "(...)", true);
            }
        }

        private void handleComparisonStep(@NotNull CompareOp op,
                                          @NotNull PsiExpression[] args,
                                          boolean ifPresent,
                                          @NotNull WrapperState state,
                                          @NotNull DynamicGuard activeGuard) {
            DynamicGuard guard = activeGuard;
            int colIdx = 0;
            if (!ifPresent && args.length == 3) {
                guard = combineConditionArg(args[0], activeGuard);
                colIdx = 1;
            } else if (args.length != 2) {
                warn("Unexpected argument count (" + args.length + ") for comparison predicate.", true);
                return;
            }
            String col = resolveColumnArg(args[colIdx], state);
            if (col == null) {
                warn("Could not resolve column argument: " + summarizeExpr(args[colIdx]), true);
                return;
            }
            PsiExpression valExpr = args[colIdx + 1];
            ValueExpr resolvedVal = resolveValueExpr(valExpr, col);
            if (ifPresent && resolvedVal instanceof ValueExpr.Variable var) {
                guard = DynamicGuard.And.combine(guard, buildIfPresentGuard(var, valExpr.getType()));
            }
            state.currentAndGroup.add(new ConditionNode.Comparison(col, op, resolvedVal, guard));
        }

        private void handleInStep(@NotNull PsiExpression[] args,
                                  boolean negated,
                                  boolean ifPresent,
                                  @NotNull WrapperState state,
                                  @NotNull DynamicGuard activeGuard) {
            if (args.length < 2) {
                return;
            }
            DynamicGuard guard = activeGuard;
            int colIdx = 0;
            if (!ifPresent && args.length >= 3 && isBooleanArg(args[0])) {
                guard = combineConditionArg(args[0], activeGuard);
                colIdx = 1;
            }
            String col = resolveColumnArg(args[colIdx], state);
            if (col == null) {
                warn("Could not resolve column in IN predicate: " + summarizeExpr(args[colIdx]), true);
                return;
            }
            ValueExpr value;
            if (args.length - (colIdx + 1) > 1) {
                // Varargs: .in(DO::getStatus, "MATCH", "GAIN", "NOT_MATCH")
                List<String> literals = new ArrayList<>();
                boolean allLiterals = true;
                for (int i = colIdx + 1; i < args.length; i++) {
                    ValueExpr item = resolveValueExpr(args[i], col + i);
                    if (item instanceof ValueExpr.Literal lit) {
                        literals.add(lit.sqlLiteral());
                    } else {
                        allLiterals = false;
                        break;
                    }
                }
                if (allLiterals) {
                    value = new ValueExpr.LiteralList(literals);
                } else {
                    value = registerCollectionVariable(col + "List", null, null);
                    warn("Mixed varargs in IN(" + col + ", ...) degraded to collection variable.", true);
                }
            } else {
                PsiExpression collectionArg = args[colIdx + 1];
                value = resolveValueExpr(collectionArg, col + "List");
                if (value instanceof ValueExpr.Variable v) {
                    // Ensure collection type hint is recorded for foreach rendering
                    javaTypeHints.put(v.name(), SqlVariableType.COLLECTION);
                    if (ifPresent) {
                        guard = DynamicGuard.And.combine(guard, new DynamicGuard.NotEmptyCollection(v.name()));
                    }
                }
            }
            state.currentAndGroup.add(new ConditionNode.In(col, negated, value, guard));
        }

        private void handleBetweenStep(@NotNull PsiExpression[] args,
                                       boolean negated,
                                       boolean ifPresent,
                                       @NotNull WrapperState state,
                                       @NotNull DynamicGuard activeGuard) {
            DynamicGuard guard = activeGuard;
            int colIdx = 0;
            if (!ifPresent && args.length == 4 && isBooleanArg(args[0])) {
                guard = combineConditionArg(args[0], activeGuard);
                colIdx = 1;
            }
            if (colIdx >= args.length) {
                return;
            }
            String col = resolveColumnArg(args[colIdx], state);
            if (col == null) {
                warn("Could not resolve column in BETWEEN predicate.", true);
                return;
            }
            int remaining = args.length - (colIdx + 1);
            if (remaining == 1 && ifPresent) {
                // Yudao 2-arg array/range overload: betweenIfPresent(DO::getCreateTime, reqVO.getCreateTime())
                PsiExpression rangeArg = args[colIdx + 1];
                String baseName = extractCleanVarBaseName(rangeArg, col);
                PsiType elemPsiType = extractComponentType(rangeArg.getType());
                ValueExpr.Variable startVar = createVariableWithType(baseName + "Start", elemPsiType);
                ValueExpr.Variable endVar = createVariableWithType(baseName + "End", elemPsiType);
                state.currentAndGroup.add(new ConditionNode.Between(col, negated, startVar, endVar, true, guard));
                return;
            }
            if (remaining >= 2) {
                ValueExpr start = resolveValueExpr(args[colIdx + 1], col + "Start");
                ValueExpr end = resolveValueExpr(args[colIdx + 2], col + "End");
                state.currentAndGroup.add(new ConditionNode.Between(col, negated, start, end, ifPresent, guard));
            }
        }

        private void handleNestedGroupStep(@NotNull Combinator combinator,
                                           @NotNull PsiExpression[] args,
                                           @NotNull WrapperState state,
                                           @NotNull DynamicGuard activeGuard) {
            DynamicGuard guard = activeGuard;
            PsiExpression consumerArg = null;
            if (args.length == 1) {
                consumerArg = unwrapParens(args[0]);
            } else if (args.length == 2) {
                guard = combineConditionArg(args[0], activeGuard);
                consumerArg = unwrapParens(args[1]);
            }
            if (!(consumerArg instanceof PsiLambdaExpression lambda)) {
                warn("Could not parse non-lambda argument in ." + combinator.name().toLowerCase(Locale.ROOT) + "(...).", true);
                return;
            }
            PsiParameter[] lambdaParams = lambda.getParameterList().getParameters();
            WrapperState nestedState = new WrapperState();
            nestedState.explicitEntityClass = state.explicitEntityClass;
            String lambdaParamName = lambdaParams.length > 0 ? lambdaParams[0].getName() : null;
            WrapperState prevShadow = lambdaParamName != null ? wrapperVars.put(lambdaParamName, nestedState) : null;
            try {
                PsiElement lambdaBody = lambda.getBody();
                if (lambdaBody instanceof PsiExpression bodyExpr) {
                    parseWrapperExpression(bodyExpr, nestedState, DynamicGuard.ALWAYS);
                } else if (lambdaBody instanceof PsiCodeBlock bodyBlock) {
                    analyzeBlock(bodyBlock, DynamicGuard.ALWAYS, false);
                }
            } finally {
                if (lambdaParamName != null) {
                    if (prevShadow != null) {
                        wrapperVars.put(lambdaParamName, prevShadow);
                    } else {
                        wrapperVars.remove(lambdaParamName);
                    }
                }
            }
            List<ConditionNode> children = nestedState.buildConditions();
            if (!children.isEmpty()) {
                // If nested block had an internal flat OR, preserve it; otherwise group with AND
                if (children.size() == 1 && children.get(0) instanceof ConditionNode.LogicalGroup innerGroup) {
                    state.currentAndGroup.add(new ConditionNode.LogicalGroup(
                        innerGroup.combinator(),
                        innerGroup.children(),
                        DynamicGuard.And.combine(guard, innerGroup.guard())
                    ));
                } else {
                    state.currentAndGroup.add(new ConditionNode.LogicalGroup(Combinator.AND, children, guard));
                }
                if (combinator == Combinator.OR) {
                    // MyBatis-Plus .or(w -> ...) joins the parenthesized group with OR to previous conditions!
                    ConditionNode lastAdded = state.currentAndGroup.remove(state.currentAndGroup.size() - 1);
                    state.recordFlatOr();
                    state.currentAndGroup.add(lastAdded);
                }
            }
        }

        private @Nullable String resolveColumnArg(@NotNull PsiExpression rawArg, @NotNull WrapperState state) {
            PsiExpression arg = unwrapParens(rawArg);
            if (arg == null) {
                return null;
            }
            // 1. Method reference: StocktakingResultDetailDO::getTaskNo / DO::isDeleted
            if (arg instanceof PsiMethodReferenceExpression methodRef) {
                String refName = methodRef.getReferenceName();
                if (refName == null || refName.isBlank()) {
                    return null;
                }
                PsiElement qualifier = methodRef.getQualifier();
                if (qualifier instanceof PsiExpression qExpr) {
                    PsiClass refClass = resolveClassFromType(qExpr.getType());
                    if (refClass != null) {
                        state.explicitEntityClass = refClass;
                        noteEntityClass(refClass);
                    }
                } else if (qualifier != null && qualifier.getReference() != null) {
                    PsiElement resolved = qualifier.getReference().resolve();
                    if (resolved instanceof PsiClass cls) {
                        state.explicitEntityClass = cls;
                        noteEntityClass(cls);
                    }
                }
                String prop = EntityMetadataResolver.extractPropertyNameFromAccessor(refName);
                return entityMeta().resolveColumnForProperty(prop);
            }
            // 2. String literal / constant for QueryWrapper / UpdateWrapper: "task_no"
            String strVal = resolveStringLiteral(arg);
            if (strVal != null && !strVal.isBlank()) {
                return strVal.trim();
            }
            return null;
        }

        private @NotNull ValueExpr resolveValueExpr(@NotNull PsiExpression rawExpr, @NotNull String fallbackHint) {
            PsiExpression expr = unwrapParens(rawExpr);
            if (expr == null) {
                return new ValueExpr.Literal("NULL");
            }
            // 1. Direct literal (including unary -1 / +1)
            ValueExpr literal = tryResolveStaticLiteral(expr);
            if (literal != null) {
                return literal;
            }
            // 2. Static literal list / array (List.of("A", "B"), Arrays.asList(...), new String[]{...})
            ValueExpr.LiteralList litList = tryResolveStaticLiteralList(expr);
            if (litList != null) {
                return litList;
            }
            // 3. Direct method parameter
            if (expr instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                String name = ref.getReferenceName();
                if (name != null && paramsByName.containsKey(name)) {
                    PsiParameter param = paramsByName.get(name);
                    String sqlName = paramSqlNames.getOrDefault(name, name);
                    return createVariableWithType(sqlName, param.getType());
                }
                if (name != null && simpleLocalVars.containsKey(name)) {
                    return resolveValueExpr(simpleLocalVars.get(name), name);
                }
            }
            // 4. Getter chain on method parameter (e.g. reqVO.getTaskNo(), reqVO.getFilter().getStatus())
            String getterPath = tryResolveParamGetterPath(expr);
            if (getterPath != null) {
                return createVariableWithType(getterPath, expr.getType());
            }
            // 5. Enum constant / enum getter (e.g. StatusEnum.ENABLE.getCode(), StatusEnum.ENABLE.name())
            ValueExpr enumLit = tryResolveEnumValue(expr);
            if (enumLit != null) {
                return enumLit;
            }
            // 6. Static final constant field
            ValueExpr constField = tryResolveConstantField(expr);
            if (constField != null) {
                return constField;
            }
            // 7. Degrade unresolvable expression to an editable variable placeholder + warning
            String synthName = allocateSyntheticVarName(fallbackHint);
            warn("Expression '" + summarizeExpr(expr) + "' could not be statically evaluated; exposed as variable #{" + synthName + "}.", true);
            return createVariableWithType(synthName, expr.getType());
        }

        private @Nullable ValueExpr tryResolveStaticLiteral(@NotNull PsiExpression expr) {
            if (expr instanceof PsiLiteralExpression lit) {
                return formatJavaObjectAsLiteral(lit.getValue());
            }
            if (expr instanceof PsiPrefixExpression prefix) {
                IElementType op = prefix.getOperationTokenType();
                PsiExpression operand = unwrapParens(prefix.getOperand());
                if ((op == JavaTokenType.MINUS || op == JavaTokenType.PLUS) && operand instanceof PsiLiteralExpression lit) {
                    Object val = lit.getValue();
                    if (val instanceof Number) {
                        return new ValueExpr.Literal((op == JavaTokenType.MINUS ? "-" : "") + val);
                    }
                }
            }
            return null;
        }

        private @Nullable ValueExpr.LiteralList tryResolveStaticLiteralList(@NotNull PsiExpression expr) {
            if (expr instanceof PsiMethodCallExpression call) {
                String methodName = call.getMethodExpression().getReferenceName();
                if (methodName != null && LIST_FACTORY_METHODS.contains(methodName)) {
                    PsiExpression[] args = call.getArgumentList().getExpressions();
                    List<String> out = new ArrayList<>();
                    for (PsiExpression arg : args) {
                        ValueExpr item = tryResolveStaticAny(arg);
                        if (item instanceof ValueExpr.Literal lit) {
                            out.add(lit.sqlLiteral());
                        } else {
                            return null;
                        }
                    }
                    return new ValueExpr.LiteralList(out);
                }
                if ("emptyList".equals(methodName) || "emptySet".equals(methodName)) {
                    return new ValueExpr.LiteralList(List.of());
                }
            }
            if (expr instanceof PsiNewExpression newExpr && newExpr.getArrayInitializer() != null) {
                return resolveArrayInitializerLiterals(newExpr.getArrayInitializer());
            }
            if (expr instanceof PsiArrayInitializerExpression arrayInit) {
                return resolveArrayInitializerLiterals(arrayInit);
            }
            return null;
        }

        private @Nullable ValueExpr.LiteralList resolveArrayInitializerLiterals(@NotNull PsiArrayInitializerExpression init) {
            List<String> out = new ArrayList<>();
            for (PsiExpression elem : init.getInitializers()) {
                ValueExpr item = tryResolveStaticAny(elem);
                if (item instanceof ValueExpr.Literal lit) {
                    out.add(lit.sqlLiteral());
                } else {
                    return null;
                }
            }
            return new ValueExpr.LiteralList(out);
        }

        private @Nullable ValueExpr tryResolveStaticAny(@NotNull PsiExpression raw) {
            PsiExpression expr = unwrapParens(raw);
            if (expr == null) {
                return null;
            }
            ValueExpr lit = tryResolveStaticLiteral(expr);
            if (lit != null) {
                return lit;
            }
            ValueExpr enumVal = tryResolveEnumValue(expr);
            if (enumVal != null) {
                return enumVal;
            }
            return tryResolveConstantField(expr);
        }

        private @Nullable ValueExpr tryResolveConstantField(@NotNull PsiExpression expr) {
            if (!(expr instanceof PsiReferenceExpression ref)) {
                return null;
            }
            PsiElement resolved = ref.resolve();
            if (!(resolved instanceof PsiField field)) {
                return null;
            }
            if (!field.hasModifierProperty(PsiModifier.STATIC) || !field.hasModifierProperty(PsiModifier.FINAL)) {
                return null;
            }
            try {
                PsiConstantEvaluationHelper helper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
                Object val = helper.computeConstantExpression(expr);
                if (val != null) {
                    return formatJavaObjectAsLiteral(val);
                }
            } catch (RuntimeException ignored) {
                // Fallback to initializer
            }
            PsiExpression init = unwrapParens(field.getInitializer());
            return init != null ? tryResolveStaticLiteral(init) : null;
        }

        private @Nullable ValueExpr tryResolveEnumValue(@NotNull PsiExpression expr) {
            // Direct enum constant reference (e.g. StatusEnum.ENABLE)
            if (expr instanceof PsiReferenceExpression ref) {
                PsiElement resolved = ref.resolve();
                if (resolved instanceof PsiEnumConstant enumConst) {
                    return formatJavaObjectAsLiteral(enumConst.getName());
                }
                return null;
            }
            // Enum getter call (e.g. StatusEnum.ENABLE.getStatus(), StatusEnum.ENABLE.name(), .ordinal())
            if (!(expr instanceof PsiMethodCallExpression call)) {
                return null;
            }
            if (call.getArgumentList().getExpressionCount() != 0) {
                return null;
            }
            PsiExpression qual = unwrapParens(call.getMethodExpression().getQualifierExpression());
            if (!(qual instanceof PsiReferenceExpression qualRef)) {
                return null;
            }
            PsiElement resolvedQual = qualRef.resolve();
            if (!(resolvedQual instanceof PsiEnumConstant enumConst)) {
                return null;
            }
            String getterName = call.getMethodExpression().getReferenceName();
            if (getterName == null) {
                return null;
            }
            if ("name".equals(getterName)) {
                return formatJavaObjectAsLiteral(enumConst.getName());
            }
            if ("ordinal".equals(getterName)) {
                PsiClass enumClass = enumConst.getContainingClass();
                if (enumClass != null) {
                    int idx = 0;
                    for (PsiField f : enumClass.getFields()) {
                        if (f instanceof PsiEnumConstant ec) {
                            if (ec.equals(enumConst)) {
                                return new ValueExpr.Literal(String.valueOf(idx));
                            }
                            idx++;
                        }
                    }
                }
                return null;
            }

            // Map getter name (getCode / getStatus / getValue) -> field index in enum constructor
            PsiExpressionList constArgs = enumConst.getArgumentList();
            if (constArgs == null || constArgs.getExpressionCount() == 0) {
                return null;
            }
            PsiClass enumClass = enumConst.getContainingClass();
            if (enumClass == null) {
                return null;
            }
            String targetField = resolveEnumGetterFieldName(enumClass, getterName);
            int argIndex = resolveEnumConstructorArgIndex(enumClass, targetField, constArgs.getExpressionCount());
            if (argIndex >= 0 && argIndex < constArgs.getExpressionCount()) {
                return tryResolveStaticAny(constArgs.getExpressions()[argIndex]);
            }
            return null;
        }

        private @NotNull String resolveEnumGetterFieldName(@NotNull PsiClass enumClass, @NotNull String getterName) {
            for (PsiMethod m : enumClass.findMethodsByName(getterName, false)) {
                if (m.getParameterList().getParametersCount() == 0 && m.getBody() != null) {
                    for (PsiStatement st : m.getBody().getStatements()) {
                        if (st instanceof PsiReturnStatement ret && ret.getReturnValue() instanceof PsiReferenceExpression ref) {
                            String fieldName = ref.getReferenceName();
                            if (fieldName != null && !fieldName.isBlank()) {
                                return fieldName;
                            }
                        }
                    }
                }
            }
            return EntityMetadataResolver.extractPropertyNameFromAccessor(getterName);
        }

        private int resolveEnumConstructorArgIndex(@NotNull PsiClass enumClass,
                                                   @NotNull String fieldName,
                                                   int argCount) {
            // 1. Check explicit constructors matching argCount
            for (PsiMethod ctor : enumClass.getConstructors()) {
                PsiParameter[] params = ctor.getParameterList().getParameters();
                if (params.length != argCount) {
                    continue;
                }
                for (int i = 0; i < params.length; i++) {
                    if (fieldName.equals(params[i].getName())) {
                        return i;
                    }
                }
            }
            // 2. Fallback for Lombok @AllArgsConstructor: match order of non-static instance fields
            int idx = 0;
            for (PsiField field : enumClass.getFields()) {
                if (field instanceof PsiEnumConstant || field.hasModifierProperty(PsiModifier.STATIC)) {
                    continue;
                }
                if (fieldName.equals(field.getName())) {
                    return idx < argCount ? idx : -1;
                }
                idx++;
            }
            return -1;
        }

        private @Nullable String tryResolveParamGetterPath(@NotNull PsiExpression rawExpr) {
            PsiExpression expr = unwrapParens(rawExpr);
            if (!(expr instanceof PsiMethodCallExpression call)) {
                return null;
            }
            List<String> segments = new ArrayList<>();
            PsiExpression current = call;
            while (current instanceof PsiMethodCallExpression c) {
                if (c.getArgumentList().getExpressionCount() != 0) {
                    return null;
                }
                String mName = c.getMethodExpression().getReferenceName();
                if (mName == null || (!mName.startsWith("get") && !mName.startsWith("is"))) {
                    return null;
                }
                segments.add(EntityMetadataResolver.extractPropertyNameFromAccessor(mName));
                current = unwrapParens(c.getMethodExpression().getQualifierExpression());
            }
            if (!(current instanceof PsiReferenceExpression rootRef) || rootRef.getQualifierExpression() != null) {
                return null;
            }
            String rootName = rootRef.getReferenceName();
            if (rootName == null) {
                return null;
            }
            if (paramsByName.containsKey(rootName)) {
                String sqlRoot = paramSqlNames.getOrDefault(rootName, rootName);
                Collections.reverse(segments);
                return sqlRoot + "." + String.join(".", segments);
            }
            if (simpleLocalVars.containsKey(rootName)) {
                PsiExpression aliased = simpleLocalVars.get(rootName);
                String aliasedPath = tryResolveParamGetterPath(aliased);
                if (aliasedPath != null) {
                    Collections.reverse(segments);
                    return aliasedPath + "." + String.join(".", segments);
                }
            }
            return null;
        }

        private @NotNull ValueExpr.Variable createVariableWithType(@NotNull String varName, @Nullable PsiType psiType) {
            SqlVariableType mapped = null;
            SqlVariableType elemType = null;
            String display = null;
            if (psiType != null) {
                display = psiType.getPresentableText();
                if (display != null && !display.isBlank()) {
                    javaTypeDisplayNames.putIfAbsent(varName, display);
                }
                mapped = SqlVariableType.fromJavaTypeName(psiType.getCanonicalText());
                if (mapped != null) {
                    javaTypeHints.putIfAbsent(varName, mapped);
                }
                PsiType comp = extractComponentType(psiType);
                if (comp != null) {
                    mapped = SqlVariableType.COLLECTION;
                    javaTypeHints.put(varName, SqlVariableType.COLLECTION);
                    elemType = SqlVariableType.fromJavaTypeName(comp.getCanonicalText());
                    if (elemType != null) {
                        collectionElementHints.putIfAbsent(varName, elemType);
                    }
                }
            }
            return new ValueExpr.Variable(varName, mapped, elemType, display);
        }

        private @NotNull ValueExpr.Variable registerCollectionVariable(@NotNull String baseName,
                                                                       @Nullable SqlVariableType elemType,
                                                                       @Nullable String display) {
            String name = allocateSyntheticVarName(baseName);
            javaTypeHints.put(name, SqlVariableType.COLLECTION);
            if (elemType != null) {
                collectionElementHints.put(name, elemType);
            }
            if (display != null) {
                javaTypeDisplayNames.put(name, display);
            }
            return new ValueExpr.Variable(name, SqlVariableType.COLLECTION, elemType, display);
        }

        private @NotNull DynamicGuard buildIfPresentGuard(@NotNull ValueExpr.Variable var, @Nullable PsiType psiType) {
            SqlVariableType effective = var.typeHint() != null ? var.typeHint() : javaTypeHints.get(var.name());
            if (effective == SqlVariableType.COLLECTION) {
                return new DynamicGuard.NotEmptyCollection(var.name());
            }
            if (effective == SqlVariableType.STRING
                || (psiType != null && "java.lang.String".equals(psiType.getCanonicalText()))) {
                return new DynamicGuard.NotBlank(var.name());
            }
            return new DynamicGuard.NotNull(var.name());
        }

        private @NotNull DynamicGuard combineConditionArg(@NotNull PsiExpression condArg,
                                                          @NotNull DynamicGuard activeGuard) {
            DynamicGuard parsed = parseConditionToGuard(condArg, false);
            return DynamicGuard.And.combine(activeGuard, parsed);
        }

        private @NotNull DynamicGuard parseConditionToGuard(@NotNull PsiExpression rawCond, boolean negated) {
            PsiExpression cond = unwrapParens(rawCond);
            if (cond == null) {
                return DynamicGuard.ALWAYS;
            }
            if (cond instanceof PsiPrefixExpression prefix && prefix.getOperationTokenType() == JavaTokenType.EXCL) {
                PsiExpression inner = unwrapParens(prefix.getOperand());
                return inner != null ? parseConditionToGuard(inner, !negated) : DynamicGuard.ALWAYS;
            }
            if (cond instanceof PsiLiteralExpression lit && lit.getValue() instanceof Boolean b) {
                boolean effective = negated ? !b : b;
                return effective ? DynamicGuard.ALWAYS : new DynamicGuard.CustomOgnl("false");
            }
            if (cond instanceof PsiBinaryExpression bin) {
                IElementType op = bin.getOperationTokenType();
                PsiExpression left = unwrapParens(bin.getLOperand());
                PsiExpression right = unwrapParens(bin.getROperand());
                if (left == null || right == null) {
                    return DynamicGuard.ALWAYS;
                }
                if (op == JavaTokenType.ANDAND && !negated) {
                    return DynamicGuard.And.combine(
                        parseConditionToGuard(left, false),
                        parseConditionToGuard(right, false)
                    );
                }
                if (op == JavaTokenType.OROR && negated) {
                    return DynamicGuard.And.combine(
                        parseConditionToGuard(left, true),
                        parseConditionToGuard(right, true)
                    );
                }
                if (op == JavaTokenType.NE || op == JavaTokenType.EQ) {
                    boolean isNotEqual = (op == JavaTokenType.NE) ^ negated;
                    if (isNullLiteral(right)) {
                        String var = resolveGuardTargetVar(left);
                        if (var != null) {
                            return isNotEqual
                                ? new DynamicGuard.NotNull(var)
                                : new DynamicGuard.CustomOgnl(var + " == null");
                        }
                    } else if (isNullLiteral(left)) {
                        String var = resolveGuardTargetVar(right);
                        if (var != null) {
                            return isNotEqual
                                ? new DynamicGuard.NotNull(var)
                                : new DynamicGuard.CustomOgnl(var + " == null");
                        }
                    }
                    String var = resolveGuardTargetVar(left);
                    ValueExpr rhsLit = tryResolveStaticAny(right);
                    if (var != null && rhsLit instanceof ValueExpr.Literal lit) {
                        return new DynamicGuard.CustomOgnl(var + (isNotEqual ? " != " : " == ") + lit.sqlLiteral());
                    }
                }
            }
            if (cond instanceof PsiMethodCallExpression call) {
                String mName = call.getMethodExpression().getReferenceName();
                PsiExpression[] args = call.getArgumentList().getExpressions();
                if (mName != null && args.length == 1) {
                    String var = resolveGuardTargetVar(args[0]);
                    if (var != null) {
                        return switch (mName) {
                            case "isNotBlank", "hasText", "hasLength" -> negated
                                ? new DynamicGuard.CustomOgnl(var + " == null or " + var + " == ''")
                                : new DynamicGuard.NotBlank(var);
                            case "isBlank" -> negated
                                ? new DynamicGuard.NotBlank(var)
                                : new DynamicGuard.CustomOgnl(var + " == null or " + var + " == ''");
                            case "isNotEmpty" -> {
                                boolean isStr = isStringExpression(args[0]);
                                if (negated) {
                                    yield new DynamicGuard.CustomOgnl(isStr
                                        ? var + " == null or " + var + " == ''"
                                        : var + " == null or " + var + ".size() == 0");
                                }
                                yield isStr ? new DynamicGuard.NotBlank(var) : new DynamicGuard.NotEmptyCollection(var);
                            }
                            case "isEmpty" -> {
                                boolean isStr = isStringExpression(args[0]);
                                if (negated) {
                                    yield isStr ? new DynamicGuard.NotBlank(var) : new DynamicGuard.NotEmptyCollection(var);
                                }
                                yield new DynamicGuard.CustomOgnl(isStr
                                    ? var + " == null or " + var + " == ''"
                                    : var + " == null or " + var + ".size() == 0");
                            }
                            case "nonNull", "isNotNull" -> negated
                                ? new DynamicGuard.CustomOgnl(var + " == null")
                                : new DynamicGuard.NotNull(var);
                            case "isNull" -> negated
                                ? new DynamicGuard.NotNull(var)
                                : new DynamicGuard.CustomOgnl(var + " == null");
                            default -> DynamicGuard.ALWAYS;
                        };
                    }
                }
                // Instance call: !list.isEmpty() / Boolean.TRUE.equals(flag)
                if (mName != null && args.length == 0) {
                    PsiExpression qual = unwrapParens(call.getMethodExpression().getQualifierExpression());
                    String var = qual != null ? resolveGuardTargetVar(qual) : null;
                    if (var != null) {
                        if ("isEmpty".equals(mName) || "isBlank".equals(mName)) {
                            boolean isStr = isStringExpression(qual);
                            if (negated) {
                                return isStr ? new DynamicGuard.NotBlank(var) : new DynamicGuard.NotEmptyCollection(var);
                            }
                            return new DynamicGuard.CustomOgnl(isStr
                                ? var + " == null or " + var + " == ''"
                                : var + " == null or " + var + ".size() == 0");
                        }
                    }
                }
                if ("equals".equals(mName) && args.length == 1) {
                    PsiExpression qual = unwrapParens(call.getMethodExpression().getQualifierExpression());
                    if (qual != null) {
                        ValueExpr leftLit = tryResolveStaticAny(qual);
                        String rightVar = resolveGuardTargetVar(args[0]);
                        if (leftLit instanceof ValueExpr.Literal lit && rightVar != null) {
                            return new DynamicGuard.CustomOgnl(rightVar + (negated ? " != " : " == ") + lit.sqlLiteral());
                        }
                        String leftVar = resolveGuardTargetVar(qual);
                        ValueExpr rightLit = tryResolveStaticAny(args[0]);
                        if (leftVar != null && rightLit instanceof ValueExpr.Literal lit) {
                            return new DynamicGuard.CustomOgnl(leftVar + (negated ? " != " : " == ") + lit.sqlLiteral());
                        }
                    }
                }
            }
            // Direct boolean parameter or getter: if (onlyActive) / if (reqVO.getEnabled())
            String boolVar = resolveGuardTargetVar(cond);
            if (boolVar != null) {
                return new DynamicGuard.CustomOgnl(boolVar + (negated ? " == false" : " == true"));
            }
            return DynamicGuard.ALWAYS;
        }

        private @Nullable String resolveGuardTargetVar(@NotNull PsiExpression raw) {
            PsiExpression expr = unwrapParens(raw);
            if (expr == null) {
                return null;
            }
            if (expr instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
                String name = ref.getReferenceName();
                if (name != null && paramsByName.containsKey(name)) {
                    PsiParameter p = paramsByName.get(name);
                    String sqlName = paramSqlNames.getOrDefault(name, name);
                    createVariableWithType(sqlName, p.getType());
                    return sqlName;
                }
                if (name != null && simpleLocalVars.containsKey(name)) {
                    return resolveGuardTargetVar(simpleLocalVars.get(name));
                }
            }
            String getterPath = tryResolveParamGetterPath(expr);
            if (getterPath != null) {
                createVariableWithType(getterPath, expr.getType());
                return getterPath;
            }
            return null;
        }

        private boolean isStringExpression(@NotNull PsiExpression expr) {
            PsiType type = expr.getType();
            return type != null && "java.lang.String".equals(type.getCanonicalText());
        }

        private @NotNull String resolvePrimaryKeyColumn() {
            String pk = entityMeta().primaryKeyColumn();
            return pk != null && !pk.isBlank() ? pk : "id";
        }

        private @NotNull String resolvePrimaryKeyProperty() {
            EntityMetadata meta = entityMeta();
            String pk = meta.primaryKeyColumn();
            if (pk != null) {
                for (Map.Entry<String, String> entry : meta.propertyToColumn().entrySet()) {
                    if (pk.equals(entry.getValue())) {
                        return entry.getKey();
                    }
                }
            }
            return "id";
        }

        private @NotNull String resolveVarDisplayName(@Nullable String javaVarName) {
            if (javaVarName == null) {
                return "entity";
            }
            return paramSqlNames.getOrDefault(javaVarName, javaVarName);
        }

        private @NotNull String extractCleanVarBaseName(@NotNull PsiExpression raw, @NotNull String fallbackCol) {
            String getterPath = tryResolveParamGetterPath(raw);
            if (getterPath != null) {
                return getterPath;
            }
            PsiExpression expr = unwrapParens(raw);
            if (expr instanceof PsiReferenceExpression ref && ref.getReferenceName() != null) {
                String name = ref.getReferenceName();
                return paramSqlNames.getOrDefault(name, name);
            }
            return fallbackCol;
        }

        private @NotNull String allocateSyntheticVarName(@NotNull String hint) {
            String clean = hint.replaceAll("[^A-Za-z0-9_]", "");
            if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) {
                clean = "param";
            }
            String candidate = clean;
            int idx = 2;
            while (syntheticVarNames.contains(candidate) || paramSqlNames.containsValue(candidate)) {
                candidate = clean + idx;
                idx++;
            }
            syntheticVarNames.add(candidate);
            return candidate;
        }

        private @Nullable PsiType extractComponentType(@Nullable PsiType type) {
            if (type == null) {
                return null;
            }
            if (type instanceof PsiArrayType arrayType) {
                return arrayType.getComponentType();
            }
            if (type instanceof PsiClassType classType) {
                PsiClassType.ClassResolveResult res = classType.resolveGenerics();
                PsiClass cls = res.getElement();
                if (cls != null) {
                    JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
                    PsiClass iterable = facade.findClass("java.lang.Iterable", GlobalSearchScope.allScope(project));
                    if (iterable != null
                        && (cls.isEquivalentTo(iterable) || cls.isInheritor(iterable, true))
                        && iterable.getTypeParameters().length > 0) {
                        PsiSubstitutor sub = TypeConversionUtil.getSuperClassSubstitutor(iterable, cls, res.getSubstitutor());
                        return sub.substitute(iterable.getTypeParameters()[0]);
                    }
                }
                SqlVariableType mapped = SqlVariableType.fromJavaTypeName(classType.getCanonicalText());
                if (mapped == SqlVariableType.COLLECTION && classType.getParameters().length == 1) {
                    return classType.getParameters()[0];
                }
            }
            return null;
        }

        private @NotNull Optional<WrapperSqlIr> buildIr() {
            if (terminalResult == null) {
                return Optional.empty();
            }
            WrapperState ws = terminalResult.wrapperState();
            noteEntityClass(ws.explicitEntityClass);
            EntityMetadata meta = entityMeta();
            PsiFile file = method.getContainingFile();
            VirtualFile vf = file != null ? file.getVirtualFile() : null;
            LogicDeleteConfig logicDeleteConfig = LogicDeleteResolver.resolve(project, meta, vf);

            String namespace = mapperClass.getQualifiedName();
            if (namespace == null || namespace.isBlank()) {
                namespace = mapperClass.getName() != null ? mapperClass.getName() : "";
            }
            String filePath = vf != null ? vf.getPath() : (file != null ? file.getName() : null);

            return Optional.of(new WrapperSqlIr(
                namespace,
                method.getName(),
                filePath,
                terminalResult.operation(),
                meta.tableName(),
                meta.columns(),
                ws.explicitSelectColumns,
                terminalResult.distinct(),
                ws.updateAssignments,
                ws.buildConditions(),
                ws.groupByColumns,
                ws.havingSql,
                ws.orderByItems,
                ws.limit,
                ws.rawLastSql,
                logicDeleteConfig,
                javaTypeHints,
                collectionElementHints,
                javaTypeDisplayNames,
                warnings,
                hasUnsupportedLogic
            ));
        }
    }

    private static @NotNull String resolveParamSqlName(@NotNull PsiParameter param) {
        for (PsiAnnotation ann : param.getAnnotations()) {
            String qName = ann.getQualifiedName();
            boolean isParamAnn = Annotation.PARAM.getQualifiedName().equals(qName)
                || (qName == null && ann.getNameReferenceElement() != null
                    && "Param".equals(ann.getNameReferenceElement().getReferenceName()));
            if (isParamAnn) {
                String val = EntityMetadataResolver.readStringAttribute(ann, "value");
                if (val != null && !val.isBlank()) {
                    return val.trim();
                }
            }
        }
        return param.getName();
    }

    private static @NotNull List<PsiMethodCallExpression> collectCallChain(@NotNull PsiMethodCallExpression outer) {
        List<PsiMethodCallExpression> chain = new ArrayList<>();
        PsiExpression current = outer;
        while (current instanceof PsiMethodCallExpression call) {
            chain.add(call);
            current = unwrapParens(call.getMethodExpression().getQualifierExpression());
        }
        Collections.reverse(chain);
        return chain;
    }

    private static @Nullable String findRootVariableName(@NotNull PsiMethodCallExpression call) {
        PsiExpression current = call;
        while (current instanceof PsiMethodCallExpression c) {
            current = unwrapParens(c.getMethodExpression().getQualifierExpression());
        }
        if (current instanceof PsiReferenceExpression ref && ref.getQualifierExpression() == null) {
            return ref.getReferenceName();
        }
        return null;
    }

    private static @Nullable PsiExpression unwrapParens(@Nullable PsiExpression expr) {
        PsiExpression current = expr;
        while (current != null) {
            if (current instanceof PsiParenthesizedExpression paren) {
                current = paren.getExpression();
            } else if (current instanceof PsiTypeCastExpression cast) {
                current = cast.getOperand();
            } else {
                break;
            }
        }
        return current;
    }

    private static boolean isNullLiteral(@Nullable PsiExpression expr) {
        return expr instanceof PsiLiteralExpression lit && "null".equals(lit.getText());
    }

    private static boolean isBooleanArg(@NotNull PsiExpression raw) {
        PsiExpression expr = unwrapParens(raw);
        if (expr == null) {
            return false;
        }
        PsiType type = expr.getType();
        if (type != null) {
            return PsiTypes.booleanType().equals(type) || "java.lang.Boolean".equals(type.getCanonicalText());
        }
        return expr instanceof PsiLiteralExpression lit && lit.getValue() instanceof Boolean;
    }

    private static boolean isWrapperOrNullArg(@NotNull PsiExpression raw) {
        PsiExpression expr = unwrapParens(raw);
        return expr == null || isNullLiteral(expr) || isWrapperType(expr.getType()) || isWrapperExpression(expr);
    }

    private static boolean isWrapperType(@Nullable PsiType type) {
        if (!(type instanceof PsiClassType classType)) {
            return false;
        }
        String text = classType.getPresentableText();
        return text.contains("Wrapper");
    }

    private static boolean isWrapperClass(@NotNull PsiClass cls) {
        String name = cls.getName();
        return name != null && name.contains("Wrapper");
    }

    private static boolean isWrapperExpression(@NotNull PsiExpression expr) {
        String text = expr.getText();
        return text.contains("Wrapper") || text.contains("Wrappers.");
    }

    private static @NotNull Optional<PsiClass> extractWrapperGenericEntity(@Nullable PsiType type) {
        if (!(type instanceof PsiClassType classType)) {
            return Optional.empty();
        }
        PsiType[] params = classType.getParameters();
        if (params.length >= 1) {
            PsiClass cls = resolveClassFromType(params[0]);
            if (cls != null && !"java.lang.Object".equals(cls.getQualifiedName())) {
                return Optional.of(cls);
            }
        }
        return Optional.empty();
    }

    private static @Nullable PsiClass resolveClassFromType(@Nullable PsiType type) {
        if (type instanceof PsiClassType classType) {
            return classType.resolve();
        }
        return null;
    }

    private static @Nullable String resolveStringLiteral(@NotNull PsiExpression raw) {
        PsiExpression expr = unwrapParens(raw);
        if (expr instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s) {
            return s;
        }
        if (expr instanceof PsiReferenceExpression ref) {
            PsiElement resolved = ref.resolve();
            if (resolved instanceof PsiField f && f.hasModifierProperty(PsiModifier.STATIC) && f.hasModifierProperty(PsiModifier.FINAL)) {
                PsiExpression init = unwrapParens(f.getInitializer());
                if (init instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s) {
                    return s;
                }
            }
        }
        return null;
    }

    private static boolean resolveBooleanLiteral(@NotNull PsiExpression raw, boolean fallback) {
        PsiExpression expr = unwrapParens(raw);
        if (expr instanceof PsiLiteralExpression lit && lit.getValue() instanceof Boolean b) {
            return b;
        }
        return fallback;
    }

    private static @Nullable ValueExpr formatJavaObjectAsLiteral(@Nullable Object value) {
        if (value == null) {
            return new ValueExpr.Literal("NULL");
        }
        if (value instanceof String s) {
            return new ValueExpr.Literal("'" + s.replace("'", "''") + "'");
        }
        if (value instanceof Character c) {
            return new ValueExpr.Literal("'" + String.valueOf(c).replace("'", "''") + "'");
        }
        if (value instanceof Boolean b) {
            return new ValueExpr.Literal(b ? "true" : "false");
        }
        if (value instanceof Number n) {
            return new ValueExpr.Literal(n.toString());
        }
        return null;
    }

    private static @NotNull String summarizeExpr(@NotNull PsiExpression expr) {
        String text = expr.getText().replaceAll("\\s+", " ").trim();
        return text.length() <= 60 ? text : text.substring(0, 57) + "...";
    }
}
