package com.baomidou.plugin.idea.mybatisx.format.ide;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.JavaTokenType;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiPolyadicExpression;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.formatter.FormatterUtil;
import com.intellij.psi.impl.source.codeStyle.PostFormatProcessor;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.ValueArgument;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Hooks MyBatisX SQL formatting into the IDE "Reformat Code" pipeline (Ctrl+Alt+L / project view
 * "Reformat Code" / reformat before commit).
 * <p>
 * Only the SQL parts are rewritten:
 * <ul>
 *     <li>Mapper XML: body of {@code <select>/<insert>/<update>/<delete>/<sql>} directly under {@code <mapper>};</li>
 *     <li>Mapper Java: string value of {@code @Select/@Insert/@Update/@Delete}.</li>
 * </ul>
 * Everything else keeps the platform formatter result. The effective formatter configuration is the
 * global MybatisX SQL Formatter settings merged with project {@code .sqlformat} overrides.
 */
public class MybatisSqlPostFormatProcessor implements PostFormatProcessor {

    private static final Logger LOG = Logger.getInstance(MybatisSqlPostFormatProcessor.class);

    private static final String SCRIPT_OPEN = "<script>";
    private static final String SCRIPT_CLOSE = "</script>";

    @Override
    public @NotNull PsiElement processElement(@NotNull PsiElement source, @NotNull CodeStyleSettings settings) {
        // Element-level reformat is triggered by code generation / refactorings; SQL is left untouched there.
        return source;
    }

    @Override
    public @NotNull TextRange processText(@NotNull PsiFile source,
                                          @NotNull TextRange rangeToReformat,
                                          @NotNull CodeStyleSettings settings) {
        if (!MybatisXSettings.getInstance().isSqlFormatterEnabled()) {
            return rangeToReformat;
        }
        if (!isReformatCommandAllowed()) {
            return rangeToReformat;
        }
        return processTextUnconditionally(source, rangeToReformat, settings);
    }

    public static boolean isReformatCommandAllowed() {
        if (FormatterUtil.isFormatterCalledExplicitly()) {
            return true;
        }
        String cmd = CommandProcessor.getInstance().getCurrentCommandName();
        if (cmd == null) {
            return true;
        }
        String lower = cmd.toLowerCase(Locale.ROOT);
        // Skip implicit editor actions (live templates, paste, typing, completion, code generation)
        if (lower.contains("live template")
            || lower.contains("paste")
            || lower.contains("typing")
            || lower.contains("completion")
            || lower.contains("generate")
            || cmd.contains("实时模板")
            || cmd.contains("粘贴")
            || cmd.contains("补全")) {
            return false;
        }
        return true;
    }

    /**
     * Formats all MyBatis SQL statements / annotations in the given file immediately.
     */
    public static boolean formatFile(@NotNull PsiFile file,
                                     @NotNull Document document,
                                     @NotNull CodeStyleSettings settings) {
        String before = document.getText();
        new MybatisSqlPostFormatProcessor().processTextUnconditionally(
            file, new TextRange(0, document.getTextLength()), settings
        );
        return !before.equals(document.getText());
    }

    /**
     * Applies SQL formatting regardless of how the formatter was invoked. Visible for tests.
     */
    @NotNull
    TextRange processTextUnconditionally(@NotNull PsiFile file,
                                         @NotNull TextRange range,
                                         @NotNull CodeStyleSettings settings) {
        boolean xmlMapper = file instanceof XmlFile && DomUtils.isMybatisFile(file);
        boolean javaFile = file instanceof PsiJavaFile;
        boolean kotlinFile = file instanceof KtFile;
        if (!xmlMapper && !javaFile && !kotlinFile) {
            return range;
        }
        Project project = file.getProject();
        if (InjectedLanguageManager.getInstance(project).isInjectedFragment(file)) {
            return range;
        }
        PsiDocumentManager documentManager = PsiDocumentManager.getInstance(project);
        Document document = documentManager.getDocument(file);
        if (document == null || !file.isWritable()) {
            return range;
        }
        try {
            documentManager.doPostponedOperationsAndUnblockDocument(document);
            documentManager.commitDocument(document);

            SqlFormatterFacade facade = SqlFormatterProjectResolver.resolve(project, file.getVirtualFile()).getFacade();
            Integer adaptiveInsertWidth = EditorViewportWidthResolver.resolveColumns(project, document);
            List<Replacement> replacements;
            if (xmlMapper) {
                replacements = collectXmlReplacements((XmlFile) file, document, range, facade, adaptiveInsertWidth);
            } else if (javaFile) {
                replacements = collectJavaReplacements((PsiJavaFile) file, document, range, facade, settings, adaptiveInsertWidth);
            } else {
                replacements = collectKotlinReplacements((KtFile) file, document, range, facade, settings, adaptiveInsertWidth);
            }
            if (replacements.isEmpty()) {
                return range;
            }
            replacements.sort(Comparator.comparingInt((Replacement r) -> r.range.getStartOffset()).reversed());
            int delta = 0;
            for (Replacement r : replacements) {
                document.replaceString(r.range.getStartOffset(), r.range.getEndOffset(), r.text);
                delta += r.text.length() - r.range.getLength();
            }
            documentManager.commitDocument(document);
            int newEnd = Math.max(range.getStartOffset(), Math.min(document.getTextLength(), range.getEndOffset() + delta));
            return new TextRange(range.getStartOffset(), newEnd);
        } catch (RuntimeException ex) {
            if (ex instanceof com.intellij.openapi.progress.ProcessCanceledException) {
                throw ex;
            }
            LOG.warn("MybatisX SQL formatting skipped for " + file.getName(), ex);
            return range;
        }
    }

    // ------------------------------------------------------------------ Mapper XML

    private List<Replacement> collectXmlReplacements(XmlFile file,
                                                     Document document,
                                                     TextRange range,
                                                     SqlFormatterFacade facade,
                                                     @Nullable Integer adaptiveInsertWidth) {
        List<Replacement> result = new ArrayList<>();
        XmlTag root = file.getRootTag();
        if (root == null) {
            return result;
        }
        for (XmlTag tag : root.getSubTags()) {
            String name = tag.getName().toLowerCase(Locale.ROOT);
            if (!MybatisXmlScanner.STATEMENT_TAGS.contains(name)) {
                continue;
            }
            TextRange tagRange = tag.getTextRange();
            if (!range.intersects(tagRange)) {
                continue;
            }
            String original = tag.getText();
            FormatResult formatted = facade.formatMapperStatement(
                original, lineIndentAt(document, tagRange.getStartOffset()), adaptiveInsertWidth
            );
            if (formatted.isSkipped() || formatted.getFormattedText().equals(original)) {
                continue;
            }
            result.add(new Replacement(tagRange, formatted.getFormattedText()));
        }
        return result;
    }

    // ------------------------------------------------------------------ Mapper Kotlin

    private static final Set<String> STATEMENT_ANNOTATION_NAMES = Set.of("Select", "Insert", "Update", "Delete");
    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations.";

    private List<Replacement> collectKotlinReplacements(KtFile file,
                                                        Document document,
                                                        TextRange range,
                                                        SqlFormatterFacade facade,
                                                        CodeStyleSettings settings,
                                                        @Nullable Integer adaptiveInsertWidth) {
        List<Replacement> result = new ArrayList<>();
        if (!facade.getConfig().isFormatAnnotationSql()) {
            return result;
        }
        Set<String> importedSimpleNames = new HashSet<>();
        boolean wildcardImport = false;
        for (KtImportDirective directive : file.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if ("org.apache.ibatis.annotations".equals(fq) && directive.isAllUnder()) {
                wildcardImport = true;
            } else if (fq.startsWith(MYBATIS_ANNOTATIONS_PKG)) {
                String simple = fq.substring(MYBATIS_ANNOTATIONS_PKG.length());
                if (STATEMENT_ANNOTATION_NAMES.contains(simple)) {
                    String alias = directive.getAliasName();
                    importedSimpleNames.add(alias != null && !alias.isBlank() ? alias : simple);
                }
            }
        }

        CommonCodeStyleSettings.IndentOptions indentOptions = settings.getIndentOptions(JavaFileType.INSTANCE);
        JavaIndent javaIndent = new JavaIndent(indentOptions);

        for (KtAnnotationEntry entry : PsiTreeUtil.findChildrenOfType(file, KtAnnotationEntry.class)) {
            if (!isKotlinStatementAnnotation(entry, importedSimpleNames, wildcardImport)) {
                continue;
            }
            List<? extends ValueArgument> args = entry.getValueArguments();
            if (args.isEmpty()) {
                continue;
            }
            ValueArgument targetArg = null;
            for (ValueArgument arg : args) {
                if (!arg.isNamed() || "value".equals(arg.getArgumentName().getAsName().asString())) {
                    targetArg = arg;
                    break;
                }
            }
            if (targetArg == null || targetArg.getArgumentExpression() == null) {
                continue;
            }
            KtExpression expr = targetArg.getArgumentExpression();
            if (!range.intersects(expr.getTextRange())) {
                continue;
            }
            String baseIndent = lineIndentAt(document, expr.getTextRange().getStartOffset());
            String replacement = renderKotlinAnnotationValue(expr, baseIndent, javaIndent, facade, adaptiveInsertWidth);
            if (replacement != null && !replacement.equals(expr.getText())) {
                result.add(new Replacement(expr.getTextRange(), replacement));
            }
        }
        return result;
    }

    private static boolean isKotlinStatementAnnotation(KtAnnotationEntry entry,
                                                       Set<String> importedSimpleNames,
                                                       boolean wildcardImport) {
        var callee = entry.getCalleeExpression();
        if (callee == null) {
            return false;
        }
        String text = callee.getText();
        if (text.startsWith(MYBATIS_ANNOTATIONS_PKG)) {
            String simple = text.substring(MYBATIS_ANNOTATIONS_PKG.length());
            return STATEMENT_ANNOTATION_NAMES.contains(simple);
        }
        return (wildcardImport && STATEMENT_ANNOTATION_NAMES.contains(text)) || importedSimpleNames.contains(text);
    }

    private @Nullable String renderKotlinAnnotationValue(KtExpression expr,
                                                         String baseIndent,
                                                         JavaIndent javaIndent,
                                                         SqlFormatterFacade facade,
                                                         @Nullable Integer adaptiveInsertWidth) {
        AnnotationSqlStyle style = facade.getConfig().getAnnotationSqlStyle();
        if (expr instanceof KtStringTemplateExpression str) {
            String sql = extractKotlinString(str);
            if (sql == null) {
                return null;
            }
            boolean isTriple = str.getText().startsWith("\"\"\"");
            if (style != AnnotationSqlStyle.PRESERVE) {
                return renderWithStyle(sql, style, baseIndent, javaIndent, facade, true, true, adaptiveInsertWidth);
            }
            if (isTriple) {
                Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
                List<String> lines = formatSqlLines(sql, facade, effectiveWidth);
                return lines == null ? null : renderTextBlock(lines, baseIndent + javaIndent.indent);
            }
            List<String> lines = formatSqlLines(sql, facade, adaptiveInsertWidth);
            return lines == null ? null : renderSingleLine(lines);
        }
        if (expr instanceof KtCollectionLiteralExpression collection) {
            List<KtExpression> inner = collection.getInnerExpressions();
            if (inner.isEmpty()) {
                return null;
            }
            StringBuilder sql = new StringBuilder();
            for (KtExpression item : inner) {
                if (!(item instanceof KtStringTemplateExpression str) || str.getText().startsWith("\"\"\"")) {
                    return null;
                }
                String part = extractKotlinString(str);
                if (part == null) {
                    return null;
                }
                sql.append(part).append(' ');
            }
            if (style != AnnotationSqlStyle.PRESERVE) {
                return renderWithStyle(sql.toString(), style, baseIndent, javaIndent, facade, true, true, adaptiveInsertWidth);
            }
            Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
            List<String> lines = formatSqlLines(sql.toString(), facade, effectiveWidth);
            return lines == null ? null : renderArray(lines, baseIndent, baseIndent + javaIndent.indent, true);
        }
        if (expr instanceof KtBinaryExpression) {
            List<KtStringTemplateExpression> parts = new ArrayList<>();
            if (!collectKotlinPlusParts(expr, parts) || parts.isEmpty()) {
                return null;
            }
            StringBuilder sql = new StringBuilder();
            boolean hasTriple = false;
            for (KtStringTemplateExpression part : parts) {
                String val = extractKotlinString(part);
                if (val == null) {
                    return null;
                }
                hasTriple |= part.getText().startsWith("\"\"\"");
                sql.append(val);
            }
            if (style != AnnotationSqlStyle.PRESERVE) {
                return renderWithStyle(sql.toString(), style, baseIndent, javaIndent, facade, true, true, adaptiveInsertWidth);
            }
            if (hasTriple) {
                Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
                List<String> lines = formatSqlLines(sql.toString(), facade, effectiveWidth);
                return lines == null ? null : renderTextBlock(lines, baseIndent + javaIndent.indent);
            }
            Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.continuation);
            List<String> lines = formatSqlLines(sql.toString(), facade, effectiveWidth);
            return lines == null ? null : renderConcatenation(lines, baseIndent + javaIndent.continuation);
        }
        return null;
    }

    private static boolean collectKotlinPlusParts(KtExpression expr, List<KtStringTemplateExpression> out) {
        if (expr instanceof KtStringTemplateExpression str) {
            out.add(str);
            return true;
        }
        if (expr instanceof KtBinaryExpression bin && bin.getOperationToken() == KtTokens.PLUS) {
            return collectKotlinPlusParts(bin.getLeft(), out) && collectKotlinPlusParts(bin.getRight(), out);
        }
        return false;
    }

    private static @Nullable String extractKotlinString(KtStringTemplateExpression str) {
        StringBuilder sb = new StringBuilder();
        for (KtStringTemplateEntry entry : str.getEntries()) {
            if (entry instanceof KtStringTemplateEntryWithExpression) {
                return null;
            }
            if (entry instanceof KtLiteralStringTemplateEntry) {
                sb.append(entry.getText());
            } else if (entry instanceof KtEscapeStringTemplateEntry esc) {
                sb.append(esc.getUnescapedValue());
            } else {
                sb.append(entry.getText());
            }
        }
        String raw = sb.toString();
        if (str.getText().startsWith("\"\"\"")) {
            String normalized = raw.replace("\r\n", "\n");
            if (normalized.startsWith("\n")) {
                normalized = normalized.substring(1);
            }
            return normalized.stripIndent();
        }
        return raw;
    }

    // ------------------------------------------------------------------ Mapper Java

    private List<Replacement> collectJavaReplacements(PsiJavaFile file,
                                                      Document document,
                                                      TextRange range,
                                                      SqlFormatterFacade facade,
                                                      CodeStyleSettings settings,
                                                      @Nullable Integer adaptiveInsertWidth) {
        List<Replacement> result = new ArrayList<>();
        if (!facade.getConfig().isFormatAnnotationSql()) {
            return result;
        }
        CommonCodeStyleSettings.IndentOptions indentOptions = settings.getIndentOptions(JavaFileType.INSTANCE);
        JavaIndent javaIndent = new JavaIndent(indentOptions);
        boolean textBlocksSupported = PsiUtil.getLanguageLevel(file).isAtLeast(LanguageLevel.JDK_15);

        for (PsiAnnotation annotation : PsiTreeUtil.findChildrenOfType(file, PsiAnnotation.class)) {
            if (!MapperAnnotationInjector.isStatementAnnotation(annotation)) {
                continue;
            }
            PsiAnnotationMemberValue value = annotation.findDeclaredAttributeValue("value");
            if (value == null || !range.intersects(value.getTextRange())) {
                continue;
            }
            String baseIndent = lineIndentAt(document, value.getTextRange().getStartOffset());
            String replacement = renderAnnotationValue(value, baseIndent, javaIndent, facade, textBlocksSupported, adaptiveInsertWidth);
            if (replacement != null && !replacement.equals(value.getText())) {
                result.add(new Replacement(value.getTextRange(), replacement));
            }
        }
        return result;
    }

    private @Nullable String renderAnnotationValue(PsiAnnotationMemberValue value,
                                                   String baseIndent,
                                                   JavaIndent javaIndent,
                                                   SqlFormatterFacade facade,
                                                   boolean textBlocksSupported,
                                                   @Nullable Integer adaptiveInsertWidth) {
        AnnotationSqlStyle style = facade.getConfig().getAnnotationSqlStyle();
        if (value instanceof PsiLiteralExpression literal) {
            String sql = stringValue(literal);
            if (sql == null) {
                return null;
            }
            if (style != AnnotationSqlStyle.PRESERVE) {
                return renderWithStyle(sql, style, baseIndent, javaIndent, facade, textBlocksSupported, adaptiveInsertWidth);
            }
            if (literal.isTextBlock()) {
                Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
                List<String> lines = formatSqlLines(sql, facade, effectiveWidth);
                return lines == null ? null : renderTextBlock(lines, baseIndent + javaIndent.indent);
            }
            List<String> lines = formatSqlLines(sql, facade, adaptiveInsertWidth);
            return lines == null ? null : renderSingleLine(lines);
        }
        if (value instanceof PsiArrayInitializerMemberValue array) {
            PsiAnnotationMemberValue[] initializers = array.getInitializers();
            if (initializers.length == 0) {
                return null;
            }
            if (initializers.length == 1 && initializers[0] instanceof PsiLiteralExpression only && only.isTextBlock()) {
                String sql = stringValue(only);
                if (sql == null) {
                    return null;
                }
                if (style != AnnotationSqlStyle.PRESERVE) {
                    return renderWithStyle(sql, style, baseIndent, javaIndent, facade, textBlocksSupported, adaptiveInsertWidth);
                }
                Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
                List<String> lines = formatSqlLines(sql, facade, effectiveWidth);
                return lines == null ? null : "{" + renderTextBlock(lines, baseIndent + javaIndent.indent) + "}";
            }
            StringBuilder sql = new StringBuilder();
            for (PsiAnnotationMemberValue initializer : initializers) {
                if (!(initializer instanceof PsiLiteralExpression literal) || literal.isTextBlock()) {
                    return null;
                }
                String part = stringValue(literal);
                if (part == null) {
                    return null;
                }
                // MyBatis joins annotation string arrays with a single space
                sql.append(part).append(' ');
            }
            if (style != AnnotationSqlStyle.PRESERVE) {
                return renderWithStyle(sql.toString(), style, baseIndent, javaIndent, facade, textBlocksSupported, adaptiveInsertWidth);
            }
            Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
            List<String> lines = formatSqlLines(sql.toString(), facade, effectiveWidth);
            return lines == null ? null : renderArray(lines, baseIndent, baseIndent + javaIndent.indent);
        }
        if (value instanceof PsiPolyadicExpression polyadic
            && polyadic.getOperationTokenType() == JavaTokenType.PLUS) {
            StringBuilder sql = new StringBuilder();
            boolean hasTextBlock = false;
            for (PsiExpression operand : polyadic.getOperands()) {
                if (!(operand instanceof PsiLiteralExpression literal)) {
                    return null;
                }
                String part = stringValue(literal);
                if (part == null) {
                    return null;
                }
                hasTextBlock |= literal.isTextBlock();
                sql.append(part);
            }
            if (style != AnnotationSqlStyle.PRESERVE) {
                return renderWithStyle(sql.toString(), style, baseIndent, javaIndent, facade, textBlocksSupported, adaptiveInsertWidth);
            }
            if (hasTextBlock && textBlocksSupported) {
                Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.indent);
                List<String> lines = formatSqlLines(sql.toString(), facade, effectiveWidth);
                return lines == null ? null : renderTextBlock(lines, baseIndent + javaIndent.indent);
            }
            Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, baseIndent + javaIndent.continuation);
            List<String> lines = formatSqlLines(sql.toString(), facade, effectiveWidth);
            return lines == null ? null : renderConcatenation(lines, baseIndent + javaIndent.continuation);
        }
        return null;
    }

    private static @Nullable String renderWithStyle(String sql,
                                                    AnnotationSqlStyle style,
                                                    String baseIndent,
                                                    JavaIndent javaIndent,
                                                    SqlFormatterFacade facade,
                                                    boolean textBlocksSupported,
                                                    @Nullable Integer adaptiveInsertWidth) {
        return renderWithStyle(sql, style, baseIndent, javaIndent, facade, textBlocksSupported, false, adaptiveInsertWidth);
    }

    private static @Nullable String renderWithStyle(String sql,
                                                    AnnotationSqlStyle style,
                                                    String baseIndent,
                                                    JavaIndent javaIndent,
                                                    SqlFormatterFacade facade,
                                                    boolean textBlocksSupported,
                                                    boolean kotlin,
                                                    @Nullable Integer adaptiveInsertWidth) {
        AnnotationSqlStyle effectiveStyle = (style == AnnotationSqlStyle.TEXT_BLOCK && !textBlocksSupported)
            ? AnnotationSqlStyle.STRING_CONCAT
            : style;
        String targetIndent = effectiveStyle == AnnotationSqlStyle.STRING_CONCAT
            ? baseIndent + javaIndent.continuation
            : baseIndent + javaIndent.indent;
        Integer effectiveWidth = subtractIndentWidth(adaptiveInsertWidth, targetIndent);
        List<String> lines = formatSqlLines(sql, facade, effectiveWidth);
        if (lines == null) {
            return null;
        }
        return renderLinesWithStyle(lines, effectiveStyle, baseIndent, javaIndent, kotlin);
    }

    private static @Nullable String renderLinesWithStyle(List<String> lines,
                                                         AnnotationSqlStyle effectiveStyle,
                                                         String baseIndent,
                                                         JavaIndent javaIndent,
                                                         boolean kotlin) {
        String targetIndent = effectiveStyle == AnnotationSqlStyle.STRING_CONCAT
            ? baseIndent + javaIndent.continuation
            : baseIndent + javaIndent.indent;
        return switch (effectiveStyle) {
            case TEXT_BLOCK -> renderTextBlock(lines, targetIndent);
            case STRING_ARRAY -> renderArray(lines, baseIndent, targetIndent, kotlin);
            case STRING_CONCAT -> renderConcatenation(lines, targetIndent);
            case PRESERVE -> renderSingleLine(lines);
        };
    }

    /**
     * Renders a Java Mapper {@code @Select} preview snippet using the configured annotation SQL options.
     */
    public static String formatAnnotationPreview(String rawSql,
                                                 SqlFormatterFacade facade,
                                                 @Nullable Integer adaptiveInsertWidth) {
        JavaIndent javaIndent = new JavaIndent(null);
        String methodIndent = javaIndent.indent;
        AnnotationSqlStyle style = facade.getConfig().getAnnotationSqlStyle();
        AnnotationSqlStyle previewStyle = style == AnnotationSqlStyle.PRESERVE
            ? AnnotationSqlStyle.TEXT_BLOCK
            : style;
        String formattedValue;
        if (!facade.getConfig().isFormatAnnotationSql()) {
            List<String> rawLines = Arrays.asList(stripTrailingNewlines(rawSql.trim()).split("\r?\n", -1));
            String rendered = renderLinesWithStyle(rawLines, previewStyle, methodIndent, javaIndent, false);
            formattedValue = rendered != null ? rendered : "\"" + StringUtil.escapeStringCharacters(rawSql.trim()) + "\"";
        } else {
            String rendered = renderWithStyle(rawSql, previewStyle, methodIndent, javaIndent, facade, true, adaptiveInsertWidth);
            formattedValue = rendered != null ? rendered : "\"" + StringUtil.escapeStringCharacters(rawSql.trim()) + "\"";
        }
        return "public interface UserMapper {\n"
            + methodIndent + "@Select(" + formattedValue + ")\n"
            + methodIndent + "List<User> findUsers(@Param(\"keyword\") String keyword);\n"
            + "}";
    }

    private static @Nullable Integer subtractIndentWidth(@Nullable Integer adaptiveWidth, String indentPrefix) {
        if (adaptiveWidth == null) {
            return null;
        }
        int prefixCols = indentPrefix == null ? 0 : indentPrefix.length();
        return Math.max(20, adaptiveWidth - prefixCols);
    }

    private static @Nullable String stringValue(PsiLiteralExpression literal) {
        return literal.getValue() instanceof String s ? s : null;
    }

    /**
     * Formats the SQL (optionally wrapped by {@code <script>}) and returns non-trailing-blank lines,
     * or {@code null} when formatting is skipped / not applicable.
     */
    private static @Nullable List<String> formatSqlLines(String sql,
                                                         SqlFormatterFacade facade,
                                                         @Nullable Integer adaptiveInsertWidth) {
        if (sql == null || sql.isBlank()) {
            return null;
        }
        String trimmed = sql.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        boolean script = lower.startsWith(SCRIPT_OPEN) && lower.endsWith(SCRIPT_CLOSE)
            && trimmed.length() >= SCRIPT_OPEN.length() + SCRIPT_CLOSE.length();
        String body = script
            ? trimmed.substring(SCRIPT_OPEN.length(), trimmed.length() - SCRIPT_CLOSE.length())
            : trimmed;
        if (body.isBlank()) {
            return null;
        }
        FormatResult result = facade.formatSql(body, null, adaptiveInsertWidth);
        if (result.isSkipped() || result.getFormattedText().isBlank()) {
            return null;
        }
        List<String> lines = new ArrayList<>(Arrays.asList(stripTrailingNewlines(result.getFormattedText()).split("\r?\n", -1)));
        for (int i = 0; i < lines.size(); i++) {
            lines.set(i, StringUtil.trimTrailing(lines.get(i)));
        }
        if (!script) {
            return lines;
        }
        String unit = facade.getConfig().indentUnit();
        List<String> wrapped = new ArrayList<>(lines.size() + 2);
        wrapped.add(SCRIPT_OPEN);
        for (String line : lines) {
            wrapped.add(line.isEmpty() ? line : unit + line);
        }
        wrapped.add(SCRIPT_CLOSE);
        return wrapped;
    }

    private static String stripTrailingNewlines(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) {
            end--;
        }
        return text.substring(0, end);
    }

    private static String renderTextBlock(List<String> lines, String contentIndent) {
        StringBuilder sb = new StringBuilder("\"\"\"\n");
        for (String line : lines) {
            if (!line.isEmpty()) {
                sb.append(contentIndent).append(escapeTextBlock(line));
            }
            sb.append('\n');
        }
        sb.append(contentIndent).append("\"\"\"");
        return sb.toString();
    }

    private static @Nullable String renderSingleLine(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.contains("--")) {
                // A line comment would swallow the rest of the joined statement
                return null;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(t);
        }
        return sb.length() == 0 ? null : "\"" + StringUtil.escapeStringCharacters(sb.toString()) + "\"";
    }

    private static String renderArray(List<String> lines, String closingIndent, String elementIndent) {
        return renderArray(lines, closingIndent, elementIndent, false);
    }

    private static String renderArray(List<String> lines, String closingIndent, String elementIndent, boolean kotlin) {
        StringBuilder sb = new StringBuilder(kotlin ? "[\n" : "{\n");
        List<String> nonEmpty = lines.stream().filter(l -> !l.isBlank()).toList();
        for (int i = 0; i < nonEmpty.size(); i++) {
            sb.append(elementIndent).append('"').append(StringUtil.escapeStringCharacters(nonEmpty.get(i))).append('"');
            if (i < nonEmpty.size() - 1) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append(closingIndent).append(kotlin ? ']' : '}');
        return sb.toString();
    }

    private static @Nullable String renderConcatenation(List<String> lines, String continuationIndent) {
        List<String> nonEmpty = lines.stream().filter(l -> !l.isBlank()).toList();
        if (nonEmpty.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nonEmpty.size(); i++) {
            boolean last = i == nonEmpty.size() - 1;
            String line = nonEmpty.get(i);
            if (!last && line.contains("--")) {
                // keep statement semantics: a line comment needs a real line break
                line = line + "\n";
            } else if (!last) {
                line = line + " ";
            }
            if (i > 0) {
                sb.append(" +\n").append(continuationIndent);
            }
            sb.append('"').append(StringUtil.escapeStringCharacters(line)).append('"');
        }
        return sb.toString();
    }

    private static String escapeTextBlock(String line) {
        return line.replace("\\", "\\\\").replace("\"\"\"", "\\\"\"\"");
    }

    // ------------------------------------------------------------------ helpers

    public static String lineIndentAt(Document document, int offset) {
        int line = document.getLineNumber(offset);
        int lineStart = document.getLineStartOffset(line);
        CharSequence chars = document.getCharsSequence();
        int i = lineStart;
        while (i < offset && (chars.charAt(i) == ' ' || chars.charAt(i) == '\t')) {
            i++;
        }
        return chars.subSequence(lineStart, i).toString();
    }

    private static final class JavaIndent {
        final String indent;
        final String continuation;

        JavaIndent(CommonCodeStyleSettings.IndentOptions options) {
            if (options == null) {
                indent = "    ";
                continuation = "        ";
            } else if (options.USE_TAB_CHARACTER) {
                indent = "\t";
                int tabSize = Math.max(1, options.TAB_SIZE);
                continuation = "\t".repeat(Math.max(1, options.CONTINUATION_INDENT_SIZE / tabSize));
            } else {
                indent = " ".repeat(Math.max(0, options.INDENT_SIZE));
                continuation = " ".repeat(Math.max(0, options.CONTINUATION_INDENT_SIZE));
            }
        }
    }

    private record Replacement(TextRange range, String text) {
    }
}
