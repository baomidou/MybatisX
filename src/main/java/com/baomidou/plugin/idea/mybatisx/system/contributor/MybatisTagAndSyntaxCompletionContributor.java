package com.baomidou.plugin.idea.mybatisx.system.contributor;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.reference.ForeachCompletionSupport;
import com.baomidou.plugin.idea.mybatisx.reference.ForeachCompletionSupport.CollectionCandidate;
import com.baomidou.plugin.idea.mybatisx.reference.IfCompletionSupport;
import com.baomidou.plugin.idea.mybatisx.reference.IfCompletionSupport.ParamCandidate;
import com.baomidou.plugin.idea.mybatisx.reference.IfCompletionSupport.SqlClauseContext;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.IfTestTypeCategory;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.SqlSnippetTemplateConfig;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.codeInsight.template.Template;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.codeInsight.template.impl.ConstantNode;
import com.intellij.injected.editor.DocumentWindow;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.PlatformIcons;
import com.intellij.util.xml.DomUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Provides smart, configurable completion inside Mapper XML SQL bodies for:
 * <ul>
 *   <li>Type-aware {@code <if test="...">} snippets (with {@code WHERE}/{@code SET} context awareness)</li>
 *   <li>Smart {@code <include refid="..."/>} completion listing visible {@code <sql>} fragments with preview</li>
 *   <li>Configurable MyBatis dynamic tag &amp; SQL syntax template library with dialect filtering,
 *       context prioritization, parameter binding, and interactive Tab placeholders</li>
 * </ul>
 */
public class MybatisTagAndSyntaxCompletionContributor extends CompletionContributor {

    private static final Set<String> STATEMENT_TAGS = Set.of(
        "select", "insert", "update", "delete", "sql",
        "if", "where", "set", "trim", "when", "otherwise", "foreach", "choose"
    );
    private static final Pattern LIVE_VAR_PATTERN = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)(?::([^}]*))?}");
    private static final Pattern XML_COMMENT_PATTERN = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_TAG_PATTERN = Pattern.compile("<[^>]*>");
    private static final Pattern MAJOR_CLAUSE_PATTERN = Pattern.compile(
        "\\b(UNION\\s+ALL|ORDER\\s+BY|GROUP\\s+BY|SELECT|FROM|JOIN|WHERE|AND|OR|HAVING|UPDATE|SET|INSERT|INTO|VALUES|LIKE|IN|UNION)\\b",
        Pattern.CASE_INSENSITIVE
    );
    private static final int MAX_SQL_PREVIEW_LEN = 52;

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters, @NotNull CompletionResultSet result) {
        if (parameters.getCompletionType() != CompletionType.BASIC) {
            return;
        }
        Project project = parameters.getEditor().getProject();
        if (project == null || DumbService.isDumb(project)) {
            return;
        }
        SqlCompletionSettingsState settings = IfCompletionSupport.getSettings();
        if (!settings.isSmartTagCompletionEnabled()) {
            return;
        }

        PsiElement position = parameters.getOriginalPosition();
        if (position == null) {
            position = parameters.getPosition();
        }
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(project);
        PsiFile topLevelFile = manager.getTopLevelFile(position);
        if (!DomUtils.isMybatisFile(topLevelFile)) {
            return;
        }

        PsiFile containingFile = position.getContainingFile();
        CharSequence fileText = containingFile.getText();
        int caretOffset = parameters.getOffset();
        if (isInsidePlaceholder(fileText, caretOffset)) {
            return;
        }

        PrefixInfo prefixInfo = extractPrefix(fileText, caretOffset);
        if (prefixInfo == null) {
            return;
        }

        PsiElement xmlElement = resolveXmlElement(manager, topLevelFile, position, containingFile);
        if (xmlElement == null) {
            return;
        }
        int hostOffset = topLevelFile.equals(containingFile)
            ? caretOffset
            : manager.injectedToHost(position, caretOffset);
        PsiFile originalTopFile = topLevelFile.getOriginalFile();
        if (originalTopFile != topLevelFile && originalTopFile.getTextLength() > 0) {
            int lookupOffset = Math.max(0, Math.min(hostOffset - 1, originalTopFile.getTextLength() - 1));
            PsiElement originalAt = originalTopFile.findElementAt(lookupOffset);
            if (originalAt != null) {
                xmlElement = originalAt;
            }
        }
        if (PsiTreeUtil.getParentOfType(xmlElement, XmlAttributeValue.class, false) != null) {
            return;
        }

        XmlTag enclosingTag = PsiTreeUtil.getParentOfType(xmlElement, XmlTag.class, true);
        if (enclosingTag == null || !STATEMENT_TAGS.contains(enclosingTag.getName())) {
            if (prefixInfo.hasLeadingAngleBracket() && enclosingTag != null) {
                enclosingTag = PsiTreeUtil.getParentOfType(enclosingTag, XmlTag.class, true);
            }
            if (enclosingTag == null || !STATEMENT_TAGS.contains(enclosingTag.getName())) {
                return;
            }
        }

        CharSequence hostText = originalTopFile.getText();
        int contextOffset = Math.max(0, hostOffset - prefixInfo.prefix().length());
        String lowerPrefix = prefixInfo.prefix().toLowerCase(Locale.ROOT);
        CompletionResultSet prefixed = result.withPrefixMatcher(prefixInfo.prefix()).caseInsensitive();

        List<PsiMethod> psiMethods = OgnlUtils.findCandidatePsiMethods(enclosingTag);
        if (psiMethods.isEmpty()) {
            psiMethods = resolveMethodsFromBrokenXml(enclosingTag);
        }

        // 1. Smart <if> completion (triggers: "if", "ifn", "<if")
        if (matchesIfTrigger(lowerPrefix)) {
            addSmartIfCompletions(prefixed, enclosingTag, psiMethods, hostText, contextOffset, prefixInfo, settings);
        }

        // 2. Smart <include refid="..."/> completion (triggers: "inc", "include", "<inc")
        if (settings.isIncludeSqlCompletionEnabled() && matchesIncludeTrigger(lowerPrefix, prefixInfo.hasLeadingAngleBracket())) {
            addSmartIncludeCompletions(prefixed, enclosingTag, prefixInfo);
        }

        // 3. Configurable tag & SQL syntax templates
        addConfigurableSnippetCompletions(
            prefixed, enclosingTag, psiMethods, hostText, contextOffset, prefixInfo, settings, originalTopFile
        );
    }

    private void addSmartIfCompletions(@NotNull CompletionResultSet prefixed,
                                         @NotNull XmlTag enclosingTag,
                                         @NotNull List<PsiMethod> psiMethods,
                                         @NotNull CharSequence hostText,
                                         int contextOffset,
                                         @NotNull PrefixInfo prefixInfo,
                                         @NotNull SqlCompletionSettingsState settings) {
        SqlClauseContext clauseContext = IfCompletionSupport.detectClauseContext(enclosingTag, hostText, contextOffset);
        boolean autoClause = settings.isAutoAddContextClauseInIfEnabled();
        List<ParamCandidate> candidates = IfCompletionSupport.collectCandidates(enclosingTag, psiMethods);

        if (candidates.isEmpty()) {
            LookupElement generic = LookupElementBuilder
                .create(new SnippetKey("if_generic", "", 0), "if")
                .withLookupString("ifn")
                .withPresentableText("<if test=\"...\">")
                .withTailText("  MyBatis dynamic <if>", true)
                .withTypeText("MyBatis")
                .withIcon(PlatformIcons.XML_TAG_ICON)
                .withInsertHandler(IfCompletionSupport.createFullIfTagInsertHandler(
                    null, "param != null", clauseContext, false, false, prefixInfo.hasLeadingAngleBracket()
                ));
            prefixed.addElement(PrioritizedLookupElement.withPriority(generic, 100.0));
            return;
        }

        for (int i = 0; i < candidates.size(); i++) {
            ParamCandidate candidate = candidates.get(i);
            String testExpr = IfCompletionSupport.renderTestExpression(candidate.name(), candidate.category(), settings);
            if (testExpr == null || testExpr.isBlank()) {
                continue;
            }
            double weight = 110.0 + candidate.basePriority() - (i * 0.5);
            String tail = "  test=\"" + testExpr + "\"";
            LookupElement ifElement = LookupElementBuilder
                .create(new SnippetKey("if_param", candidate.name(), 0), "if")
                .withLookupString("ifn")
                .withLookupString(candidate.name())
                .withPresentableText("if (" + candidate.name() + ")")
                .withTailText(tail, true)
                .withTypeText(candidate.typeText())
                .withIcon(candidate.icon() != null ? candidate.icon() : PlatformIcons.XML_TAG_ICON)
                .withInsertHandler(IfCompletionSupport.createFullIfTagInsertHandler(
                    candidate.name(), testExpr, clauseContext, autoClause, false, prefixInfo.hasLeadingAngleBracket()
                ));
            prefixed.addElement(PrioritizedLookupElement.withPriority(ifElement, weight));

            boolean isIterable = candidate.category() == IfTestTypeCategory.COLLECTION
                || candidate.category() == IfTestTypeCategory.ARRAY;
            if (isIterable && autoClause && clauseContext == SqlClauseContext.WHERE_CLAUSE) {
                LookupElement comboElement = LookupElementBuilder
                    .create(new SnippetKey("if_foreach_combo", candidate.name(), 1), "if")
                    .withLookupString("ifn")
                    .withLookupString("inif")
                    .withPresentableText("if + foreach (" + candidate.name() + ")")
                    .withTailText("  test=\"" + testExpr + "\" -> IN <foreach>", true)
                    .withTypeText(candidate.typeText())
                    .withIcon(candidate.icon() != null ? candidate.icon() : PlatformIcons.XML_TAG_ICON)
                    .withInsertHandler(IfCompletionSupport.createFullIfTagInsertHandler(
                        candidate.name(), testExpr, clauseContext, true, true, prefixInfo.hasLeadingAngleBracket()
                    ));
                prefixed.addElement(PrioritizedLookupElement.withPriority(comboElement, weight - 0.1));
            }
        }
    }

    private void addSmartIncludeCompletions(@NotNull CompletionResultSet prefixed,
                                            @NotNull XmlTag enclosingTag,
                                            @NotNull PrefixInfo prefixInfo) {
        Project project = enclosingTag.getProject();
        Mapper currentMapper = DomUtil.findDomElement(enclosingTag, Mapper.class);
        Set<String> seenRefIds = new LinkedHashSet<>();

        // Local mapper <sql> tags first (also scan raw XML tags in case DOM isn't fully refreshed during typing)
        XmlTag mapperTag = enclosingTag;
        while (mapperTag != null && !"mapper".equals(mapperTag.getName())) {
            mapperTag = mapperTag.getParentTag();
        }
        int localIdx = 0;
        if (mapperTag != null) {
            for (XmlTag sub : mapperTag.getSubTags()) {
                if ("sql".equals(sub.getName())) {
                    String sqlId = sub.getAttributeValue("id");
                    if (sqlId != null && !sqlId.isBlank() && seenRefIds.add(sqlId.trim())) {
                        String preview = summarizeSqlTagBody(sub);
                        addIncludeLookup(prefixed, sqlId.trim(), preview, true, 120.0 - (localIdx++ * 0.2),
                            prefixInfo.hasLeadingAngleBracket());
                    }
                }
            }
        }

        // Cross-mapper <sql> fragments
        int crossIdx = 0;
        for (Mapper mapper : MapperUtils.findMappers(project)) {
            if (mapper.equals(currentMapper)) {
                continue;
            }
            MapperNamespace ns = MapperUtils.getNamespace(mapper);
            String nsName = ns.getCanonicalName();
            if (nsName == null || nsName.isBlank()) {
                continue;
            }
            for (Sql sql : mapper.getSqls()) {
                String sqlId = MapperUtils.getId(sql);
                XmlTag sqlTag = sql.getXmlTag();
                if (sqlId == null || sqlId.isBlank()) {
                    continue;
                }
                String qualifiedRefId = nsName + "." + sqlId.trim();
                if (seenRefIds.add(qualifiedRefId)) {
                    String preview = sqlTag != null ? summarizeSqlTagBody(sqlTag) : "";
                    addIncludeLookup(prefixed, qualifiedRefId, preview, false, 85.0 - (crossIdx++ * 0.2),
                        prefixInfo.hasLeadingAngleBracket());
                }
            }
        }

        if (seenRefIds.isEmpty()) {
            LookupElement fallback = LookupElementBuilder
                .create(new SnippetKey("include_empty", "", 0), "include")
                .withLookupString("inc")
                .withPresentableText("<include refid=\"...\"/>")
                .withTailText("  MyBatis <include>", true)
                .withTypeText("MyBatis")
                .withIcon(PlatformIcons.XML_TAG_ICON)
                .withInsertHandler(createRawTemplateInsertHandler("<include refid=\"${REFID:Base_Column_List}\"/>$END$",
                    prefixInfo.hasLeadingAngleBracket()));
            prefixed.addElement(PrioritizedLookupElement.withPriority(fallback, 90.0));
        }
    }

    private void addIncludeLookup(@NotNull CompletionResultSet prefixed,
                                  @NotNull String refId,
                                  @NotNull String preview,
                                  boolean isLocal,
                                  double priority,
                                  boolean hasLeadingAngleBracket) {
        String tail = preview.isEmpty() ? "  <include refid=\"" + refId + "\"/>" : "  " + preview;
        LookupElement element = LookupElementBuilder
            .create(new SnippetKey("include", refId, 0), "include")
            .withLookupString("inc")
            .withLookupString(refId)
            .withPresentableText("<include refid=\"" + refId + "\"/>")
            .withTailText(tail, true)
            .withTypeText(isLocal ? "<sql>" : "Mapper <sql>")
            .withIcon(PlatformIcons.XML_TAG_ICON)
            .withInsertHandler((context, item) -> {
                Editor editor = context.getEditor();
                int start = context.getStartOffset();
                int tailOffset = context.getTailOffset();
                if (editor instanceof EditorWindow editorWindow) {
                    DocumentWindow docWindow = editorWindow.getDocument();
                    start = docWindow.injectedToHost(start);
                    tailOffset = docWindow.injectedToHost(tailOffset);
                    editor = editorWindow.getDelegate();
                }
                Document doc = editor.getDocument();
                if (hasLeadingAngleBracket && start > 0 && doc.getCharsSequence().charAt(start - 1) == '<') {
                    start--;
                }
                String insert = "<include refid=\"" + refId + "\"/>";
                doc.replaceString(start, tailOffset, insert);
                editor.getCaretModel().moveToOffset(start + insert.length());
            });
        prefixed.addElement(PrioritizedLookupElement.withPriority(element, priority));
    }

    private void addConfigurableSnippetCompletions(@NotNull CompletionResultSet prefixed,
                                                   @NotNull XmlTag enclosingTag,
                                                   @NotNull List<PsiMethod> psiMethods,
                                                   @NotNull CharSequence hostText,
                                                   int contextOffset,
                                                   @NotNull PrefixInfo prefixInfo,
                                                   @NotNull SqlCompletionSettingsState settings,
                                                   @NotNull PsiFile originalTopFile) {
        List<SqlSnippetTemplateConfig> enabled = settings.resolveEnabledSnippetTemplates();
        if (enabled.isEmpty()) {
            return;
        }
        String lowerPrefix = prefixInfo.prefix().toLowerCase(Locale.ROOT);
        List<String> activeDialects = resolveEffectiveDialects(enclosingTag, originalTopFile);
        List<ParamCandidate> paramCandidates = null;
        List<CollectionCandidate> collectionCandidates = null;

        for (int idx = 0; idx < enabled.size(); idx++) {
            SqlSnippetTemplateConfig tpl = enabled.get(idx);
            String matchedTrigger = findMatchingTrigger(tpl, lowerPrefix, prefixInfo.hasLeadingAngleBracket());
            if (matchedTrigger == null) {
                continue;
            }
            if (!matchesAnyDialect(tpl, activeDialects)) {
                continue;
            }

            if (paramCandidates == null) {
                paramCandidates = IfCompletionSupport.collectCandidates(enclosingTag, psiMethods);
            }
            if (collectionCandidates == null) {
                collectionCandidates = ForeachCompletionSupport.collectCandidates(enclosingTag, psiMethods)
                    .stream()
                    .filter(c -> c.kind().isIterableOrMap())
                    .toList();
            }

            String resolvedBody = resolveDynamicPlaceholders(
                tpl.getBody() == null ? "" : tpl.getBody(),
                paramCandidates,
                collectionCandidates,
                settings
            );

            boolean contextMatched = matchesSnippetContext(
                tpl.getContextKeywords(), enclosingTag, hostText, contextOffset
            );
            boolean dialectSpecific = tpl.getDialects() != null && !tpl.getDialects().isBlank()
                && !"all".equalsIgnoreCase(tpl.getDialects().trim());

            double priority = 80.0 - (idx * 0.2)
                + (contextMatched ? 25.0 : 0.0)
                + (dialectSpecific ? 10.0 : 0.0)
                + (matchedTrigger.equalsIgnoreCase(lowerPrefix) ? 5.0 : 0.0);

            String displayName = tpl.resolveDisplayName();
            String desc = tpl.resolveDisplayDescription();
            String tail = desc.isEmpty()
                ? "  [" + displayName + "]"
                : "  [" + displayName + "] " + desc;

            LookupElementBuilder builder = LookupElementBuilder
                .create(new SnippetKey("tpl_" + idx, displayName, idx), matchedTrigger)
                .withPresentableText(matchedTrigger)
                .withTailText(tail, true)
                .withTypeText(dialectSpecific ? activeDialects.get(0) : "MyBatisX")
                .withIcon(PlatformIcons.XML_TAG_ICON)
                .withInsertHandler(createRawTemplateInsertHandler(resolvedBody, prefixInfo.hasLeadingAngleBracket()));
            for (String tr : tpl.resolveTriggerList()) {
                if (!tr.equalsIgnoreCase(matchedTrigger)) {
                    builder = builder.withLookupString(tr);
                }
            }
            prefixed.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    private static @NotNull String resolveDynamicPlaceholders(@NotNull String rawBody,
                                                              @NotNull List<ParamCandidate> params,
                                                              @NotNull List<CollectionCandidate> collections,
                                                              @NotNull SqlCompletionSettingsState settings) {
        String body = rawBody;

        XmlComparisonFixStrategy fixStrategy = MybatisXSettings.getInstance().getXmlComparisonFixStrategyOption();
        boolean useCdata = fixStrategy == XmlComparisonFixStrategy.CDATA;
        body = body.replace("$OP_GE$", useCdata ? "<![CDATA[ >= ]]>" : "&gt;=")
            .replace("$OP_LE$", useCdata ? "<![CDATA[ <= ]]>" : "&lt;=")
            .replace("$OP_GT$", useCdata ? "<![CDATA[ > ]]>" : "&gt;")
            .replace("$OP_LT$", useCdata ? "<![CDATA[ < ]]>" : "&lt;");

        // String param
        ParamCandidate stringParam = findFirstByCategory(params, IfTestTypeCategory.STRING);
        String stringParamName = stringParam != null ? stringParam.name() : "keyword";
        String stringCol = IfCompletionSupport.toSnakeCaseColumn(stringParamName);
        body = body.replace("$STRING_PARAM$", stringParamName)
            .replace("$STRING_COL$", stringCol);

        // Generic param
        ParamCandidate firstParam = params.isEmpty() ? null : params.get(0);
        String paramName = firstParam != null ? firstParam.name() : "param";
        body = body.replace("$PARAM$", paramName);

        // Collection & foreach item
        CollectionCandidate firstColl = collections.isEmpty() ? null : collections.get(0);
        String collName = firstColl != null ? firstColl.name() : "ids";
        ForeachCompletionSettingsState foreachSettings = ForeachCompletionSupport.getSettings();
        String itemName = ForeachCompletionSupport.deriveItemName(
            collName, foreachSettings.resolveItemNamingStrategy()
        );
        IfTestTypeCategory collCat = firstColl != null && firstColl.typeText().endsWith("[]")
            ? IfTestTypeCategory.ARRAY
            : (firstColl != null && firstColl.kind() == ForeachCompletionSupport.CollectionKind.MAP
                ? IfTestTypeCategory.MAP
                : IfTestTypeCategory.COLLECTION);
        String collTestExpr = IfCompletionSupport.renderTestExpressionOrDefault(collName, collCat, settings);
        body = body.replace("$COLLECTION$", collName)
            .replace("$ITEM$", itemName)
            .replace("$COLLECTION_TEST$", collTestExpr);

        // Date/time range pair detection
        DateRangePair range = detectDateRangePair(params);
        String startTest = IfCompletionSupport.renderTestExpressionOrDefault(range.startName(), range.startCat(), settings);
        String endTest = IfCompletionSupport.renderTestExpressionOrDefault(range.endName(), range.endCat(), settings);
        body = body.replace("$START_TIME$", range.startName())
            .replace("$END_TIME$", range.endName())
            .replace("$START_TIME_TEST$", startTest)
            .replace("$END_TIME_TEST$", endTest);

        // Generic $TEST_EXPR$
        String genericTestExpr = firstParam != null
            ? IfCompletionSupport.renderTestExpressionOrDefault(firstParam.name(), firstParam.category(), settings)
            : IfCompletionSupport.renderTestExpressionOrDefault("param", IfTestTypeCategory.OTHER, settings);
        body = body.replace("$TEST_EXPR$", genericTestExpr);

        return body;
    }

    private static @NotNull DateRangePair detectDateRangePair(@NotNull List<ParamCandidate> params) {
        Map<String, ParamCandidate> byLower = new HashMap<>();
        for (ParamCandidate c : params) {
            byLower.put(c.name().toLowerCase(Locale.ROOT), c);
        }
        String[][] pairs = {
            {"starttime", "endtime"},
            {"begintime", "endtime"},
            {"startdate", "enddate"},
            {"begindate", "enddate"},
            {"fromdate", "todate"},
            {"fromtime", "totime"},
            {"createtimestart", "createtimeend"},
            {"startcreatetime", "endcreatetime"}
        };
        for (String[] pair : pairs) {
            ParamCandidate start = byLower.get(pair[0]);
            ParamCandidate end = byLower.get(pair[1]);
            if (start != null && end != null) {
                return new DateRangePair(start.name(), start.category(), end.name(), end.category());
            }
        }
        // Fuzzy match: any param containing start/begin + time/date paired with end + time/date
        ParamCandidate fuzzyStart = null;
        ParamCandidate fuzzyEnd = null;
        for (ParamCandidate c : params) {
            String l = c.name().toLowerCase(Locale.ROOT);
            boolean looksTemporal = l.contains("time") || l.contains("date");
            if (!looksTemporal) {
                continue;
            }
            if (fuzzyStart == null && (l.contains("start") || l.contains("begin") || l.contains("from"))) {
                fuzzyStart = c;
            } else if (fuzzyEnd == null && (l.contains("end") || l.contains("to"))) {
                fuzzyEnd = c;
            }
        }
        if (fuzzyStart != null && fuzzyEnd != null) {
            return new DateRangePair(fuzzyStart.name(), fuzzyStart.category(), fuzzyEnd.name(), fuzzyEnd.category());
        }
        return new DateRangePair("startTime", IfTestTypeCategory.OTHER, "endTime", IfTestTypeCategory.OTHER);
    }

    private static @Nullable ParamCandidate findFirstByCategory(@NotNull List<ParamCandidate> params,
                                                                @NotNull IfTestTypeCategory category) {
        for (ParamCandidate c : params) {
            if (c.category() == category) {
                return c;
            }
        }
        return null;
    }

    private static @NotNull InsertHandler<LookupElement> createRawTemplateInsertHandler(@NotNull String body,
                                                                                        boolean hasLeadingAngleBracket) {
        return (context, item) -> {
            Editor editor = context.getEditor();
            int startOffset = context.getStartOffset();
            int tailOffset = context.getTailOffset();
            if (editor instanceof EditorWindow editorWindow) {
                DocumentWindow docWindow = editorWindow.getDocument();
                startOffset = docWindow.injectedToHost(startOffset);
                tailOffset = docWindow.injectedToHost(tailOffset);
                editor = editorWindow.getDelegate();
            }
            Document document = editor.getDocument();
            Project project = context.getProject();

            if (hasLeadingAngleBracket && startOffset > 0 && document.getCharsSequence().charAt(startOffset - 1) == '<') {
                startOffset--;
            }

            int lineNum = document.getLineNumber(startOffset);
            int lineStart = document.getLineStartOffset(lineNum);
            String indent = extractLeadingWhitespace(document.getText(new TextRange(lineStart, startOffset)));

            document.deleteString(startOffset, tailOffset);

            String normalized = body.replace("\r\n", "\n").replace("\r", "\n");
            String indented = normalized.replace("\n", "\n" + indent);

            Template template = TemplateManager.getInstance(project).createTemplate("", "");
            template.setToReformat(false);

            Set<String> declaredVars = new HashSet<>();
            boolean hasEnd = false;
            int cursor = 0;
            Matcher matcher = LIVE_VAR_PATTERN.matcher(indented);
            while (matcher.find()) {
                String before = indented.substring(cursor, matcher.start());
                hasEnd |= appendTextWithEndMarkers(template, before);

                String varName = matcher.group(1);
                String defaultVal = matcher.group(2);
                if (declaredVars.add(varName)) {
                    template.addVariable(varName, new ConstantNode(defaultVal == null ? "" : defaultVal), true);
                } else {
                    template.addVariableSegment(varName);
                }
                cursor = matcher.end();
            }
            String tail = indented.substring(cursor);
            hasEnd |= appendTextWithEndMarkers(template, tail);
            if (!hasEnd) {
                template.addEndVariable();
            }

            editor.getCaretModel().moveToOffset(startOffset);
            TemplateManager.getInstance(project).startTemplate(editor, template);
        };
    }

    private static boolean appendTextWithEndMarkers(@NotNull Template template, @NotNull String segment) {
        int endIdx = segment.indexOf("$END$");
        if (endIdx < 0) {
            if (!segment.isEmpty()) {
                template.addTextSegment(segment);
            }
            return false;
        }
        String before = segment.substring(0, endIdx);
        String after = segment.substring(endIdx + "$END$".length());
        if (!before.isEmpty()) {
            template.addTextSegment(before);
        }
        template.addEndVariable();
        if (!after.isEmpty()) {
            template.addTextSegment(after.replace("$END$", ""));
        }
        return true;
    }

    private static @NotNull List<String> resolveEffectiveDialects(@NotNull XmlTag enclosingTag,
                                                                  @NotNull PsiFile topFile) {
        List<String> dialects = new ArrayList<>(2);
        Project project = enclosingTag.getProject();

        String rawDialect = null;
        try {
            ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
            if (dsService != null && topFile.getVirtualFile() != null) {
                String stmtId = findEnclosingStatementId(enclosingTag);
                SqlDialect bound = dsService.resolveEffectiveDialect(topFile.getVirtualFile().getPath(), stmtId);
                if (bound != null && bound.getName() != null && !bound.getName().isBlank()) {
                    rawDialect = bound.getName().trim();
                }
            }
        } catch (RuntimeException ignored) {
        }

        SqlFormatterSettingsState fmt = MybatisXSettings.getInstance().getSqlFormatter();
        if (rawDialect == null || rawDialect.isBlank()) {
            rawDialect = fmt.getDialect();
        }
        String primary = (rawDialect == null || rawDialect.isBlank()) ? "ansi" : rawDialect.trim().toLowerCase(Locale.ROOT);
        dialects.add(primary);

        // Also include parent dialect when using a custom dialect (e.g. dm8 extends oracle)
        if (fmt.getCustomDialects() != null) {
            for (Map.Entry<String, SqlFormatterSettingsState.CustomDialectState> entry : fmt.getCustomDialects().entrySet()) {
                if (entry.getKey() != null && entry.getKey().trim().equalsIgnoreCase(primary) && entry.getValue() != null) {
                    CustomDialectConfig cfg = entry.getValue().toCustomDialectConfig();
                    String parent = cfg.getExtendsDialect();
                    if (parent != null && !parent.isBlank()) {
                        String p = parent.trim().toLowerCase(Locale.ROOT);
                        if (!dialects.contains(p)) {
                            dialects.add(p);
                        }
                    }
                    break;
                }
            }
        }
        return dialects;
    }

    private static boolean matchesAnyDialect(@NotNull SqlSnippetTemplateConfig tpl, @NotNull List<String> activeDialects) {
        for (String d : activeDialects) {
            if (tpl.appliesToDialect(d)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String findMatchingTrigger(@NotNull SqlSnippetTemplateConfig tpl,
                                                        @NotNull String lowerPrefix,
                                                        boolean hasLeadingAngleBracket) {
        for (String trigger : tpl.resolveTriggerList()) {
            String lowerTrigger = trigger.toLowerCase(Locale.ROOT);
            if (lowerTrigger.equals(lowerPrefix)) {
                return trigger;
            }
            if ((lowerPrefix.length() >= 3 || (hasLeadingAngleBracket && lowerPrefix.length() >= 2))
                && lowerTrigger.startsWith(lowerPrefix)) {
                return trigger;
            }
        }
        return null;
    }

    private static boolean matchesIfTrigger(@NotNull String lowerPrefix) {
        return "if".equals(lowerPrefix) || "ifn".equals(lowerPrefix);
    }

    private static boolean matchesIncludeTrigger(@NotNull String lowerPrefix, boolean hasLeadingAngleBracket) {
        if (lowerPrefix.length() < (hasLeadingAngleBracket ? 2 : 3)) {
            return false;
        }
        return "include".startsWith(lowerPrefix);
    }

    private static @NotNull String summarizeSqlTagBody(@NotNull XmlTag sqlTag) {
        String text = sqlTag.getValue().getText();
        if (text == null || text.isBlank()) {
            return "";
        }
        String collapsed = text.replaceAll("\\s+", " ").trim();
        if (collapsed.length() <= MAX_SQL_PREVIEW_LEN) {
            return collapsed;
        }
        return collapsed.substring(0, MAX_SQL_PREVIEW_LEN - 3) + "...";
    }

    private static boolean matchesSnippetContext(@Nullable String contextKeywords,
                                                 @NotNull XmlTag enclosingTag,
                                                 @NotNull CharSequence hostText,
                                                 int contextOffset) {
        if (contextKeywords == null || contextKeywords.isBlank()) {
            return false;
        }
        if (ForeachCompletionSupport.matchesContextTrigger(contextKeywords, hostText, contextOffset)) {
            return true;
        }
        String spec = contextKeywords.trim();
        if (spec.regionMatches(true, 0, "regex:", 0, 6)) {
            return false;
        }

        // Collect enclosing dynamic/statement tag hints & active SQL clause within this statement
        Set<String> activeClauses = new HashSet<>();
        XmlTag statementTag = enclosingTag;
        XmlTag cursor = enclosingTag;
        while (cursor != null) {
            String tagName = cursor.getName();
            if ("where".equals(tagName)) {
                activeClauses.add("WHERE");
            } else if ("set".equals(tagName)) {
                activeClauses.add("SET");
            }
            if ("select".equals(tagName) || "insert".equals(tagName) || "update".equals(tagName)
                || "delete".equals(tagName) || "sql".equals(tagName)) {
                statementTag = cursor;
                break;
            }
            cursor = cursor.getParentTag();
        }

        int stmtStart = Math.max(0, statementTag.getTextRange().getStartOffset());
        int end = Math.max(stmtStart, Math.min(contextOffset, hostText.length()));
        int start = Math.max(stmtStart, end - 500);
        String snippet = hostText.subSequence(start, end).toString();
        snippet = XML_COMMENT_PATTERN.matcher(snippet).replaceAll(" ");
        snippet = XML_TAG_PATTERN.matcher(snippet).replaceAll(" ");

        String lastClause = null;
        Matcher m = MAJOR_CLAUSE_PATTERN.matcher(snippet);
        while (m.find()) {
            lastClause = m.group(1).replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        }
        if (lastClause != null) {
            activeClauses.add(lastClause);
        }

        for (String part : spec.split("[,;]+")) {
            String kw = part.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
            if (!kw.isEmpty() && activeClauses.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String findEnclosingStatementId(@NotNull XmlTag tag) {
        XmlTag cursor = tag;
        while (cursor != null) {
            String name = cursor.getName();
            if ("select".equals(name) || "insert".equals(name) || "update".equals(name) || "delete".equals(name)) {
                return cursor.getAttributeValue("id");
            }
            cursor = cursor.getParentTag();
        }
        return null;
    }

    private static @Nullable PrefixInfo extractPrefix(@NotNull CharSequence text, int caretOffset) {
        int end = Math.min(caretOffset, text.length());
        int start = end;
        while (start > 0 && (Character.isLetterOrDigit(text.charAt(start - 1)) || text.charAt(start - 1) == '_')) {
            start--;
        }
        String prefix = text.subSequence(start, end).toString();
        if (prefix.length() < 2) {
            return null;
        }
        boolean hasAngleBracket = start > 0 && text.charAt(start - 1) == '<';
        return new PrefixInfo(prefix, hasAngleBracket);
    }

    private static boolean isInsidePlaceholder(@NotNull CharSequence text, int offset) {
        int limit = Math.min(offset, text.length());
        for (int i = limit - 1; i > 0; i--) {
            char c = text.charAt(i);
            if (c == '}' || c == '\n' || c == '\r') {
                return false;
            }
            if (c == '{' && (text.charAt(i - 1) == '#' || text.charAt(i - 1) == '$')) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable PsiElement resolveXmlElement(@NotNull InjectedLanguageManager manager,
                                                          @NotNull PsiFile topLevelFile,
                                                          @NotNull PsiElement position,
                                                          @NotNull PsiFile containingFile) {
        if (topLevelFile.equals(containingFile)) {
            return position;
        }
        int hostOffset = manager.injectedToHost(position, position.getTextOffset());
        return topLevelFile.findElementAt(Math.max(0, hostOffset));
    }

    private static @NotNull List<PsiMethod> resolveMethodsFromBrokenXml(@NotNull XmlTag startTag) {
        XmlTag cursor = startTag;
        String statementId = null;
        while (cursor != null) {
            String name = cursor.getName();
            if ("select".equals(name) || "insert".equals(name) || "update".equals(name) || "delete".equals(name)) {
                statementId = cursor.getAttributeValue("id");
                break;
            }
            cursor = cursor.getParentTag();
        }
        if (statementId == null || statementId.isBlank()) {
            return List.of();
        }
        XmlTag mapperTag = cursor;
        while (mapperTag != null && !"mapper".equals(mapperTag.getName())) {
            mapperTag = mapperTag.getParentTag();
        }
        if (mapperTag == null) {
            return List.of();
        }
        String namespace = mapperTag.getAttributeValue("namespace");
        if (namespace == null || namespace.isBlank()) {
            return List.of();
        }
        Project project = startTag.getProject();
        PsiClass mapperClass = JavaPsiFacade.getInstance(project)
            .findClass(namespace.trim(), GlobalSearchScope.allScope(project));
        if (mapperClass == null) {
            return List.of();
        }
        PsiMethod[] methods = mapperClass.findMethodsByName(statementId.trim(), true);
        return methods.length == 0 ? List.of() : List.of(methods);
    }

    private static @NotNull String extractLeadingWhitespace(@NotNull String text) {
        int i = 0;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return text.substring(0, i);
    }

    private record PrefixInfo(@NotNull String prefix, boolean hasLeadingAngleBracket) {
    }

    private record SnippetKey(@NotNull String kind, @NotNull String name, int index) {
    }

    private record DateRangePair(@NotNull String startName,
                                 @NotNull IfTestTypeCategory startCat,
                                 @NotNull String endName,
                                 @NotNull IfTestTypeCategory endCat) {
    }
}
