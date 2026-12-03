package com.baomidou.plugin.idea.mybatisx.kotlin.smartjpa;

import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxParameter;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxParameterDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxReturnDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TypeDescriptor;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.codeStyle.CodeStyleManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPsiFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Generates Kotlin Mapper interface functions and imports for SmartJPA actions.
 */
public class KotlinMapperClassGenerateFactory extends MapperClassGenerateFactory {

    private final String methodName;

    public KotlinMapperClassGenerateFactory(@NotNull Project project,
                                            @NotNull Editor editor,
                                            @NotNull PsiElement statementElement,
                                            @NotNull String methodName,
                                            @NotNull PsiClass mapperClass,
                                            @NotNull TypeDescriptor parameterDescriptor,
                                            @NotNull ConditionFieldWrapper conditionFieldWrapper,
                                            @NotNull TypeDescriptor returnDescriptor) {
        super(project, editor, statementElement, mapperClass, parameterDescriptor, conditionFieldWrapper, returnDescriptor);
        this.methodName = methodName;
    }

    @Override
    public boolean isKotlin() {
        return true;
    }

    /**
     * Build a Java-syntax method signature for creating a synthetic {@link PsiMethod}
     * consumed by the XML SQL generator.
     */
    @Override
    public String generateMethodStr(String returnClassName) {
        applyOptionalMode();
        initReturnTypeIfPresent(returnClassName);
        if (parameterDescriptor instanceof TxParameterDescriptor txParameterDescriptor) {
            List<TxParameter> effectiveParams = txParameterDescriptor.getEffectiveParameters(conditionFieldWrapper.getDefaultDateList());
            Set<String> addedParamNames = new HashSet<>();
            List<String> javaParams = new ArrayList<>(effectiveParams.size());
            for (TxParameter txParam : effectiveParams) {
                String paramName = deduplicateParamName(txParam.getName(), addedParamNames);
                String javaType = resolveJavaParameterType(txParam);
                String annotation = txParam.isParamAnnotation()
                    ? "@org.apache.ibatis.annotations.Param(\"" + paramName + "\") "
                    : "";
                javaParams.add(annotation + javaType + " " + paramName);
            }
            return returnDescriptor.getContent(conditionFieldWrapper.getDefaultDateList())
                + " " + methodName + "(" + String.join(", ", javaParams) + ");";
        }
        return returnDescriptor.getContent(conditionFieldWrapper.getDefaultDateList())
            + " " + methodName
            + parameterDescriptor.getContent(conditionFieldWrapper.getDefaultDateList());
    }

    /**
     * Create a synthetic Java {@link PsiMethod} whose parameter types and names
     * match the generated Kotlin method for XML template rendering.
     */
    public PsiMethod createTempJavaMethod() {
        String javaMethodStr = generateMethodStr(conditionFieldWrapper.getResultType());
        return JavaPsiFacade.getInstance(project).getElementFactory()
            .createMethodFromText(javaMethodStr, mapperClass);
    }

    @Override
    public void generateMethod() {
        generateMethod(null, List.of());
    }

    @Override
    public void generateMethod(@Nullable String prefixParam, @NotNull List<String> importListParam) {
        String prefix = "";
        if (!StringUtils.isEmpty(prefixParam)) {
            prefix = prefixParam;
            if (prefix.startsWith("@ResultMap(\"BaseResultMap\")@")) {
                prefix = "@ResultMap(\"BaseResultMap\")\n" + prefix.substring("@ResultMap(\"BaseResultMap\")".length());
            }
            if (!prefix.endsWith("\n")) {
                prefix = prefix + "\n";
            }
        }
        String newMethodString = prefix + generateKotlinMethodStr(conditionFieldWrapper.getResultType());
        PsiFile containingFile = statementElement.getContainingFile();

        KtPsiFactory ktPsiFactory = new KtPsiFactory(project);
        KtNamedFunction ktFunction = ktPsiFactory.createFunction(newMethodString);
        PsiElement replaced = statementElement.replace(ktFunction);
        CodeStyleManager.getInstance(project).reformat(replaced);

        PsiDocumentManager psiDocumentManager = PsiDocumentManager.getInstance(project);
        Document document = editor != null ? editor.getDocument() : psiDocumentManager.getDocument(containingFile);
        if (document != null) {
            psiDocumentManager.doPostponedOperationsAndUnblockDocument(document);
        }

        if (containingFile instanceof KtFile ktFile) {
            List<String> importList = new ArrayList<>();
            importList.addAll(importListParam);
            importList.addAll(returnDescriptor.getImportList());
            importList.addAll(parameterDescriptor.getImportList());
            KotlinPsiUtils.addImports(ktFile, importList);
        }
        if (document != null) {
            psiDocumentManager.doPostponedOperationsAndUnblockDocument(document);
            psiDocumentManager.commitDocument(document);
        }
    }

    /**
     * Build the idiomatic Kotlin function declaration string.
     */
    @NotNull
    public String generateKotlinMethodStr(@Nullable String returnClassName) {
        applyOptionalMode();
        initReturnTypeIfPresent(returnClassName);
        String kotlinParams = formatKotlinParameters();
        String kotlinReturn = formatKotlinReturnType();
        return "fun " + methodName + "(" + kotlinParams + "): " + kotlinReturn;
    }

    private void initReturnTypeIfPresent(@Nullable String returnClassName) {
        if (returnClassName == null) {
            return;
        }
        String simpleName = returnClassName;
        int beginIndex = returnClassName.lastIndexOf('.');
        if (beginIndex != -1) {
            simpleName = returnClassName.substring(beginIndex + 1);
        }
        returnDescriptor.initResultType(returnClassName, simpleName);
    }

    private String formatKotlinParameters() {
        if (!(parameterDescriptor instanceof TxParameterDescriptor txParameterDescriptor)) {
            return "";
        }
        List<TxParameter> effectiveParams = txParameterDescriptor.getEffectiveParameters(conditionFieldWrapper.getDefaultDateList());
        Set<String> addedParamNames = new HashSet<>();
        List<String> params = new ArrayList<>(effectiveParams.size());
        for (TxParameter txParam : effectiveParams) {
            String paramName = deduplicateParamName(txParam.getName(), addedParamNames);
            String kotlinParamName = KotlinPsiUtils.escapeKotlinIdentifier(paramName);
            boolean isCollection = isCollectionParameter(txParam);
            boolean nullable = txParam.isParamAnnotation() && !isCollection;
            String kotlinType = KotlinPsiUtils.toKotlinType(txParam.getTypeText(), nullable);
            String annotationPrefix = txParam.isParamAnnotation()
                ? "@Param(\"" + paramName + "\") "
                : "";
            params.add(annotationPrefix + kotlinParamName + ": " + kotlinType);
        }
        return String.join(", ", params);
    }

    private String formatKotlinReturnType() {
        if (returnDescriptor instanceof TxReturnDescriptor txReturnDescriptor) {
            if (txReturnDescriptor.isWrapperList() || txReturnDescriptor.isWrapperOptional()) {
                return KotlinPsiUtils.toKotlinType(txReturnDescriptor.getSimpleName(), false);
            }
            List<String> qualifiedNames = txReturnDescriptor.getQualifiedName();
            boolean isSingleEntityReturn = qualifiedNames != null && !qualifiedNames.isEmpty();
            return KotlinPsiUtils.toKotlinType(txReturnDescriptor.getSimpleName(), isSingleEntityReturn);
        }
        String raw = returnDescriptor.getContent(conditionFieldWrapper.getDefaultDateList());
        return KotlinPsiUtils.toKotlinType(raw, false);
    }

    private String deduplicateParamName(String rawName, Set<String> addedParamNames) {
        String paramName = rawName;
        if (!addedParamNames.add(paramName)) {
            paramName = "old" + StringUtils.upperCaseFirstChar(paramName);
            addedParamNames.add(paramName);
        }
        return paramName;
    }

    private boolean isCollectionParameter(TxParameter txParam) {
        String canonical = txParam.getCanonicalTypeText();
        String typeText = txParam.getTypeText();
        return "java.util.Collection".equals(canonical)
            || (typeText != null && typeText.startsWith("Collection<"));
    }

    private String resolveJavaParameterType(TxParameter txParam) {
        String typeText = txParam.getTypeText();
        String canonical = txParam.getCanonicalTypeText();
        if (isCollectionParameter(txParam) && typeText != null && typeText.startsWith("Collection<")) {
            return "java.util." + typeText;
        }
        if (canonical != null && !canonical.isEmpty()) {
            return canonical;
        }
        return typeText != null ? typeText : "Object";
    }
}
