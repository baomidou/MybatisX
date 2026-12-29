package com.baomidou.plugin.idea.mybatisx.jpa.file;

import com.baomidou.plugin.idea.mybatisx.util.ClassCreator;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.Set;

public class CreateFileTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Override
    protected String getTestDataPath() {
        return "src/test/resources/module";
    }


    public void testCreateFile() {
        myFixture.configureByFiles("domain/EntityClass.java", "domain/EntityParentClass.java");

        Project project = getProject();
        Set<String> allowFields = new HashSet<>();
        allowFields.add("name");
        allowFields.add("amount");

        JavaPsiFacade javaPsiFacade = JavaPsiFacade.getInstance(project);
        GlobalSearchScope globalSearchScope = GlobalSearchScope.allScope(project);
        PsiClass entityClass = javaPsiFacade.findClass("domain.EntityClass", globalSearchScope);
        String entityClassIdAgeDTO = "EntityClassIdAgeDTO";
        ClassCreator classCreator = new ClassCreator();
        classCreator.createFromAllowedFields(allowFields, entityClass, entityClassIdAgeDTO);

    }
}
