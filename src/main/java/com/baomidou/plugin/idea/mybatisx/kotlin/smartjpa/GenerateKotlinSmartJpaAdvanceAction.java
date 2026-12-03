package com.baomidou.plugin.idea.mybatisx.kotlin.smartjpa;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionIfTestWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxReturnDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TypeDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingHolder;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingResolverFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.Generator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformDbGenerator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformGenerator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformSimpleGenerator;
import com.baomidou.plugin.idea.mybatisx.ui.JpaAdvanceDialog;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInsight.intention.PsiElementBaseIntentionAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.IncorrectOperationException;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Intention action for generating Kotlin Mapper method and MyBatis SQL/XML/Annotation with advance dialog options.
 */
@Slf4j
public class GenerateKotlinSmartJpaAdvanceAction extends PsiElementBaseIntentionAction implements IntentionAction {

    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("^[a-zA-Z_$][a-zA-Z0-9_$]*$");

    @Override
    public void invoke(@NotNull Project project, Editor editor, @NotNull PsiElement element) throws IncorrectOperationException {
        try {
            StatementTarget target = findIncompleteStatement(element, editor);
            if (target == null) {
                return;
            }
            Optional<PsiClass> mapperClassOpt = KotlinPsiUtils.toPsiClass(target.ktClass);
            if (mapperClassOpt.isEmpty()) {
                log.info("未找到 Kotlin mapper 类");
                return;
            }
            PsiClass mapperClass = mapperClassOpt.get();

            EntityMappingResolverFactory entityMappingResolverFactory = new EntityMappingResolverFactory(project);
            EntityMappingHolder entityMappingHolder = entityMappingResolverFactory.searchEntity(mapperClass);
            PsiClass entityClass = entityMappingHolder.getEntityClass();
            if (entityClass == null) {
                log.info("未找到实体类");
                return;
            }

            PlatformSimpleGenerator platformSimpleGenerator = findDatabaseComponent()
                ? new PlatformDbGenerator()
                : new PlatformSimpleGenerator();
            PlatformGenerator platformGenerator = platformSimpleGenerator.getPlatformGenerator(
                project, target.statementElement, entityMappingHolder, target.methodName);

            TypeDescriptor parameterDescriptor = platformGenerator.getParameter();
            TypeDescriptor returnDescriptor = platformGenerator.getReturn();
            if (returnDescriptor == null) {
                log.info("不支持的语法: {}", target.methodName);
                return;
            }
            boolean isSelect = !returnDescriptor.getImportList().isEmpty();
            boolean supportOptional = returnDescriptor instanceof TxReturnDescriptor txReturn && txReturn.isSingleEntitySelect();

            Optional<ConditionFieldWrapper> conditionFieldWrapperOptional = getConditionFieldWrapper(
                project,
                platformGenerator.getDefaultDateWord(),
                platformGenerator.getAllFields(),
                platformGenerator.getResultFields(),
                platformGenerator.getConditionFields(),
                platformGenerator.getEntityClass(),
                isSelect,
                supportOptional
            );
            if (conditionFieldWrapperOptional.isEmpty()) {
                log.info("没找到合适的条件包装器, mapperClass: {}", mapperClass.getName());
                return;
            }

            generate(project, editor, target, mapperClass, platformGenerator,
                parameterDescriptor, returnDescriptor, conditionFieldWrapperOptional.get());
        } catch (ProcessCanceledException e) {
            log.info("cancel info", e);
            throw e;
        } catch (RuntimeException e) {
            log.info("生成 Kotlin JPA 语句失败", e);
        }
    }

    private void generate(@NotNull Project project,
                          Editor editor,
                          @NotNull StatementTarget target,
                          @NotNull PsiClass mapperClass,
                          @NotNull PlatformGenerator platformGenerator,
                          @NotNull TypeDescriptor parameterDescriptor,
                          @NotNull TypeDescriptor returnDescriptor,
                          @NotNull ConditionFieldWrapper conditionFieldWrapper) {
        Optional<Mapper> firstMapper = MapperUtils.findFirstMapper(project, mapperClass);
        firstMapper.ifPresent(conditionFieldWrapper::setMapper);

        KotlinMapperClassGenerateFactory generateFactory = new KotlinMapperClassGenerateFactory(
            project,
            editor,
            target.statementElement,
            target.methodName,
            mapperClass,
            parameterDescriptor,
            conditionFieldWrapper,
            returnDescriptor
        );
        PsiMethod tempJavaMethod = generateFactory.createTempJavaMethod();

        List<TxField> resultTxFields = conditionFieldWrapper.getResultTxFields();
        Generator generator = conditionFieldWrapper.getGenerator(generateFactory);
        if (generator.checkCanGenerate(project, mapperClass)) {
            platformGenerator.generateMapperXml(
                tempJavaMethod,
                conditionFieldWrapper,
                resultTxFields,
                generator
            );
        }
    }

    private boolean findDatabaseComponent() {
        try {
            Class.forName("com.intellij.database.psi.DbTable");
        } catch (NoClassDefFoundError | ClassNotFoundException ex) {
            return false;
        }
        return true;
    }

    /**
     * Create condition field wrapper using the advance options dialog.
     */
    protected Optional<ConditionFieldWrapper> getConditionFieldWrapper(@NotNull Project project,
                                                                       String defaultDateWord,
                                                                       List<TxField> allFields,
                                                                       List<String> resultFields,
                                                                       List<String> conditionFields,
                                                                       PsiClass entityClass,
                                                                       boolean isSelect,
                                                                       boolean supportOptional) {
        JpaAdvanceDialog jpaAdvanceDialog = new JpaAdvanceDialog(project);
        jpaAdvanceDialog.initFields(conditionFields, resultFields, allFields, entityClass, supportOptional);
        jpaAdvanceDialog.show();

        if (jpaAdvanceDialog.getExitCode() != Messages.YES) {
            return Optional.empty();
        }
        Set<String> selectedFields = jpaAdvanceDialog.getSelectedFields();
        List<String> selectResultFields = resultFields;
        List<String> resultFieldsFromDialog = jpaAdvanceDialog.getResultFields();
        if (!resultFieldsFromDialog.isEmpty()) {
            selectResultFields = resultFieldsFromDialog;
        }
        ConditionIfTestWrapper conditionIfTestWrapper = new ConditionIfTestWrapper(
            project, selectedFields, selectResultFields, allFields, defaultDateWord);
        conditionIfTestWrapper.setAllFields(jpaAdvanceDialog.getAllFieldsStr());
        conditionIfTestWrapper.setResultMap(jpaAdvanceDialog.getResultMap());
        conditionIfTestWrapper.setResultType(jpaAdvanceDialog.isResultType());
        if (isSelect) {
            conditionIfTestWrapper.setResultTypeClass(jpaAdvanceDialog.getResultTypeClass());
        } else {
            conditionIfTestWrapper.setResultTypeClass(null);
        }
        conditionIfTestWrapper.setGeneratorType(jpaAdvanceDialog.getGeneratorType());
        conditionIfTestWrapper.setDefaultDateList(jpaAdvanceDialog.getDefaultDate());
        conditionIfTestWrapper.setNewLine(jpaAdvanceDialog.getNewLine());
        conditionIfTestWrapper.setOptionalMode(supportOptional && jpaAdvanceDialog.isOptionalMode());
        return Optional.of(conditionIfTestWrapper);
    }

    @Override
    public boolean isAvailable(@NotNull Project project, Editor editor, @NotNull PsiElement element) {
        return findIncompleteStatement(element, editor) != null;
    }

    @Nullable
    private StatementTarget findIncompleteStatement(@NotNull PsiElement element, @Nullable Editor editor) {
        PsiFile containingFile = element.getContainingFile();
        if (!(containingFile instanceof KtFile)) {
            return null;
        }
        PsiElement effectiveElement = KotlinPsiUtils.findElementAtCaret(containingFile, editor);
        if (effectiveElement == null) {
            effectiveElement = element;
        }
        if (PsiTreeUtil.getParentOfType(effectiveElement, PsiComment.class, false) != null) {
            return null;
        }

        KtClassBody classBody = PsiTreeUtil.getParentOfType(effectiveElement, KtClassBody.class, false);
        if (classBody == null) {
            return null;
        }
        KtClass ktClass = PsiTreeUtil.getParentOfType(classBody, KtClass.class);
        if (ktClass == null || !ktClass.isInterface()) {
            return null;
        }

        // Case 1: incomplete function like `fun selectById` (no parameter list, no body, no return type)
        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(effectiveElement, KtNamedFunction.class, false);
        if (ktFunction != null) {
            if (ktFunction.getValueParameterList() != null
                || ktFunction.hasBody()
                || ktFunction.getTypeReference() != null) {
                return null;
            }
            String fnName = ktFunction.getName();
            if (fnName != null && IDENTIFIER_PATTERN.matcher(fnName).matches()) {
                return new StatementTarget(ktClass, ktFunction, fnName);
            }
            return null;
        }

        // Do not trigger inside complete declarations (properties, nested classes, etc.)
        KtDeclaration enclosingDecl = PsiTreeUtil.getParentOfType(effectiveElement, KtDeclaration.class, false);
        if (enclosingDecl != null && enclosingDecl != ktClass) {
            return null;
        }

        // Case 2: bare identifier inside interface body like `selectById`
        PsiElement directChild = effectiveElement;
        while (directChild != null && directChild.getParent() != classBody) {
            directChild = directChild.getParent();
        }
        if (directChild == null || directChild == classBody.getLBrace() || directChild == classBody.getRBrace()) {
            return null;
        }
        String text = directChild.getText() != null ? directChild.getText().trim() : "";
        if (IDENTIFIER_PATTERN.matcher(text).matches()) {
            return new StatementTarget(ktClass, directChild, text);
        }
        return null;
    }

    @NotNull
    @Override
    public String getText() {
        return "[MybatisX] Generate Mybatis Sql for Advance";
    }

    @NotNull
    @Override
    public String getFamilyName() {
        return "Statement Complete";
    }

    @Override
    public boolean startInWriteAction() {
        return false;
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }

    private record StatementTarget(@NotNull KtClass ktClass,
                                   @NotNull PsiElement statementElement,
                                   @NotNull String methodName) {
    }
}
