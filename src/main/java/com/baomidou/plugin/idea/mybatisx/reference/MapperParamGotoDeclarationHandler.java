package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiIdentifier;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.impl.FakePsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Enables direct Ctrl+Click / Ctrl+B navigation from either:
 * <ul>
 *     <li>the string literal inside {@code @Param("...")} on a Mapper method parameter, or</li>
 *     <li>the parameter name identifier itself on a bound Mapper method</li>
 * </ul>
 * directly to all matching usages ({@code #{...}}, {@code ${...}},
 * {@code <if test>}, {@code <when test>}, {@code <foreach collection>}, {@code <bind value>})
 * in the bound Mapper XML and statement annotations (without Javadoc {@code @param} entries).
 */
public class MapperParamGotoDeclarationHandler implements GotoDeclarationHandler {

    private static final int MAX_PREVIEW_LENGTH = 80;

    @Override
    public PsiElement @Nullable [] getGotoDeclarationTargets(@Nullable PsiElement sourceElement, int offset, Editor editor) {
        if (sourceElement == null || DumbService.isDumb(sourceElement.getProject())) {
            return null;
        }
        PsiParameter psiParameter = findParameterFromParamAnnotationLiteral(sourceElement);
        if (psiParameter == null) {
            psiParameter = findParameterFromDeclarationIdentifier(sourceElement);
        }
        if (psiParameter == null) {
            return null;
        }
        return buildNavigationTargets(psiParameter);
    }

    private static @Nullable PsiParameter findParameterFromDeclarationIdentifier(@NotNull PsiElement sourceElement) {
        if (!(sourceElement instanceof PsiIdentifier)) {
            return null;
        }
        if (!(sourceElement.getParent() instanceof PsiParameter parameter)) {
            return null;
        }
        if (parameter.getNameIdentifier() != sourceElement) {
            return null;
        }
        PsiMethod method = PsiTreeUtil.getParentOfType(parameter, PsiMethod.class);
        if (method == null || !MapperParameterReferenceSearch.isBoundMapperMethod(method)) {
            return null;
        }
        return parameter;
    }

    private static @Nullable PsiParameter findParameterFromParamAnnotationLiteral(@NotNull PsiElement sourceElement) {
        PsiLiteralExpression literal = PsiTreeUtil.getParentOfType(sourceElement, PsiLiteralExpression.class, false);
        if (literal == null || !(literal.getValue() instanceof String value) || value.isEmpty()) {
            return null;
        }
        PsiAnnotation annotation = PsiTreeUtil.getParentOfType(literal, PsiAnnotation.class);
        if (annotation == null || !Annotation.PARAM.getQualifiedName().equals(annotation.getQualifiedName())) {
            return null;
        }
        PsiParameter parameter = PsiTreeUtil.getParentOfType(annotation, PsiParameter.class);
        if (parameter == null) {
            return null;
        }
        PsiMethod method = PsiTreeUtil.getParentOfType(parameter, PsiMethod.class);
        return method != null ? parameter : null;
    }

    public static PsiElement @Nullable [] buildNavigationTargets(@NotNull PsiParameter psiParameter) {
        List<MapperParameterReferenceSearch.UsageLocation> locations =
            MapperParameterReferenceSearch.collectAllUsageLocations(psiParameter);
        if (locations.isEmpty()) {
            return null;
        }
        List<PsiElement> targets = new ArrayList<>(locations.size());
        for (MapperParameterReferenceSearch.UsageLocation location : locations) {
            NavigationTargetPsiElement target = NavigationTargetPsiElement.create(location);
            if (target != null) {
                targets.add(target);
            }
        }
        return targets.isEmpty() ? null : targets.toArray(PsiElement.EMPTY_ARRAY);
    }

    static final class NavigationTargetPsiElement extends FakePsiElement {
        private final PsiElement hostElement;
        private final PsiFile containingFile;
        private final TextRange absoluteRange;
        private final String presentableText;
        private final String locationString;

        private NavigationTargetPsiElement(@NotNull PsiElement hostElement,
                                           @NotNull PsiFile containingFile,
                                           @NotNull TextRange absoluteRange,
                                           @NotNull String presentableText,
                                           @NotNull String locationString) {
            this.hostElement = hostElement;
            this.containingFile = containingFile;
            this.absoluteRange = absoluteRange;
            this.presentableText = presentableText;
            this.locationString = locationString;
        }

        static @Nullable NavigationTargetPsiElement create(@NotNull MapperParameterReferenceSearch.UsageLocation location) {
            PsiElement host = location.element();
            if (!host.isValid()) {
                return null;
            }
            PsiFile file = host.getContainingFile();
            TextRange hostRange = host.getTextRange();
            if (file == null || hostRange == null) {
                return null;
            }
            int absStart = hostRange.getStartOffset() + location.rangeInElement().getStartOffset();
            int absEnd = hostRange.getStartOffset() + location.rangeInElement().getEndOffset();
            TextRange absRange = new TextRange(absStart, absEnd);

            Project project = file.getProject();
            Document document = PsiDocumentManager.getInstance(project).getDocument(file);
            int lineNumber = -1;
            String preview = location.rangeInElement().substring(host.getText());
            if (document != null && absStart >= 0 && absStart <= document.getTextLength()) {
                int lineIdx = document.getLineNumber(absStart);
                lineNumber = lineIdx + 1;
                int lineStart = document.getLineStartOffset(lineIdx);
                int lineEnd = document.getLineEndOffset(lineIdx);
                String lineText = document.getCharsSequence().subSequence(lineStart, lineEnd).toString().trim();
                if (!lineText.isEmpty()) {
                    preview = lineText.length() > MAX_PREVIEW_LENGTH
                        ? lineText.substring(0, MAX_PREVIEW_LENGTH - 3) + "..."
                        : lineText;
                }
            }

            StringBuilder loc = new StringBuilder(file.getName());
            if (lineNumber > 0) {
                loc.append(':').append(lineNumber);
            }
            if (location.statementId() != null && !location.statementId().isEmpty()) {
                loc.append(" (").append(location.statementId()).append(')');
            }

            return new NavigationTargetPsiElement(host, file, absRange, preview, loc.toString());
        }

        @Override
        public @NotNull PsiElement getParent() {
            return hostElement;
        }

        @Override
        public @NotNull PsiFile getContainingFile() {
            return containingFile;
        }

        @Override
        public @NotNull TextRange getTextRange() {
            return absoluteRange;
        }

        @Override
        public int getTextOffset() {
            return absoluteRange.getStartOffset();
        }

        @Override
        public @NotNull String getName() {
            return presentableText;
        }

        @Override
        public @NotNull String getPresentableText() {
            return presentableText;
        }

        @Override
        public @NotNull String getLocationString() {
            return locationString;
        }

        @Override
        public @Nullable Icon getIcon(boolean open) {
            return containingFile.getIcon(0);
        }

        @Override
        public boolean canNavigate() {
            VirtualFile vf = containingFile.getVirtualFile();
            return vf != null && vf.isValid();
        }

        @Override
        public boolean canNavigateToSource() {
            return canNavigate();
        }

        @Override
        public void navigate(boolean requestFocus) {
            VirtualFile vf = containingFile.getVirtualFile();
            if (vf != null && vf.isValid()) {
                new OpenFileDescriptor(getProject(), vf, absoluteRange.getStartOffset()).navigate(requestFocus);
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof NavigationTargetPsiElement other)) {
                return false;
            }
            return Objects.equals(containingFile, other.containingFile)
                && Objects.equals(absoluteRange, other.absoluteRange);
        }

        @Override
        public int hashCode() {
            return Objects.hash(containingFile, absoluteRange);
        }
    }
}
