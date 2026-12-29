package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.AnnotationSqlValidationSupport;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.AnnotationSqlValidationSupport.AssembledSql;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.AnnotationSqlValidationSupport.Fragment;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.PsiPolyadicExpression;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Shared PSI helper for Java and Kotlin MyBatis SQL statement annotations
 * ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}), supporting
 * single-line strings, text blocks, concatenations, arrays, and {@code <script>} blocks.
 * <p>
 * Contains zero {@code com.intellij.database.*} or {@code org.jetbrains.kotlin.*} imports.
 */
public final class MapperAnnotationSqlSupport {

    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations";
    private static final String MYBATIS_ANNOTATIONS_PREFIX = MYBATIS_ANNOTATIONS_PKG + ".";
    private static final Set<String> STATEMENT_SIMPLE_NAMES = Set.of("Select", "Insert", "Update", "Delete");

    public record AnnotationSqlStatement(
        @NotNull PsiFile hostFile,
        @Nullable VirtualFile virtualFile,
        @Nullable String filePath,
        @Nullable String statementId,
        @NotNull String sqlOrXmlBody,
        int bodyCaretOffset,
        boolean scriptXml
    ) {
    }

    private MapperAnnotationSqlSupport() {
    }

    public static boolean isSupportedCodeFile(@Nullable VirtualFile file) {
        if (file == null || !file.isValid() || file.isDirectory()) {
            return false;
        }
        String ext = file.getExtension();
        return "java".equalsIgnoreCase(ext) || "kt".equalsIgnoreCase(ext);
    }

    public static boolean hasStatementAnnotation(@Nullable PsiFile file) {
        if (file == null || !file.isValid()) {
            return false;
        }
        if (file instanceof PsiJavaFile javaFile) {
            if (!mayImportOrMentionMybatisStatementAnnotation(javaFile)) {
                return false;
            }
            for (PsiAnnotation annotation : PsiTreeUtil.findChildrenOfType(javaFile, PsiAnnotation.class)) {
                if (isStatementAnnotation(annotation)) {
                    return true;
                }
            }
            return false;
        }
        KotlinAnnotationSqlSupport kotlin = getKotlinSupport(file);
        return kotlin != null && kotlin.hasStatementAnnotation(file);
    }

    public static @Nullable String resolveStatementIdAtOffset(@Nullable PsiFile file, int offset) {
        if (file == null || !file.isValid()) {
            return null;
        }
        if (file instanceof PsiJavaFile) {
            int len = file.getTextLength();
            if (len <= 0) {
                return null;
            }
            int safeOffset = Math.max(0, Math.min(offset, len - 1));
            PsiElement leaf = file.findElementAt(safeOffset);
            if (leaf == null) {
                return null;
            }
            PsiMethod method = PsiTreeUtil.getParentOfType(leaf, PsiMethod.class, false);
            if (method == null) {
                return null;
            }
            for (PsiAnnotation annotation : method.getModifierList().getAnnotations()) {
                if (isStatementAnnotation(annotation)) {
                    String name = method.getName();
                    return name.isBlank() ? null : name.trim();
                }
            }
            return null;
        }
        KotlinAnnotationSqlSupport kotlin = getKotlinSupport(file);
        return kotlin != null ? kotlin.resolveStatementIdAtOffset(file, offset) : null;
    }

    public static @Nullable String findEnclosingStatementId(@Nullable PsiElement element) {
        if (element == null || !element.isValid()) {
            return null;
        }
        PsiFile file = element.getContainingFile();
        if (file instanceof PsiJavaFile) {
            PsiMethod method = PsiTreeUtil.getParentOfType(element, PsiMethod.class, false);
            if (method == null) {
                return null;
            }
            for (PsiAnnotation annotation : method.getModifierList().getAnnotations()) {
                if (isStatementAnnotation(annotation)) {
                    String name = method.getName();
                    return name.isBlank() ? null : name.trim();
                }
            }
            return null;
        }
        KotlinAnnotationSqlSupport kotlin = getKotlinSupport(file);
        return kotlin != null ? kotlin.findEnclosingStatementId(element) : null;
    }

    public static boolean isInsideStatementAnnotationLiteral(@Nullable PsiFile file, int hostOffset) {
        if (file == null || !file.isValid()) {
            return false;
        }
        if (file instanceof PsiJavaFile) {
            return resolveJavaStatementAtOffset(file, hostOffset) != null;
        }
        KotlinAnnotationSqlSupport kotlin = getKotlinSupport(file);
        return kotlin != null && kotlin.isInsideStatementAnnotationLiteral(file, hostOffset);
    }

    /**
     * Resolves an enclosing Java or Kotlin MyBatis statement annotation and maps the caret
     * (whether coming from an injected SQL/MyBatisXSql/XML file or directly from the host file)
     * into the assembled SQL or {@code <script>} XML body.
     */
    public static @Nullable AnnotationSqlStatement resolveStatementContext(@NotNull PsiElement element,
                                                                           int editorOrPsiOffset,
                                                                           @Nullable Editor editor) {
        Project project = element.getProject();
        if (project.isDisposed()) {
            return null;
        }
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(project);
        PsiFile rawTop = manager.getTopLevelFile(element);
        if (rawTop == null) {
            return null;
        }
        PsiFile topLevelFile = rawTop.getOriginalFile();
        if (!(topLevelFile instanceof PsiJavaFile) && !isKotlinFile(topLevelFile)) {
            return null;
        }

        int hostOffset = resolveHostOffset(element, editorOrPsiOffset, editor, topLevelFile, manager);
        if (hostOffset < 0) {
            return null;
        }

        if (topLevelFile instanceof PsiJavaFile) {
            return resolveJavaStatementAtOffset(topLevelFile, hostOffset);
        }
        KotlinAnnotationSqlSupport kotlin = getKotlinSupport(topLevelFile);
        return kotlin != null ? kotlin.resolveStatementAtOffset(topLevelFile, hostOffset) : null;
    }

    /**
     * Dumb-safe check for MyBatis statement annotations ({@code @Select}, {@code @Insert},
     * {@code @Update}, {@code @Delete}). Falls back to explicit imports / FQN matching during
     * DumbMode or when annotation classes are absent from the classpath.
     */
    public static boolean isStatementAnnotation(@Nullable PsiAnnotation annotation) {
        if (annotation == null) {
            return false;
        }
        Project project = annotation.getProject();
        if (!DumbService.isDumb(project)) {
            String qualifiedName = annotation.getQualifiedName();
            if (qualifiedName != null) {
                for (Annotation stmt : Annotation.STATEMENT_SYMMETRIES) {
                    if (stmt.getQualifiedName().equals(qualifiedName)) {
                        return true;
                    }
                }
                return false;
            }
        }
        PsiJavaCodeReferenceElement nameRef = annotation.getNameReferenceElement();
        if (nameRef == null) {
            return false;
        }
        String refText = nameRef.getText().trim();
        if (refText.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
            return STATEMENT_SIMPLE_NAMES.contains(refText.substring(MYBATIS_ANNOTATIONS_PREFIX.length()));
        }
        if (!STATEMENT_SIMPLE_NAMES.contains(refText)) {
            return false;
        }
        PsiFile file = annotation.getContainingFile();
        if (!(file instanceof PsiJavaFile javaFile)) {
            return false;
        }
        PsiImportList importList = javaFile.getImportList();
        if (importList == null) {
            return false;
        }
        String expectedFqn = MYBATIS_ANNOTATIONS_PREFIX + refText;
        for (PsiImportStatement stmt : importList.getImportStatements()) {
            String qName = stmt.getQualifiedName();
            if (qName == null) {
                continue;
            }
            if (stmt.isOnDemand() && MYBATIS_ANNOTATIONS_PKG.equals(qName)) {
                return true;
            }
            if (!stmt.isOnDemand() && expectedFqn.equals(qName)) {
                return true;
            }
        }
        return false;
    }

    public static @Nullable PsiNameValuePair findValuePair(@NotNull PsiAnnotation annotation) {
        for (PsiNameValuePair pair : annotation.getParameterList().getAttributes()) {
            String name = pair.getName();
            if (name == null || "value".equals(name)) {
                return pair;
            }
        }
        return null;
    }

    public static void collectJavaFragments(@NotNull PsiAnnotationMemberValue value,
                                            @NotNull List<Fragment> out,
                                            boolean allowEmpty) {
        if (value instanceof PsiLiteralExpression literal) {
            addJavaLiteral(literal, "", out, allowEmpty);
        } else if (value instanceof PsiArrayInitializerMemberValue array) {
            for (PsiAnnotationMemberValue init : array.getInitializers()) {
                if (init instanceof PsiLiteralExpression literal) {
                    addJavaLiteral(literal, "\n", out, allowEmpty);
                } else if (init instanceof PsiPolyadicExpression poly) {
                    collectJavaPolyadic(poly, "\n", out, allowEmpty);
                }
            }
        } else if (value instanceof PsiPolyadicExpression poly) {
            collectJavaPolyadic(poly, "", out, allowEmpty);
        }
    }

    /**
     * Shared fragment-to-statement builder used by both Java and Kotlin implementations.
     */
    public static @Nullable AnnotationSqlStatement buildStatementFromFragments(@NotNull PsiFile hostFile,
                                                                               @Nullable String statementId,
                                                                               @NotNull List<Fragment> fragments,
                                                                               int hostOffset) {
        if (fragments.isEmpty()) {
            return null;
        }
        AssembledSql assembled = AnnotationSqlValidationSupport.assemble(fragments);
        int bodyCaret = assembled.mapHostOffsetToSlice(hostOffset);
        if (bodyCaret < 0) {
            return null;
        }
        VirtualFile vf = hostFile.getVirtualFile();
        String filePath = vf != null ? vf.getPath() : null;
        return new AnnotationSqlStatement(
            hostFile,
            vf,
            filePath,
            statementId,
            assembled.sliceText(),
            bodyCaret,
            assembled.isScript()
        );
    }

    private static @Nullable AnnotationSqlStatement resolveJavaStatementAtOffset(@NotNull PsiFile javaFile,
                                                                                 int hostOffset) {
        int len = javaFile.getTextLength();
        if (len <= 0) {
            return null;
        }
        int probe = Math.max(0, Math.min(hostOffset, len - 1));
        PsiElement leaf = javaFile.findElementAt(probe);
        PsiLiteralExpression literal = leaf != null
            ? PsiTreeUtil.getParentOfType(leaf, PsiLiteralExpression.class, false)
            : null;
        if (literal == null && probe > 0) {
            PsiElement prev = javaFile.findElementAt(probe - 1);
            if (prev != null) {
                literal = PsiTreeUtil.getParentOfType(prev, PsiLiteralExpression.class, false);
            }
        }
        if (literal == null) {
            return null;
        }
        PsiAnnotation annotation = PsiTreeUtil.getParentOfType(literal, PsiAnnotation.class, true);
        if (!isStatementAnnotation(annotation)) {
            return null;
        }
        PsiNameValuePair valuePair = findValuePair(annotation);
        if (valuePair == null || valuePair.getValue() == null || !PsiTreeUtil.isAncestor(valuePair, literal, false)) {
            return null;
        }
        List<Fragment> fragments = new ArrayList<>();
        collectJavaFragments(valuePair.getValue(), fragments, true);
        PsiMethod method = PsiTreeUtil.getParentOfType(annotation, PsiMethod.class, true);
        String statementId = method != null && !method.getName().isBlank() ? method.getName().trim() : null;
        return buildStatementFromFragments(javaFile, statementId, fragments, hostOffset);
    }

    private static void collectJavaPolyadic(@NotNull PsiPolyadicExpression poly,
                                            @NotNull String trailingJoin,
                                            @NotNull List<Fragment> out,
                                            boolean allowEmpty) {
        int before = out.size();
        for (PsiElement operand : poly.getOperands()) {
            if (operand instanceof PsiLiteralExpression literal) {
                addJavaLiteral(literal, "", out, allowEmpty);
            }
        }
        if (!trailingJoin.isEmpty() && out.size() > before) {
            int lastIdx = out.size() - 1;
            Fragment last = out.get(lastIdx);
            out.set(lastIdx, new Fragment(last.host(), last.valueRange(), trailingJoin, last.unescape()));
        }
    }

    private static void addJavaLiteral(@NotNull PsiLiteralExpression literal,
                                       @NotNull String joinSuffix,
                                       @NotNull List<Fragment> out,
                                       boolean allowEmpty) {
        if (!(literal.getValue() instanceof String)) {
            return;
        }
        TextRange range = ElementManipulators.getValueTextRange(literal);
        if (allowEmpty || !range.isEmpty()) {
            out.add(new Fragment(literal, range, joinSuffix, true));
        }
    }

    private static boolean mayImportOrMentionMybatisStatementAnnotation(@NotNull PsiJavaFile javaFile) {
        PsiImportList importList = javaFile.getImportList();
        if (importList != null) {
            for (PsiImportStatement stmt : importList.getImportStatements()) {
                String qName = stmt.getQualifiedName();
                if (qName != null && (MYBATIS_ANNOTATIONS_PKG.equals(qName) || qName.startsWith(MYBATIS_ANNOTATIONS_PREFIX))) {
                    return true;
                }
            }
        }
        return javaFile.getText().contains(MYBATIS_ANNOTATIONS_PREFIX);
    }

    private static int resolveHostOffset(@NotNull PsiElement element,
                                         int psiOffset,
                                         @Nullable Editor editor,
                                         @NotNull PsiFile topLevelFile,
                                         @NotNull InjectedLanguageManager manager) {
        if (editor != null) {
            Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(editor);
            if (topEditor.getDocument() == topLevelFile.getViewProvider().getDocument()) {
                return topEditor.getCaretModel().getOffset();
            }
        }
        PsiFile containing = element.getContainingFile();
        if (containing == null) {
            return -1;
        }
        if (containing.getOriginalFile().equals(topLevelFile)) {
            return psiOffset;
        }
        if (manager.isInjectedFragment(containing)) {
            int clamped = Math.max(0, Math.min(psiOffset, containing.getTextLength()));
            TextRange mapped = manager.injectedToHost(containing, new TextRange(clamped, clamped));
            if (mapped != null) {
                return mapped.getStartOffset();
            }
            return manager.injectedToHost(element, element.getTextOffset());
        }
        return -1;
    }

    private static boolean isKotlinFile(@Nullable PsiFile file) {
        if (file == null) {
            return false;
        }
        if ("kotlin".equalsIgnoreCase(file.getLanguage().getID())) {
            return true;
        }
        VirtualFile vf = file.getVirtualFile();
        return vf != null && "kt".equalsIgnoreCase(vf.getExtension());
    }

    private static @Nullable KotlinAnnotationSqlSupport getKotlinSupport(@Nullable PsiFile file) {
        if (!isKotlinFile(file)) {
            return null;
        }
        Project project = file.getProject();
        if (project.isDisposed()) {
            return null;
        }
        try {
            return project.getService(KotlinAnnotationSqlSupport.class);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
