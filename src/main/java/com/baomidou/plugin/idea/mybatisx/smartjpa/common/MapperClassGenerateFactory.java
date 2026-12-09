package com.baomidou.plugin.idea.mybatisx.smartjpa.common;

import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxReturnDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TypeDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.util.Importer;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementFactory;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiTypeElement;
import com.intellij.psi.codeStyle.CodeStyleManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MapperClassGenerateFactory {
    protected final Project project;
    protected final Editor editor;
    protected final PsiElement statementElement;
    protected final PsiClass mapperClass;
    protected final TypeDescriptor parameterDescriptor;
    protected final ConditionFieldWrapper conditionFieldWrapper;
    protected final TypeDescriptor returnDescriptor;

    public MapperClassGenerateFactory(Project project,
                                      Editor editor,
                                      PsiTypeElement statementElement,
                                      PsiClass mapperClass,
                                      TypeDescriptor parameterDescriptor,
                                      ConditionFieldWrapper conditionFieldWrapper,
                                      TypeDescriptor returnDescriptor) {
        this(project, editor, (PsiElement) statementElement, mapperClass, parameterDescriptor, conditionFieldWrapper, returnDescriptor);
    }

    protected MapperClassGenerateFactory(Project project,
                                         Editor editor,
                                         PsiElement statementElement,
                                         PsiClass mapperClass,
                                         TypeDescriptor parameterDescriptor,
                                         ConditionFieldWrapper conditionFieldWrapper,
                                         TypeDescriptor returnDescriptor) {
        this.project = project;
        this.editor = editor;
        this.statementElement = statementElement;
        this.mapperClass = mapperClass;
        this.parameterDescriptor = parameterDescriptor;
        this.conditionFieldWrapper = conditionFieldWrapper;
        this.returnDescriptor = returnDescriptor;
    }

    public PsiClass getMapperClass() {
        return mapperClass;
    }

    /**
     * Whether this factory targets a Kotlin mapper interface.
     */
    public boolean isKotlin() {
        return false;
    }

    protected void applyOptionalMode() {
        if (returnDescriptor instanceof TxReturnDescriptor txReturnDescriptor) {
            boolean optionalMode = conditionFieldWrapper != null && conditionFieldWrapper.isOptionalMode();
            txReturnDescriptor.setWrapperOptional(optionalMode);
        }
    }

    public String generateMethodStr(String returnClassName) {
        applyOptionalMode();
        if (returnClassName != null) {
            String simpleName = null;
            int beginIndex = returnClassName.lastIndexOf(".");
            if (beginIndex != -1) {
                simpleName = returnClassName.substring(beginIndex + 1);
            }
            if (simpleName == null) {
                simpleName = returnClassName;
            }
            returnDescriptor.initResultType(returnClassName, simpleName);
        }
        return returnDescriptor.getContent(conditionFieldWrapper.getDefaultDateList())
            + " "
            + statementElement.getText()
            + parameterDescriptor.getContent(conditionFieldWrapper.getDefaultDateList());

    }

    public void generateMethod() {
        generateMethod(null, Collections.emptyList());
    }

    /**
     * Generate and get method str string.
     */
    public void generateMethod(String prefixParam, List<String> importListParam) {
        String prefix = "";
        if (!StringUtils.isEmpty(prefixParam)) {
            prefix = prefixParam;
        }
        Document document = editor.getDocument();
        String newMethodString = prefix + generateMethodStr(conditionFieldWrapper.getResultType());
        PsiFile containingFile = statementElement.getContainingFile();

        PsiElementFactory factory = JavaPsiFacade.getInstance(project).getElementFactory();
        final PsiMethod psiMethod = factory.createMethodFromText(newMethodString, mapperClass);
        statementElement.replace(psiMethod);
        // reformat
        PsiMethod methodBySignature = mapperClass.findMethodBySignature(psiMethod, false);
        if (methodBySignature != null) {
            TextRange textRange = methodBySignature.getTextRange();
            CodeStyleManager instance = CodeStyleManager.getInstance(project);
            instance.reformatText(containingFile, textRange.getStartOffset(), textRange.getEndOffset());
        }
        // 导入对象
        PsiDocumentManager psiDocumentManager = PsiDocumentManager.getInstance(project);
        psiDocumentManager.doPostponedOperationsAndUnblockDocument(document);
        List<String> importList = new ArrayList<>();
        importList.addAll(importListParam);
        importList.addAll(returnDescriptor.getImportList());
        importList.addAll(parameterDescriptor.getImportList());
        Importer importerReturn = Importer.create(importList);
        importerReturn.addImportToFile(psiDocumentManager, (PsiJavaFile) containingFile, document);


    }

}
