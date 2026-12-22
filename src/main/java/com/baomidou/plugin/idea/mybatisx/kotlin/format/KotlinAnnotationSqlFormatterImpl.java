package com.baomidou.plugin.idea.mybatisx.kotlin.format;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.format.ide.KotlinAnnotationSqlFormatter;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor.JavaIndent;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor.Replacement;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.util.PsiTreeUtil;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Kotlin plugin implementation of {@link KotlinAnnotationSqlFormatter}.
 * Loaded only via {@code withKotlin.xml} when {@code org.jetbrains.kotlin} is available.
 */
public class KotlinAnnotationSqlFormatterImpl implements KotlinAnnotationSqlFormatter {

    private static final Set<String> STATEMENT_ANNOTATION_NAMES = Set.of("Select", "Insert", "Update", "Delete");
    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations.";

    @Override
    public @NotNull List<Replacement> collectReplacements(@NotNull PsiFile file,
                                                          @NotNull Document document,
                                                          @NotNull TextRange range,
                                                          @NotNull SqlFormatterFacade facade,
                                                          @NotNull CodeStyleSettings settings,
                                                          @Nullable Integer adaptiveInsertWidth) {
        if (!(file instanceof KtFile ktFile) || !facade.getConfig().isFormatAnnotationSql()) {
            return List.of();
        }
        List<Replacement> result = new ArrayList<>();
        Set<String> importedSimpleNames = new HashSet<>();
        boolean wildcardImport = false;
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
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

        for (KtAnnotationEntry entry : PsiTreeUtil.findChildrenOfType(ktFile, KtAnnotationEntry.class)) {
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
            String baseIndent = MybatisSqlPostFormatProcessor.lineIndentAt(document, expr.getTextRange().getStartOffset());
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

    private static @Nullable String renderKotlinAnnotationValue(KtExpression expr,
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
                return MybatisSqlPostFormatProcessor.renderWithStyle(
                    sql, style, baseIndent, javaIndent, facade, true, true, adaptiveInsertWidth
                );
            }
            if (isTriple) {
                Integer effectiveWidth = MybatisSqlPostFormatProcessor.subtractIndentWidth(
                    adaptiveInsertWidth, baseIndent + javaIndent.indent
                );
                List<String> lines = MybatisSqlPostFormatProcessor.formatSqlLines(sql, facade, effectiveWidth);
                return lines == null ? null : MybatisSqlPostFormatProcessor.renderTextBlock(lines, baseIndent + javaIndent.indent);
            }
            List<String> lines = MybatisSqlPostFormatProcessor.formatSqlLines(sql, facade, adaptiveInsertWidth);
            return lines == null ? null : MybatisSqlPostFormatProcessor.renderSingleLine(lines);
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
                return MybatisSqlPostFormatProcessor.renderWithStyle(
                    sql.toString(), style, baseIndent, javaIndent, facade, true, true, adaptiveInsertWidth
                );
            }
            Integer effectiveWidth = MybatisSqlPostFormatProcessor.subtractIndentWidth(
                adaptiveInsertWidth, baseIndent + javaIndent.indent
            );
            List<String> lines = MybatisSqlPostFormatProcessor.formatSqlLines(sql.toString(), facade, effectiveWidth);
            return lines == null ? null : MybatisSqlPostFormatProcessor.renderArray(lines, baseIndent, baseIndent + javaIndent.indent, true);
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
                return MybatisSqlPostFormatProcessor.renderWithStyle(
                    sql.toString(), style, baseIndent, javaIndent, facade, true, true, adaptiveInsertWidth
                );
            }
            if (hasTriple) {
                Integer effectiveWidth = MybatisSqlPostFormatProcessor.subtractIndentWidth(
                    adaptiveInsertWidth, baseIndent + javaIndent.indent
                );
                List<String> lines = MybatisSqlPostFormatProcessor.formatSqlLines(sql.toString(), facade, effectiveWidth);
                return lines == null ? null : MybatisSqlPostFormatProcessor.renderTextBlock(lines, baseIndent + javaIndent.indent);
            }
            Integer effectiveWidth = MybatisSqlPostFormatProcessor.subtractIndentWidth(
                adaptiveInsertWidth, baseIndent + javaIndent.continuation
            );
            List<String> lines = MybatisSqlPostFormatProcessor.formatSqlLines(sql.toString(), facade, effectiveWidth);
            return lines == null ? null : MybatisSqlPostFormatProcessor.renderConcatenation(lines, baseIndent + javaIndent.continuation);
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
}
