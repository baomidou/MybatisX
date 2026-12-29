package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.intellij.application.options.CodeStyle;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.module.LanguageLevelUtil;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.JavaTokenType;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.PsiPolyadicExpression;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Suggests converting multi-line string arrays or string concatenations inside MyBatis statement annotations
 * ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}) to Java Text Blocks ({@code """..."""})
 * when the containing module's JDK language level is higher than 17.
 */
public class MapperAnnotationTextBlockInspection extends LocalInspectionTool {

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("mapperAnnotation.inspection.textBlock.description");
    }

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        PsiFile file = holder.getFile();
        if (!(file instanceof PsiJavaFile) || DumbService.isDumb(file.getProject()) || !isModuleJdkAbove17(file)) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new PsiElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof PsiAnnotation annotation) {
                    inspectAnnotation(annotation, holder, isOnTheFly);
                }
            }
        };
    }

    static boolean isModuleJdkAbove17(@NotNull PsiFile file) {
        Module module = ModuleUtilCore.findModuleForPsiElement(file);
        LanguageLevel level = module != null
            ? LanguageLevelUtil.getEffectiveLanguageLevel(module)
            : PsiUtil.getLanguageLevel(file);
        return level.isAtLeast(LanguageLevel.JDK_18);
    }

    private static void inspectAnnotation(@NotNull PsiAnnotation annotation,
                                          @NotNull ProblemsHolder holder,
                                          boolean isOnTheFly) {
        if (DumbService.isDumb(annotation.getProject()) || !MapperAnnotationInjector.isStatementAnnotation(annotation)) {
            return;
        }
        if (!(annotation.getParent() instanceof PsiModifierList modifierList)
            || !(modifierList.getParent() instanceof PsiMethod)) {
            return;
        }
        PsiAnnotationMemberValue value = findValue(annotation);
        if (value == null) {
            return;
        }
        List<String> lines = extractConvertibleLines(value);
        if (lines == null) {
            return;
        }
        holder.registerProblem(
            value,
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.message"),
            ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
            new ConvertToTextBlockQuickFix()
        );
    }

    private static @Nullable PsiAnnotationMemberValue findValue(@NotNull PsiAnnotation annotation) {
        for (PsiNameValuePair pair : annotation.getParameterList().getAttributes()) {
            String name = pair.getName();
            if (name == null || "value".equals(name)) {
                return pair.getValue();
            }
        }
        return null;
    }

    /**
     * Extracts lines suitable for a Java Text Block, or returns {@code null} when the annotation value
     * is not a pure multi-line string array or string concatenation (or contains comments / text blocks).
     */
    static @Nullable List<String> extractConvertibleLines(@NotNull PsiAnnotationMemberValue value) {
        if (value instanceof PsiArrayInitializerMemberValue array) {
            PsiAnnotationMemberValue[] initializers = array.getInitializers();
            if (initializers.length == 0 || PsiTreeUtil.findChildOfType(array, PsiComment.class) != null) {
                return null;
            }
            if (initializers.length == 1) {
                if (initializers[0] instanceof PsiPolyadicExpression poly) {
                    return extractConcatLines(poly);
                }
                return null;
            }
            List<String> lines = new ArrayList<>(initializers.length);
            for (PsiAnnotationMemberValue initializer : initializers) {
                String elementText = extractPureStringValue(initializer);
                if (elementText == null) {
                    return null;
                }
                appendSplitLines(elementText, lines);
            }
            return lines.size() >= 2 ? lines : null;
        }
        if (value instanceof PsiPolyadicExpression poly) {
            return extractConcatLines(poly);
        }
        return null;
    }

    private static @Nullable List<String> extractConcatLines(@NotNull PsiPolyadicExpression poly) {
        if (poly.getOperationTokenType() != JavaTokenType.PLUS
            || PsiTreeUtil.findChildOfType(poly, PsiComment.class) != null) {
            return null;
        }
        PsiExpression[] operands = poly.getOperands();
        if (operands.length < 2) {
            return null;
        }
        List<String> lines = new ArrayList<>(operands.length);
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        for (PsiExpression operand : operands) {
            if (!(operand instanceof PsiLiteralExpression literal)
                || literal.isTextBlock()
                || !(literal.getValue() instanceof String part)) {
                return null;
            }
            String[] segments = part.split("\\r?\\n", -1);
            for (int i = 0; i < segments.length; i++) {
                String segment = segments[i];
                if (i > 0) {
                    lines.add(StringUtil.trimTrailing(current.toString()));
                    current.setLength(0);
                    current.append(segment);
                    inSingleQuote = toggleSingleQuotes(inSingleQuote, segment);
                    continue;
                }
                if (current.length() > 0 && !segment.isEmpty() && !inSingleQuote) {
                    char prevLast = current.charAt(current.length() - 1);
                    char nextFirst = segment.charAt(0);
                    if (Character.isWhitespace(prevLast) || Character.isWhitespace(nextFirst)) {
                        lines.add(StringUtil.trimTrailing(current.toString()));
                        current.setLength(0);
                        // Strip only the boundary separator space when breaking onto a new line
                        String nextLine = Character.isWhitespace(nextFirst) ? stripSingleLeadingSpace(segment) : segment;
                        current.append(nextLine);
                        inSingleQuote = toggleSingleQuotes(false, nextLine);
                        continue;
                    }
                }
                current.append(segment);
                inSingleQuote = toggleSingleQuotes(inSingleQuote, segment);
            }
        }
        lines.add(StringUtil.trimTrailing(current.toString()));
        return lines.size() >= 2 ? lines : null;
    }

    private static boolean toggleSingleQuotes(boolean inSingleQuote, @NotNull String text) {
        boolean state = inSingleQuote;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\'') {
                state = !state;
            }
        }
        return state;
    }

    private static @Nullable String extractPureStringValue(@NotNull PsiAnnotationMemberValue value) {
        if (value instanceof PsiLiteralExpression literal) {
            if (literal.isTextBlock() || !(literal.getValue() instanceof String s)) {
                return null;
            }
            return s;
        }
        if (value instanceof PsiPolyadicExpression poly && poly.getOperationTokenType() == JavaTokenType.PLUS) {
            StringBuilder combined = new StringBuilder();
            for (PsiExpression operand : poly.getOperands()) {
                if (!(operand instanceof PsiLiteralExpression literal)
                    || literal.isTextBlock()
                    || !(literal.getValue() instanceof String part)) {
                    return null;
                }
                combined.append(part);
            }
            return combined.toString();
        }
        return null;
    }

    private static void appendSplitLines(@NotNull String text, @NotNull List<String> out) {
        String[] parts = text.split("\\r?\\n", -1);
        for (String part : parts) {
            out.add(StringUtil.trimTrailing(part));
        }
    }

    private static String stripSingleLeadingSpace(@NotNull String text) {
        if (!text.isEmpty() && text.charAt(0) == ' ') {
            return text.substring(1);
        }
        return text;
    }

    private static final class ConvertToTextBlockQuickFix implements LocalQuickFix {

        @Override
        public @NotNull String getName() {
            return MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix");
        }

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.family");
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (!(element instanceof PsiAnnotationMemberValue value)) {
                return;
            }
            List<String> lines = extractConvertibleLines(value);
            if (lines == null) {
                return;
            }
            PsiFile file = value.getContainingFile();
            if (file == null) {
                return;
            }
            Document document = PsiDocumentManager.getInstance(project).getDocument(file);
            if (document == null) {
                return;
            }
            PsiAnnotation annotation = PsiTreeUtil.getParentOfType(value, PsiAnnotation.class);
            TextRange valueRange = value.getTextRange();
            int indentAnchorOffset = annotation != null
                ? annotation.getTextRange().getStartOffset()
                : valueRange.getStartOffset();
            String baseIndent = MybatisSqlPostFormatProcessor.lineIndentAt(document, indentAnchorOffset);
            CommonCodeStyleSettings.IndentOptions indentOptions = CodeStyle.getIndentOptions(file);
            MybatisSqlPostFormatProcessor.JavaIndent javaIndent =
                new MybatisSqlPostFormatProcessor.JavaIndent(indentOptions);
            String textBlock = MybatisSqlPostFormatProcessor.renderTextBlock(lines, baseIndent + javaIndent.indent);
            document.replaceString(valueRange.getStartOffset(), valueRange.getEndOffset(), textBlock);
            PsiDocumentManager.getInstance(project).commitDocument(document);
        }
    }
}
