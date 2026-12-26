package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperXmlOgnlSingleCharScanner.Finding;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperXmlOgnlSingleCharScanner.Kind;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.intention.PriorityAction;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Inspects OGNL expressions inside MyBatis Mapper XML dynamic tags ({@code <if test="...">},
 * {@code <when test="...">}, {@code <bind value="..."/>}) for single-character single-quoted
 * literals ({@code 'a'}, {@code '1'}) compared with non-{@code char}/{@code Character} operands.
 * <p>
 * Reports them at {@code ERROR} severity with red underline and quick-fixes:
 * <ul>
 *     <li>Append {@code .toString()} (e.g. {@code 'a'} &rarr; {@code 'a'.toString()})</li>
 *     <li>Convert outer XML attribute to single quotes with double-quoted OGNL strings
 *         (e.g. {@code test="skuCode != 'a'"} &rarr; {@code test='skuCode != "a"'})</li>
 *     <li>Replace with XML {@code &quot;} entities (e.g. {@code 'a'} &rarr; {@code &quot;a&quot;})</li>
 *     <li>For numeric operand + digit char, replace with numeric literal (e.g. {@code '1'} &rarr; {@code 1})</li>
 * </ul>
 */
public class MapperXmlOgnlSingleCharInspection extends LocalInspectionTool implements DumbAware {

    private static final Set<String> NUMERIC_BOXED_TYPES = Set.of(
        "java.lang.Byte", "Byte",
        "java.lang.Short", "Short",
        "java.lang.Integer", "Integer",
        "java.lang.Long", "Long",
        "java.lang.Float", "Float",
        "java.lang.Double", "Double",
        "java.math.BigDecimal", "BigDecimal",
        "java.math.BigInteger", "BigInteger",
        "java.lang.Number", "Number"
    );

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.description");
    }

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        PsiFile file = holder.getFile();
        if (!(file instanceof XmlFile) || !DomUtils.isMybatisFile(file)) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new PsiElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof XmlAttributeValue attributeValue && isTargetOgnlAttribute(attributeValue)) {
                    inspectAttributeValue(attributeValue, holder, isOnTheFly);
                }
            }
        };
    }

    private static boolean isTargetOgnlAttribute(@NotNull XmlAttributeValue attributeValue) {
        PsiElement parent = attributeValue.getParent();
        if (!(parent instanceof XmlAttribute attr)) {
            return false;
        }
        XmlTag tag = attr.getParent();
        if (tag == null) {
            return false;
        }
        String attrName = attr.getName();
        String tagName = tag.getName();
        if ("test".equals(attrName)) {
            return "if".equals(tagName) || "when".equals(tagName);
        }
        return "value".equals(attrName) && "bind".equals(tagName);
    }

    private static void inspectAttributeValue(@NotNull XmlAttributeValue attributeValue,
                                              @NotNull ProblemsHolder holder,
                                              boolean isOnTheFly) {
        String rawAttrText = attributeValue.getText();
        if (rawAttrText == null || rawAttrText.length() < 3) {
            return;
        }
        char outerQuote = rawAttrText.charAt(0);
        if ((outerQuote != '"' && outerQuote != '\'')
            || rawAttrText.charAt(rawAttrText.length() - 1) != outerQuote) {
            return;
        }
        String rawInnerContent = rawAttrText.substring(1, rawAttrText.length() - 1);
        List<Finding> findings = MapperXmlOgnlSingleCharScanner.scanExpression(rawInnerContent);
        if (findings.isEmpty()) {
            return;
        }

        Project project = attributeValue.getProject();
        boolean dumb = DumbService.isDumb(project);
        String convertedOuterSingleQuotes = outerQuote == '"'
            ? MapperXmlOgnlSingleCharScanner.convertAttributeToSingleQuotes(rawAttrText)
            : null;

        for (Finding finding : findings) {
            PsiType otherType = dumb ? null : resolveOperandType(attributeValue, finding.otherOperandExpr());
            if (isCharType(otherType)) {
                continue;
            }
            boolean isNumeric = isNumericType(otherType);

            TextRange highlightRange = new TextRange(
                1 + finding.highlightStart(),
                1 + finding.highlightEnd()
            );
            TextRange literalRangeInAttr = new TextRange(
                1 + finding.literalStart(),
                1 + finding.literalEnd()
            );

            String message = buildErrorMessage(finding);
            LocalQuickFix[] fixes = buildQuickFixes(
                finding,
                outerQuote,
                literalRangeInAttr,
                convertedOuterSingleQuotes,
                isNumeric
            );

            ProblemDescriptor descriptor = holder.getManager().createProblemDescriptor(
                attributeValue,
                highlightRange,
                message,
                ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
                isOnTheFly,
                fixes
            );
            holder.registerProblem(descriptor);
        }
    }

    private static @Nullable PsiType resolveOperandType(@NotNull XmlAttributeValue attributeValue,
                                                        @Nullable String operandExpr) {
        if (operandExpr == null || operandExpr.isBlank()) {
            return null;
        }
        String trimmed = operandExpr.trim();
        // Only resolve straightforward property/method paths to avoid false matches on complex expressions
        if (trimmed.contains(" ") || trimmed.contains("+") || trimmed.contains("-")) {
            return null;
        }
        String lookup = trimmed;
        if (lookup.endsWith("()")) {
            lookup = lookup.substring(0, lookup.length() - 2);
        }
        if (lookup.isEmpty() || lookup.contains("(")) {
            return null;
        }
        PsiElement resolved = OgnlUtils.resolveExpression(attributeValue, lookup);
        return resolved != null ? OgnlUtils.getType(resolved) : null;
    }

    private static boolean isCharType(@Nullable PsiType type) {
        if (type == null) {
            return false;
        }
        String canonical = type.getCanonicalText();
        return PsiTypes.charType().equals(type)
            || "java.lang.Character".equals(canonical)
            || "Character".equals(canonical);
    }

    private static boolean isNumericType(@Nullable PsiType type) {
        if (type == null) {
            return false;
        }
        if (PsiTypes.byteType().equals(type)
            || PsiTypes.shortType().equals(type)
            || PsiTypes.intType().equals(type)
            || PsiTypes.longType().equals(type)
            || PsiTypes.floatType().equals(type)
            || PsiTypes.doubleType().equals(type)) {
            return true;
        }
        return NUMERIC_BOXED_TYPES.contains(type.getCanonicalText());
    }

    private static @NotNull String buildErrorMessage(@NotNull Finding finding) {
        String displayLiteral = "'" + finding.rawInner() + "'";
        return switch (finding.kind()) {
            case COMPARISON_DIGIT -> MybatisXBundle.message(
                "mapperXml.inspection.ognlSingleChar.message.digit",
                displayLiteral,
                String.valueOf((int) finding.charValue())
            );
            case COMPARISON_NON_DIGIT -> MybatisXBundle.message(
                "mapperXml.inspection.ognlSingleChar.message.nonDigit",
                displayLiteral
            );
            case EQUALS_CALL -> MybatisXBundle.message(
                "mapperXml.inspection.ognlSingleChar.message.equals",
                displayLiteral
            );
        };
    }

    private static LocalQuickFix @NotNull [] buildQuickFixes(@NotNull Finding finding,
                                                             char outerQuote,
                                                             @NotNull TextRange literalRangeInAttr,
                                                             @Nullable String convertedOuterSingleQuotes,
                                                             boolean isNumeric) {
        List<LocalQuickFix> fixes = new ArrayList<>(4);
        String displayLiteral = "'" + finding.rawInner() + "'";
        boolean numericFixPreferred = isNumeric && finding.kind() == Kind.COMPARISON_DIGIT && finding.isDigitChar();

        if (numericFixPreferred) {
            String digitStr = String.valueOf(finding.charValue());
            fixes.add(new ReplaceLiteralInAttrFix(
                literalRangeInAttr,
                finding.rawLiteral(),
                digitStr,
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.numeric", displayLiteral, digitStr),
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.numeric.family"),
                PriorityAction.Priority.HIGH
            ));
        }

        // Primary universal fix: append .toString()
        String toStringReplacement = finding.rawLiteral() + ".toString()";
        fixes.add(new ReplaceLiteralInAttrFix(
            literalRangeInAttr,
            finding.rawLiteral(),
            toStringReplacement,
            MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.toString", displayLiteral, displayLiteral + ".toString()"),
            MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.toString.family"),
            numericFixPreferred ? PriorityAction.Priority.NORMAL : PriorityAction.Priority.HIGH
        ));

        // Idiomatic XML outer single-quote swap: test="... 'a' ..." -> test='... "a" ...'
        if (outerQuote == '"' && convertedOuterSingleQuotes != null) {
            String doubleQuotedDisplay = "\"" + escapeForDoubleQuotes(finding.rawInner()) + "\"";
            fixes.add(new ConvertOuterQuotesFix(
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.outerSingleQuotes", displayLiteral, doubleQuotedDisplay),
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.outerSingleQuotes.family")
            ));
        }

        // Direct double quotes when outer XML attribute already uses single quotes (e.g. &apos;a&apos; -> "a")
        if (outerQuote == '\'' && finding.charValue() != '"') {
            String doubleQuoted = "\"" + escapeForDoubleQuotes(finding.rawInner()) + "\"";
            fixes.add(new ReplaceLiteralInAttrFix(
                literalRangeInAttr,
                finding.rawLiteral(),
                doubleQuoted,
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.doubleQuotes", displayLiteral, doubleQuoted),
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.doubleQuotes.family"),
                PriorityAction.Priority.NORMAL
            ));
        }

        // XML entity &quot;x&quot; when outer XML attribute uses double quotes
        if (outerQuote == '"' && finding.charValue() != '"') {
            String quotEntity = "&quot;" + escapeForDoubleQuotes(finding.rawInner()) + "&quot;";
            fixes.add(new ReplaceLiteralInAttrFix(
                literalRangeInAttr,
                finding.rawLiteral(),
                quotEntity,
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.quotEntity", displayLiteral, quotEntity),
                MybatisXBundle.message("mapperXml.inspection.ognlSingleChar.fix.quotEntity.family"),
                PriorityAction.Priority.LOW
            ));
        }

        return fixes.toArray(LocalQuickFix.EMPTY_ARRAY);
    }

    private static @NotNull String escapeForDoubleQuotes(@NotNull String rawInner) {
        if ("\\'".equals(rawInner)) {
            return "'";
        }
        if ("\"".equals(rawInner)) {
            return "\\\"";
        }
        return rawInner;
    }

    private static final class ReplaceLiteralInAttrFix implements LocalQuickFix, PriorityAction {

        private final TextRange literalRangeInAttr;
        private final String expectedLiteral;
        private final String replacement;
        private final String name;
        private final String familyName;
        private final Priority priority;

        private ReplaceLiteralInAttrFix(@NotNull TextRange literalRangeInAttr,
                                        @NotNull String expectedLiteral,
                                        @NotNull String replacement,
                                        @NotNull String name,
                                        @NotNull String familyName,
                                        @NotNull Priority priority) {
            this.literalRangeInAttr = literalRangeInAttr;
            this.expectedLiteral = expectedLiteral;
            this.replacement = replacement;
            this.name = name;
            this.familyName = familyName;
            this.priority = priority;
        }

        @Override
        public @NotNull Priority getPriority() {
            return priority;
        }

        @Override
        public @NotNull String getName() {
            return name;
        }

        @Override
        public @NotNull String getFamilyName() {
            return familyName;
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (!(element instanceof XmlAttributeValue attrValue)) {
                return;
            }
            PsiFile file = attrValue.getContainingFile();
            if (file == null) {
                return;
            }
            Document document = PsiDocumentManager.getInstance(project).getDocument(file);
            if (document == null) {
                return;
            }
            int baseOffset = attrValue.getTextRange().getStartOffset();
            int start = baseOffset + literalRangeInAttr.getStartOffset();
            int end = baseOffset + literalRangeInAttr.getEndOffset();
            if (start < 0 || end > document.getTextLength() || start >= end) {
                return;
            }
            String actual = document.getCharsSequence().subSequence(start, end).toString();
            if (!expectedLiteral.equals(actual)) {
                return;
            }
            document.replaceString(start, end, replacement);
            commitAndRestart(project, file, document);
        }
    }

    private static final class ConvertOuterQuotesFix implements LocalQuickFix, PriorityAction {

        private final String name;
        private final String familyName;

        private ConvertOuterQuotesFix(@NotNull String name, @NotNull String familyName) {
            this.name = name;
            this.familyName = familyName;
        }

        @Override
        public @NotNull Priority getPriority() {
            return Priority.NORMAL;
        }

        @Override
        public @NotNull String getName() {
            return name;
        }

        @Override
        public @NotNull String getFamilyName() {
            return familyName;
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (!(element instanceof XmlAttributeValue attrValue)) {
                return;
            }
            PsiFile file = attrValue.getContainingFile();
            if (file == null) {
                return;
            }
            Document document = PsiDocumentManager.getInstance(project).getDocument(file);
            if (document == null) {
                return;
            }
            TextRange attrRange = attrValue.getTextRange();
            int start = attrRange.getStartOffset();
            int end = attrRange.getEndOffset();
            if (start < 0 || end > document.getTextLength() || start >= end) {
                return;
            }
            String currentText = document.getCharsSequence().subSequence(start, end).toString();
            String converted = MapperXmlOgnlSingleCharScanner.convertAttributeToSingleQuotes(currentText);
            if (converted == null) {
                return;
            }
            document.replaceString(start, end, converted);
            commitAndRestart(project, file, document);
        }
    }

    private static void commitAndRestart(@NotNull Project project, @NotNull PsiFile file, @NotNull Document document) {
        if (file.isPhysical()) {
            PsiDocumentManager.getInstance(project).commitDocument(document);
            DaemonCodeAnalyzer.getInstance(project).restart(file);
        }
    }
}
