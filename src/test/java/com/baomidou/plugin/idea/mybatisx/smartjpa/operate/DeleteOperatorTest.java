package com.baomidou.plugin.idea.mybatisx.smartjpa.operate;

import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionIfTestWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.intellij.openapi.project.Project;
import org.junit.Assert;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tests for {@link DeleteOperator} primary key condition protection.
 */
public class DeleteOperatorTest {

    @Test
    public void testPrimaryKeyConditionNeverWrappedWithIfTest() {
        TxField idField = new TxField();
        idField.setPrimaryKey(true);
        idField.setFieldName("id");
        idField.setColumnName("id");
        idField.setFieldType("java.lang.Long");

        TxField titleField = new TxField();
        titleField.setPrimaryKey(false);
        titleField.setFieldName("title");
        titleField.setColumnName("title");
        titleField.setFieldType("java.lang.String");

        List<TxField> fields = Arrays.asList(idField, titleField);
        DeleteOperator deleteOperator = new DeleteOperator(fields);

        Project dummyProject = (Project) Proxy.newProxyInstance(
            Project.class.getClassLoader(),
            new Class<?>[]{Project.class},
            (proxy, method, args) -> null
        );
        Set<String> selectedFields = new HashSet<>(Arrays.asList("id", "title"));
        ConditionIfTestWrapper conditionIfTestWrapper = new ConditionIfTestWrapper(
            dummyProject,
            selectedFields,
            Collections.emptyList(),
            fields,
            "NOW()"
        );

        ConditionFieldWrapper safeWrapper = deleteOperator.wrapPrimaryKeySafe(conditionIfTestWrapper);

        String idCondition = safeWrapper.wrapConditionText("id", "id = #{id,jdbcType=NUMERIC}");
        Assert.assertEquals("id = #{id,jdbcType=NUMERIC}", idCondition);

        String idBetweenCondition = safeWrapper.wrapperBetweenCondition("id", "beginId", "endId", "id between #{beginId} and #{endId}");
        Assert.assertEquals("id between #{beginId} and #{endId}", idBetweenCondition);

        String titleCondition = safeWrapper.wrapConditionText("title", "AND title = #{title,jdbcType=VARCHAR}");
        Assert.assertEquals("<if test=\"title != null and title != ''\">\nAND title = #{title,jdbcType=VARCHAR}\n</if>", titleCondition);
    }

    @Test
    public void testCustomPrimaryKeyFieldAndColumnNameNeverWrapped() {
        TxField userIdField = new TxField();
        userIdField.setPrimaryKey(true);
        userIdField.setFieldName("userId");
        userIdField.setColumnName("user_id");
        userIdField.setFieldType("java.lang.Long");

        List<TxField> fields = Collections.singletonList(userIdField);
        DeleteOperator deleteOperator = new DeleteOperator(fields);

        Project dummyProject = (Project) Proxy.newProxyInstance(
            Project.class.getClassLoader(),
            new Class<?>[]{Project.class},
            (proxy, method, args) -> null
        );
        ConditionIfTestWrapper conditionIfTestWrapper = new ConditionIfTestWrapper(
            dummyProject,
            new HashSet<>(Arrays.asList("userId", "user_id")),
            Collections.emptyList(),
            fields,
            "NOW()"
        );

        ConditionFieldWrapper safeWrapper = deleteOperator.wrapPrimaryKeySafe(conditionIfTestWrapper);

        Assert.assertEquals("user_id = #{userId,jdbcType=BIGINT}",
            safeWrapper.wrapConditionText("userId", "user_id = #{userId,jdbcType=BIGINT}"));
        Assert.assertEquals("user_id = #{userId,jdbcType=BIGINT}",
            safeWrapper.wrapConditionText("user_id", "user_id = #{userId,jdbcType=BIGINT}"));
    }
}
