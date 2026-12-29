package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.intellij.application.options.CodeStyle;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.module.LanguageLevelUtil;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileVisitor;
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
import com.intellij.psi.PsiManager;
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
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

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
        if (!(file instanceof PsiJavaFile javaFile) || DumbService.isDumb(file.getProject()) || !isModuleJdkAbove17(file)) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new PsiElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof PsiAnnotation annotation) {
                    inspectAnnotation(javaFile, annotation, holder);
                }
            }
        };
    }

    public static boolean isModuleJdkAbove17(@NotNull PsiFile file) {
        Module module = ModuleUtilCore.findModuleForPsiElement(file);
        LanguageLevel level = resolveLanguageLevel(module, file);
        return level.isAtLeast(LanguageLevel.JDK_18);
    }

    public static boolean isModuleJdkAbove17(@NotNull Project project, @NotNull VirtualFile file) {
        Module module = ModuleUtilCore.findModuleForFile(file, project);
        LanguageLevel level = module != null
            ? LanguageLevelUtil.getEffectiveLanguageLevel(module)
            : PsiUtil.getLanguageLevel(project);
        return level.isAtLeast(LanguageLevel.JDK_18);
    }

    public static @NotNull LanguageLevel resolveLanguageLevel(@Nullable Module module, @NotNull PsiFile file) {
        return module != null
            ? LanguageLevelUtil.getEffectiveLanguageLevel(module)
            : PsiUtil.getLanguageLevel(file);
    }

    public static @NotNull LanguageLevel resolveLanguageLevel(@NotNull Project project, @NotNull VirtualFile file) {
        Module module = ModuleUtilCore.findModuleForFile(file, project);
        return module != null
            ? LanguageLevelUtil.getEffectiveLanguageLevel(module)
            : PsiUtil.getLanguageLevel(project);
    }

    private static void inspectAnnotation(@NotNull PsiJavaFile javaFile,
                                          @NotNull PsiAnnotation annotation,
                                          @NotNull ProblemsHolder holder) {
        if (DumbService.isDumb(annotation.getProject())) {
            return;
        }
        ConvertibleAnnotation convertible = resolveConvertibleAnnotation(annotation);
        if (convertible == null) {
            return;
        }
        int totalInFile = countConvertibleAnnotations(javaFile);
        LocalQuickFix[] fixes = totalInFile >= 2
            ? new LocalQuickFix[]{
                new ConvertToTextBlockQuickFix(),
                new ConvertFileToTextBlockQuickFix(totalInFile)
            }
            : new LocalQuickFix[]{new ConvertToTextBlockQuickFix()};

        holder.registerProblem(
            convertible.value(),
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.message"),
            ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
            fixes
        );
    }

    public static @Nullable ConvertibleAnnotation resolveConvertibleAnnotation(@NotNull PsiAnnotation annotation) {
        if (!MapperAnnotationInjector.isStatementAnnotation(annotation)) {
            return null;
        }
        if (!(annotation.getParent() instanceof PsiModifierList modifierList)
            || !(modifierList.getParent() instanceof PsiMethod)) {
            return null;
        }
        PsiAnnotationMemberValue value = findValue(annotation);
        if (value == null) {
            return null;
        }
        List<String> lines = extractConvertibleLines(value);
        if (lines == null) {
            return null;
        }
        return new ConvertibleAnnotation(annotation, value, lines);
    }

    public static @NotNull List<ConvertibleAnnotation> findConvertibleAnnotations(@NotNull PsiJavaFile javaFile) {
        List<ConvertibleAnnotation> result = new ArrayList<>();
        for (PsiAnnotation annotation : PsiTreeUtil.findChildrenOfType(javaFile, PsiAnnotation.class)) {
            ConvertibleAnnotation convertible = resolveConvertibleAnnotation(annotation);
            if (convertible != null) {
                result.add(convertible);
            }
        }
        return result;
    }

    public static int countConvertibleAnnotations(@NotNull PsiJavaFile javaFile) {
        int count = 0;
        for (PsiAnnotation annotation : PsiTreeUtil.findChildrenOfType(javaFile, PsiAnnotation.class)) {
            if (resolveConvertibleAnnotation(annotation) != null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Converts a single annotation value expression to a Java Text Block inside the current write action.
     */
    public static boolean convertAnnotationValue(@NotNull Project project, @NotNull PsiAnnotationMemberValue value) {
        List<String> lines = extractConvertibleLines(value);
        if (lines == null) {
            return false;
        }
        PsiFile file = value.getContainingFile();
        if (file == null) {
            return false;
        }
        Document document = PsiDocumentManager.getInstance(project).getDocument(file);
        if (document == null) {
            return false;
        }
        TextRange valueRange = value.getTextRange();
        String textBlock = renderTextBlockForValue(file, document, value, lines);
        document.replaceString(valueRange.getStartOffset(), valueRange.getEndOffset(), textBlock);
        PsiDocumentManager.getInstance(project).commitDocument(document);
        if (file.isPhysical()) {
            DaemonCodeAnalyzer.getInstance(project).restart(file);
        }
        return true;
    }

    /**
     * Converts all convertible MyBatis statement annotations in {@code javaFile} in one undoable command.
     */
    public static int convertFile(@NotNull Project project, @NotNull PsiJavaFile javaFile) {
        if (!isModuleJdkAbove17(javaFile)) {
            return 0;
        }
        Document document = PsiDocumentManager.getInstance(project).getDocument(javaFile);
        if (document == null) {
            return 0;
        }
        List<Replacement> replacements = collectFileReplacements(javaFile, document);
        if (replacements.isEmpty()) {
            return 0;
        }
        WriteCommandAction.runWriteCommandAction(
            project,
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.family"),
            null,
            () -> {
                applyReplacements(project, javaFile, document, replacements);
            }
        );
        return replacements.size();
    }

    /**
     * Converts all convertible MyBatis statement annotations across the given Java files
     * inside a single undoable write command (supporting Ctrl+Z rollback).
     */
    public static @NotNull BatchConvertResult convertFiles(@NotNull Project project,
                                                           @NotNull Collection<VirtualFile> virtualFiles) {
        PsiManager psiManager = PsiManager.getInstance(project);
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        List<PendingFileEdit> pending = new ArrayList<>();
        int skippedJdkCount = 0;

        for (VirtualFile vf : virtualFiles) {
            if (!vf.isValid() || vf.isDirectory() || !"java".equalsIgnoreCase(vf.getExtension())) {
                continue;
            }
            if (!isModuleJdkAbove17(project, vf)) {
                skippedJdkCount++;
                continue;
            }
            PsiFile psiFile = psiManager.findFile(vf);
            if (!(psiFile instanceof PsiJavaFile javaFile)) {
                continue;
            }
            Document document = docManager.getDocument(javaFile);
            if (document == null) {
                document = FileDocumentManager.getInstance().getDocument(vf);
            }
            if (document == null) {
                continue;
            }
            if (docManager.isUncommited(document)) {
                docManager.commitDocument(document);
            }
            List<Replacement> replacements = collectFileReplacements(javaFile, document);
            if (!replacements.isEmpty()) {
                pending.add(new PendingFileEdit(javaFile, document, replacements));
            }
        }

        if (pending.isEmpty()) {
            return new BatchConvertResult(0, 0, skippedJdkCount);
        }

        int totalAnnotations = 0;
        for (PendingFileEdit edit : pending) {
            totalAnnotations += edit.replacements().size();
        }
        final int convertedFiles = pending.size();
        final int convertedAnnotations = totalAnnotations;

        WriteCommandAction.runWriteCommandAction(
            project,
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.action.command"),
            null,
            () -> {
                for (PendingFileEdit edit : pending) {
                    applyReplacements(project, edit.javaFile(), edit.document(), edit.replacements());
                }
            }
        );

        return new BatchConvertResult(convertedFiles, convertedAnnotations, skippedJdkCount);
    }

    /**
     * Scans the given files/directories for Java source files with convertible MyBatis annotations.
     */
    public static @NotNull ScanResult scanTargets(@NotNull Project project,
                                                  @NotNull Collection<VirtualFile> roots,
                                                  @Nullable ProgressIndicator indicator) {
        Set<VirtualFile> uniqueJavaFiles = new LinkedHashSet<>();
        ProjectFileIndex fileIndex = ProjectFileIndex.getInstance(project);
        for (VirtualFile root : roots) {
            if (!root.isValid()) {
                continue;
            }
            VfsUtilCore.visitChildrenRecursively(root, new VirtualFileVisitor<Void>() {
                @Override
                public boolean visitFile(@NotNull VirtualFile file) {
                    if (indicator != null) {
                        indicator.checkCanceled();
                    }
                    if (file.isDirectory()) {
                        return !fileIndex.isExcluded(file);
                    }
                    if ("java".equalsIgnoreCase(file.getExtension()) && fileIndex.isInSourceContent(file)) {
                        uniqueJavaFiles.add(file);
                    }
                    return false;
                }
            });
        }

        PsiManager psiManager = PsiManager.getInstance(project);
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        VirtualFile baseDir = resolveProjectBaseDir(project);

        List<FileEntry> entries = new ArrayList<>();
        int skippedJdkFiles = 0;
        int totalJavaFiles = uniqueJavaFiles.size();
        int idx = 0;

        for (VirtualFile vf : uniqueJavaFiles) {
            if (indicator != null) {
                indicator.checkCanceled();
                indicator.setFraction(totalJavaFiles > 0 ? (double) idx / totalJavaFiles : 0);
                indicator.setText2(vf.getName());
            }
            idx++;

            LanguageLevel level = resolveLanguageLevel(project, vf);
            if (!level.isAtLeast(LanguageLevel.JDK_18)) {
                skippedJdkFiles++;
                continue;
            }
            PsiFile psiFile = psiManager.findFile(vf);
            if (!(psiFile instanceof PsiJavaFile javaFile)) {
                continue;
            }
            Document document = docManager.getDocument(javaFile);
            if (document != null && docManager.isUncommited(document)) {
                docManager.commitDocument(document);
            }
            int count = countConvertibleAnnotations(javaFile);
            if (count > 0) {
                String displayPath = computeRelativePath(baseDir, vf);
                entries.add(new FileEntry(vf, displayPath, level, count));
            }
        }

        entries.sort(Comparator.comparing(FileEntry::relativePath));
        return new ScanResult(totalJavaFiles, skippedJdkFiles, entries);
    }

    private static @Nullable VirtualFile resolveProjectBaseDir(@NotNull Project project) {
        String basePath = project.getBasePath();
        if (basePath == null) {
            return null;
        }
        return com.intellij.openapi.vfs.LocalFileSystem.getInstance().findFileByPath(basePath);
    }

    private static @NotNull String computeRelativePath(@Nullable VirtualFile baseDir, @NotNull VirtualFile file) {
        if (baseDir != null) {
            String rel = VfsUtilCore.getRelativePath(file, baseDir, '/');
            if (rel != null && !rel.isEmpty()) {
                return rel;
            }
        }
        return file.getPath();
    }

    private static @NotNull List<Replacement> collectFileReplacements(@NotNull PsiJavaFile javaFile,
                                                                      @NotNull Document document) {
        List<ConvertibleAnnotation> annotations = findConvertibleAnnotations(javaFile);
        List<Replacement> replacements = new ArrayList<>(annotations.size());
        for (ConvertibleAnnotation convertible : annotations) {
            TextRange valueRange = convertible.value().getTextRange();
            String textBlock = renderTextBlockForValue(javaFile, document, convertible.value(), convertible.lines());
            replacements.add(new Replacement(valueRange, textBlock));
        }
        // Apply from bottom to top so earlier offsets remain valid
        replacements.sort(Comparator.comparingInt((Replacement r) -> r.range().getStartOffset()).reversed());
        return replacements;
    }

    private static void applyReplacements(@NotNull Project project,
                                          @NotNull PsiJavaFile javaFile,
                                          @NotNull Document document,
                                          @NotNull List<Replacement> replacements) {
        for (Replacement r : replacements) {
            document.replaceString(r.range().getStartOffset(), r.range().getEndOffset(), r.text());
        }
        PsiDocumentManager.getInstance(project).commitDocument(document);
        if (javaFile.isPhysical()) {
            DaemonCodeAnalyzer.getInstance(project).restart(javaFile);
        }
    }

    private static @NotNull String renderTextBlockForValue(@NotNull PsiFile file,
                                                           @NotNull Document document,
                                                           @NotNull PsiAnnotationMemberValue value,
                                                           @NotNull List<String> lines) {
        PsiAnnotation annotation = PsiTreeUtil.getParentOfType(value, PsiAnnotation.class);
        int indentAnchorOffset = annotation != null
            ? annotation.getTextRange().getStartOffset()
            : value.getTextRange().getStartOffset();
        String baseIndent = MybatisSqlPostFormatProcessor.lineIndentAt(document, indentAnchorOffset);
        CommonCodeStyleSettings.IndentOptions indentOptions = CodeStyle.getIndentOptions(file);
        MybatisSqlPostFormatProcessor.JavaIndent javaIndent =
            new MybatisSqlPostFormatProcessor.JavaIndent(indentOptions);
        return MybatisSqlPostFormatProcessor.renderTextBlock(lines, baseIndent + javaIndent.indent);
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

    public record ConvertibleAnnotation(@NotNull PsiAnnotation annotation,
                                        @NotNull PsiAnnotationMemberValue value,
                                        @NotNull List<String> lines) {
    }

    public record FileEntry(@NotNull VirtualFile file,
                            @NotNull String relativePath,
                            @NotNull LanguageLevel languageLevel,
                            int annotationCount) {
    }

    public record ScanResult(int totalJavaFiles,
                             int skippedJdkFiles,
                             @NotNull List<FileEntry> entries) {
        public int totalAnnotations() {
            int sum = 0;
            for (FileEntry entry : entries) {
                sum += entry.annotationCount();
            }
            return sum;
        }
    }

    public record BatchConvertResult(int convertedFiles,
                                     int convertedAnnotations,
                                     int skippedJdkFiles) {
    }

    private record Replacement(@NotNull TextRange range, @NotNull String text) {
    }

    private record PendingFileEdit(@NotNull PsiJavaFile javaFile,
                                   @NotNull Document document,
                                   @NotNull List<Replacement> replacements) {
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
            convertAnnotationValue(project, value);
        }
    }

    private static final class ConvertFileToTextBlockQuickFix implements LocalQuickFix {

        private final int totalInFile;

        private ConvertFileToTextBlockQuickFix(int totalInFile) {
            this.totalInFile = totalInFile;
        }

        @Override
        public @NotNull String getName() {
            return MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.file", totalInFile);
        }

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.family");
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (element == null || !(element.getContainingFile() instanceof PsiJavaFile javaFile)) {
                return;
            }
            convertFile(project, javaFile);
        }
    }
}
