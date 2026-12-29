package com.baomidou.plugin.idea.mybatisx.jpa;

import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.apache.commons.io.FileUtils;
import org.jetbrains.annotations.NotNull;
import org.junit.Assert;

import java.io.File;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

/**
 * @author ls9527
 */
public abstract class BaseJpaTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Override
    public void setUp() throws Exception {
        super.setUp();
        // 添加 src/test/resources 目录
        VfsRootAccess.allowRootAccess(
            getTestRootDisposable(),
            "D:/IdeaProjects/MybatisX/src/test/resources",
            Paths.get("src/test/resources").toAbsolutePath().toString()
        );
        myFixture.addClass(
            "package com.baomidou.mybatisplus.annotation;\n" +
                "import java.lang.annotation.*;\n" +
                "@Target(ElementType.TYPE) @Retention(RetentionPolicy.RUNTIME)\n" +
                "public @interface TableName { String value() default \"\"; }\n"
        );
        myFixture.addClass(
            "package com.baomidou.mybatisplus.annotation;\n" +
                "import java.lang.annotation.*;\n" +
                "@Target(ElementType.FIELD) @Retention(RetentionPolicy.RUNTIME)\n" +
                "public @interface TableId { String value() default \"\"; }\n"
        );
        myFixture.addClass(
            "package com.baomidou.mybatisplus.annotation;\n" +
                "import java.lang.annotation.*;\n" +
                "@Target(ElementType.FIELD) @Retention(RetentionPolicy.RUNTIME)\n" +
                "public @interface TableField { String value() default \"\"; }\n"
        );
    }

    public static final String MYBATIS_X_GENERATE_MYBATIS_SQL = "[MybatisX] Generate Mybatis Sql";

    @Override
    protected String getTestDataPath() {
        return "src/test/resources/module";
    }

    protected void launchAction(String tipName) throws IOException {

        String tip = getTestDataPath() + "/template/TipTemplateMapper.java";
        String tipContent = FileUtils.readFileToString(new File(tip), "UTF-8");
        tipContent = tipContent.replace("#tip#", tipName);

        myFixture.configureByFiles("template/Blog.java","template/TipMapper.xml");

        PsiFile mapperJava = writeProjectFile("template/TipMapper.java", tipContent);
        myFixture.configureFromTempProjectFile("template/TipMapper.java");

        myFixture.openFileInEditor(mapperJava.getVirtualFile());

        List<IntentionAction> intentionActions = myFixture.filterAvailableIntentions(MYBATIS_X_GENERATE_MYBATIS_SQL);
        Assert.assertTrue(intentionActions.size() > 0);

        Optional<IntentionAction> intentionActionOptional = intentionActions.stream().filter(action -> action.getText().equalsIgnoreCase(MYBATIS_X_GENERATE_MYBATIS_SQL)).findAny();
        Assert.assertTrue(intentionActionOptional.isPresent());

        IntentionAction intentionAction = intentionActionOptional.get();
        myFixture.launchAction(intentionAction);

    }

    protected PsiFile writeProjectFile(String relativePath, String content) {
        com.intellij.openapi.vfs.VirtualFile existing = myFixture.findFileInTempDir(relativePath);
        if (existing != null) {
            myFixture.saveText(existing, content);
            return getPsiManager().findFile(existing);
        }
        return myFixture.addFileToProject(relativePath, content);
    }
}
