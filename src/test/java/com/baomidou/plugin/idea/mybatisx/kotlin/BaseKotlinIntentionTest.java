package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Optional;

/**
 * Base test fixture for Kotlin MybatisX intention tests.
 */
public abstract class BaseKotlinIntentionTest extends LightJavaCodeInsightFixtureTestCase {

    protected static final String INTENTION_GENERATE_SQL = "[MybatisX] Generate Mybatis Sql";
    protected static final String INTENTION_GENERATE_SQL_ADVANCE = "[MybatisX] Generate Mybatis Sql for Advance";
    protected static final String INTENTION_GENERATE_PARAM = "[MybatisX] Generate @Param";
    protected static final String INTENTION_GENERATE_STATEMENT = "[MybatisX] Generate new statement";
    protected static final String INTENTION_GENERATE_MAPPER = "[MybatisX] Generate mapper of xml";

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    protected void addMybatisAndPersistenceStubs() {
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Param { String value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Select { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Insert { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Update { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Delete { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface ResultMap { String[] value(); }\n"
        );
        myFixture.addClass(
            "package com.baomidou.mybatisplus.core.mapper;\n" +
                "public interface BaseMapper<T> {}\n"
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
        myFixture.addClass(
            "package javax.persistence;\n" +
                "import java.lang.annotation.*;\n" +
                "@Target(ElementType.TYPE) @Retention(RetentionPolicy.RUNTIME)\n" +
                "public @interface Table { String name() default \"\"; }\n"
        );
        myFixture.addClass(
            "package javax.persistence;\n" +
                "import java.lang.annotation.*;\n" +
                "@Target({ElementType.METHOD, ElementType.FIELD}) @Retention(RetentionPolicy.RUNTIME)\n" +
                "public @interface Id {}\n"
        );
        myFixture.addClass(
            "package javax.persistence;\n" +
                "import java.lang.annotation.*;\n" +
                "@Target({ElementType.METHOD, ElementType.FIELD}) @Retention(RetentionPolicy.RUNTIME)\n" +
                "public @interface Column { String name() default \"\"; }\n"
        );
    }

    protected void addKotlinBlogEntity() {
        myFixture.addFileToProject("com/baomidou/mybatis3/domain/Blog.kt",
            "package com.baomidou.mybatis3.domain\n\n" +
                "import com.baomidou.mybatisplus.annotation.TableField\n" +
                "import com.baomidou.mybatisplus.annotation.TableId\n" +
                "import com.baomidou.mybatisplus.annotation.TableName\n" +
                "import java.math.BigDecimal\n" +
                "import java.util.Date\n\n" +
                "@TableName(\"t_blog\")\n" +
                "data class Blog(\n" +
                "    @TableId(\"id\")\n" +
                "    var id: Long? = null,\n" +
                "    var title: String? = null,\n" +
                "    var content: String? = null,\n" +
                "    var money: BigDecimal? = null,\n" +
                "    var age: Int? = null,\n" +
                "    @TableField(\"create_time\")\n" +
                "    var createTime: Date? = null\n" +
                ")\n"
        );
    }

    protected Optional<IntentionAction> findIntention(@NotNull String intentionText) {
        List<IntentionAction> actions = myFixture.filterAvailableIntentions(intentionText);
        return actions.stream()
            .filter(action -> intentionText.equalsIgnoreCase(action.getText()))
            .findFirst();
    }

    protected void invokeIntention(@NotNull String intentionText) {
        Optional<IntentionAction> action = findIntention(intentionText);
        assertTrue("Expected intention '" + intentionText + "' to be available", action.isPresent());
        myFixture.launchAction(action.get());
    }
}
