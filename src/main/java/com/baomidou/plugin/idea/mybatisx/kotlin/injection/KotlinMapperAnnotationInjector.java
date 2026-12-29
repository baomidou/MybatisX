package com.baomidou.plugin.idea.mybatisx.kotlin.injection;

import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.intellij.lang.Language;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtValueArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Injects SQL ({@code SQL} plugin or {@code MyBatisXSql} fallback) or MyBatis Mapper XML (for {@code <script>})
 * into Kotlin MyBatis Mapper statement annotations ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}).
 * <p>
 * Loaded only via {@code withKotlin.xml} when {@code org.jetbrains.kotlin} is enabled.
 */
public class KotlinMapperAnnotationInjector implements MultiHostInjector {

    private static final Logger LOG = Logger.getInstance(KotlinMapperAnnotationInjector.class);
    private static final Set<String> STATEMENT_ANNOTATION_NAMES = Set.of("Select", "Insert", "Update", "Delete");
    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations.";
    private static final String SCRIPT_OPEN_TAG = "<script>";
    private static final String SCRIPT_CLOSE_TAG = "</script>";

    @Override
    public @NotNull List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
        return List.of(
            KtStringTemplateExpression.class,
            KtCollectionLiteralExpression.class,
            KtBinaryExpression.class
        );
    }

    @Override
    public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
        if (!(context instanceof KtExpression expr)) {
            return;
        }
        // Only handle the outermost annotation argument expression to avoid duplicate injection.
        PsiElement parent = expr.getParent();
        if (!(parent instanceof KtValueArgument arg)) {
            return;
        }
        if (arg.isNamed() && (arg.getArgumentName() == null || !"value".equals(arg.getArgumentName().getAsName().asString()))) {
            return;
        }
        KtAnnotationEntry entry = PsiTreeUtil.getParentOfType(arg, KtAnnotationEntry.class, true);
        if (entry == null || !(entry.getContainingFile() instanceof KtFile ktFile)) {
            return;
        }
        String simpleAnnotation = resolveStatementAnnotationSimpleName(entry, ktFile);
        if (simpleAnnotation == null) {
            return;
        }

        List<HostFragment> fragments = collectFragments(expr);
        if (fragments.isEmpty()) {
            return;
        }

        if (isScriptContent(fragments)) {
            injectMapperXml(registrar, entry, simpleAnnotation, fragments);
        } else {
            Language sqlLanguage = SqlLanguageResolver.resolveTargetAnnotationSqlLanguage(entry.getProject());
            if (sqlLanguage != null) {
                injectFragments(registrar, sqlLanguage, null, null, fragments);
            }
        }
    }

    private void injectMapperXml(@NotNull MultiHostRegistrar registrar,
                                 @NotNull KtAnnotationEntry annotation,
                                 @NotNull String simpleAnnotation,
                                 @NotNull List<HostFragment> fragments) {
        List<HostFragment> stripped = stripScriptTags(fragments);
        if (stripped.isEmpty()) {
            return;
        }
        KtNamedFunction fn = PsiTreeUtil.getParentOfType(annotation, KtNamedFunction.class);
        KtClassOrObject owner = PsiTreeUtil.getParentOfType(annotation, KtClassOrObject.class);
        String namespace = owner != null && owner.getFqName() != null ? owner.getFqName().asString() : "";
        String methodName = fn != null && fn.getName() != null ? fn.getName() : "statement";
        String tagName = simpleAnnotation.toLowerCase(Locale.ROOT);

        String prefix = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
            "<mapper namespace=\"" + namespace + "\"><" + tagName + " id=\"" + methodName + "\">";
        String suffix = "</" + tagName + "></mapper>";

        injectFragments(registrar, XMLLanguage.INSTANCE, prefix, suffix, stripped);
    }

    private void injectFragments(@NotNull MultiHostRegistrar registrar,
                                 @NotNull Language language,
                                 @Nullable String prefix,
                                 @Nullable String suffix,
                                 @NotNull List<HostFragment> fragments) {
        try {
            registrar.startInjecting(language);
            for (int i = 0; i < fragments.size(); i++) {
                HostFragment fragment = fragments.get(i);
                String placePrefix = (i == 0) ? prefix : null;
                String placeSuffix = (i == fragments.size() - 1) ? suffix : fragment.joinSuffix;
                registrar.addPlace(placePrefix, placeSuffix, fragment.host, fragment.range);
            }
            registrar.doneInjecting();
        } catch (IllegalStateException | IllegalArgumentException ex) {
            LOG.debug("Skipped Kotlin MyBatis annotation injection: " + ex.getMessage());
        }
    }

    private static @Nullable String resolveStatementAnnotationSimpleName(@NotNull KtAnnotationEntry entry,
                                                                         @NotNull KtFile ktFile) {
        var callee = entry.getCalleeExpression();
        if (callee == null) {
            return null;
        }
        String text = callee.getText();
        if (text.startsWith(MYBATIS_ANNOTATIONS_PKG)) {
            String simple = text.substring(MYBATIS_ANNOTATIONS_PKG.length());
            return STATEMENT_ANNOTATION_NAMES.contains(simple) ? simple : null;
        }
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if ("org.apache.ibatis.annotations".equals(fq) && directive.isAllUnder()
                && STATEMENT_ANNOTATION_NAMES.contains(text)) {
                return text;
            }
            if (fq.startsWith(MYBATIS_ANNOTATIONS_PKG)) {
                String simple = fq.substring(MYBATIS_ANNOTATIONS_PKG.length());
                if (STATEMENT_ANNOTATION_NAMES.contains(simple)) {
                    String alias = directive.getAliasName();
                    String effectiveName = (alias != null && !alias.isBlank()) ? alias : simple;
                    if (effectiveName.equals(text)) {
                        return simple;
                    }
                }
            }
        }
        return null;
    }

    private static @NotNull List<HostFragment> collectFragments(@NotNull KtExpression expr) {
        List<HostFragment> fragments = new ArrayList<>();
        if (expr instanceof KtStringTemplateExpression str) {
            addStringFragment(str, "", fragments);
        } else if (expr instanceof KtCollectionLiteralExpression collection) {
            for (KtExpression inner : collection.getInnerExpressions()) {
                if (inner instanceof KtStringTemplateExpression str) {
                    addStringFragment(str, "\n", fragments);
                }
            }
        } else if (expr instanceof KtBinaryExpression) {
            collectPlusParts(expr, fragments);
        }
        return fragments;
    }

    private static void collectPlusParts(@Nullable KtExpression expr, @NotNull List<HostFragment> out) {
        if (expr instanceof KtStringTemplateExpression str) {
            addStringFragment(str, "", out);
            return;
        }
        if (expr instanceof KtBinaryExpression bin && bin.getOperationToken() == KtTokens.PLUS) {
            collectPlusParts(bin.getLeft(), out);
            collectPlusParts(bin.getRight(), out);
        }
    }

    private static void addStringFragment(@NotNull KtStringTemplateExpression str,
                                          @NotNull String joinSuffix,
                                          @NotNull List<HostFragment> out) {
        if (!(str instanceof PsiLanguageInjectionHost host) || !host.isValidHost()) {
            return;
        }
        // Skip strings containing Kotlin template expressions (e.g. $foo / ${bar}) to avoid corrupting Kotlin PSI.
        for (KtStringTemplateEntry entry : str.getEntries()) {
            if (entry instanceof KtStringTemplateEntryWithExpression) {
                return;
            }
        }
        TextRange range = ElementManipulators.getValueTextRange(str);
        if (range.isEmpty()) {
            return;
        }
        String text = str.getText();
        int safeStart = Math.max(0, Math.min(range.getStartOffset(), text.length()));
        int safeEnd = Math.max(safeStart, Math.min(range.getEndOffset(), text.length()));
        if (safeStart < safeEnd) {
            out.add(new HostFragment(host, new TextRange(safeStart, safeEnd), text.substring(safeStart, safeEnd), joinSuffix));
        }
    }

    private static @NotNull List<HostFragment> stripScriptTags(@NotNull List<HostFragment> fragments) {
        List<HostFragment> result = new ArrayList<>(fragments.size());
        boolean openStripped = false;
        for (int i = 0; i < fragments.size(); i++) {
            HostFragment fragment = fragments.get(i);
            String hostText = fragment.host.getText();
            int start = fragment.range.getStartOffset();
            int end = fragment.range.getEndOffset();

            if (!openStripped) {
                int openIdx = hostText.indexOf(SCRIPT_OPEN_TAG, start);
                if (openIdx >= start && openIdx + SCRIPT_OPEN_TAG.length() <= end) {
                    start = openIdx + SCRIPT_OPEN_TAG.length();
                    openStripped = true;
                }
            }
            if (i == fragments.size() - 1) {
                int closeIdx = hostText.lastIndexOf(SCRIPT_CLOSE_TAG, end);
                if (closeIdx >= start && closeIdx + SCRIPT_CLOSE_TAG.length() <= end) {
                    end = closeIdx;
                }
            }
            if (start < end) {
                result.add(new HostFragment(fragment.host, new TextRange(start, end), fragment.text, fragment.joinSuffix));
            }
        }
        return result;
    }

    private static boolean isScriptContent(@NotNull List<HostFragment> fragments) {
        StringBuilder combined = new StringBuilder();
        for (HostFragment fragment : fragments) {
            combined.append(fragment.text);
        }
        return combined.toString().trim().startsWith(SCRIPT_OPEN_TAG);
    }

    private record HostFragment(
        PsiLanguageInjectionHost host,
        TextRange range,
        String text,
        String joinSuffix
    ) {
    }
}
