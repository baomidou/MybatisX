package com.baomidou.plugin.idea.mybatisx.generate.template;

import com.baomidou.plugin.idea.mybatisx.generate.dto.CustomTemplateRoot;
import com.baomidou.plugin.idea.mybatisx.generate.dto.DomainInfo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.FieldInfo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.ModuleInfoGo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.generate.util.DomainPlaceHolder;
import com.baomidou.plugin.idea.mybatisx.generate.util.XmlUtils;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mybatis.generator.api.IntrospectedColumn;
import org.mybatis.generator.api.IntrospectedTable;
import org.mybatis.generator.api.dom.java.FullyQualifiedJavaType;
import org.mybatis.generator.api.dom.java.TopLevelClass;
import org.mybatis.generator.config.Context;
import org.mybatis.generator.config.ModelType;
import org.mybatis.generator.config.TableConfiguration;

import java.io.File;
import java.io.FileInputStream;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class KotlinTemplateGenerateTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testFieldInfoKotlinTypeMapping() {
        assertEquals("Int", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.lang.Integer")));
        assertEquals("Int", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("int")));
        assertEquals("Long", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.lang.Long")));
        assertEquals("Boolean", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.lang.Boolean")));
        assertEquals("String", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.lang.String")));
        assertEquals("Any", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.lang.Object")));
        assertEquals("ByteArray", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("byte[]")));
        assertEquals("BigDecimal", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.math.BigDecimal")));
        assertEquals("LocalDateTime", FieldInfo.toKotlinTypeName(new FullyQualifiedJavaType("java.time.LocalDateTime")));
    }

    @Test
    public void testMybatisPlus3KotlinTemplateRendering() throws Exception {
        File templateDir = new File("src/main/resources/extensions/templates/mybatis-plus3-kotlin");
        assertTrue(templateDir.isDirectory());

        Map<String, TemplateSettingDTO> templates;
        try (FileInputStream fis = new FileInputStream(new File(templateDir, ".meta.xml"))) {
            templates = XmlUtils.loadTemplatesByFile(fis);
        }
        assertEquals(5, templates.size());

        TemplateSettingDTO domainMeta = templates.get("domain.ftl");
        assertNotNull(domainMeta);
        assertEquals("domain", domainMeta.getConfigName());
        assertEquals(".kt", domainMeta.getSuffix());

        IntrospectedTable table = buildSampleTable();
        ClassInfo classInfo = ClassInfo.build(table);
        assertTrue(classInfo.getAllFields().get(0).isPrimaryKey());
        assertFalse(classInfo.getAllFields().get(1).isPrimaryKey());

        File moduleDir = tempFolder.newFolder("demo-module");
        new File(moduleDir, "src/main/kotlin").mkdirs();
        new File(moduleDir, "src/main/resources").mkdirs();
        DomainInfo domainInfo = new DomainInfo();
        domainInfo.setModulePath(moduleDir.getAbsolutePath());
        domainInfo.setBasePath("src/main/kotlin");
        domainInfo.setBasePackage("com.example");
        domainInfo.setRelativePackage("domain");
        domainInfo.setEncoding("UTF-8");
        domainInfo.setFileName("User");

        List<ModuleInfoGo> moduleList = new ArrayList<>();
        for (TemplateSettingDTO dto : templates.values()) {
            ModuleInfoGo m = new ModuleInfoGo();
            m.setConfigName(dto.getConfigName());
            m.setConfigFileName(dto.getConfigFile());
            m.setModulePath(domainInfo.getModulePath());
            m.setBasePath(DomainPlaceHolder.replace(dto.getBasePath(), domainInfo));
            m.setPackageName(DomainPlaceHolder.replace(dto.getPackageName(), domainInfo));
            m.setFileName(DomainPlaceHolder.replace(dto.getFileName(), domainInfo));
            m.setSuffix(dto.getSuffix());
            m.setFileNameWithSuffix(m.getFileName() + dto.getSuffix());
            m.setEncoding(DomainPlaceHolder.replace(dto.getEncoding(), domainInfo));
            m.setNeedJdbcType(true);
            m.setEnable(true);
            moduleList.add(m);
        }

        for (ModuleInfoGo current : moduleList) {
            CustomTemplateRoot root = new CustomTemplateRoot();
            root.setTemplateBasePath(templateDir.getAbsolutePath());
            root.setDomainInfo(domainInfo);
            root.setModuleUIInfo(current);
            root.setModuleInfoList(moduleList);
            root.setTemplateSettingDTOList(new ArrayList<>(templates.values()));

            FreeMakerFormatter formatter = new FreeMakerFormatter(root, classInfo);
            String rendered = formatter.getFormattedContent(new TopLevelClass(current.getFileName()));
            assertFalse("Template rendering failed for " + current.getConfigName() + ": " + rendered,
                rendered.startsWith("填充模板出错"));

            switch (current.getConfigName()) {
                case "domain" -> {
                    assertEquals("User.kt", current.getFileNameWithSuffix());
                    assertTrue(rendered.contains("package com.example.domain"));
                    assertTrue(rendered.contains("data class User("));
                    assertTrue(rendered.contains("@TableId(type = IdType.AUTO)"));
                    assertTrue(rendered.contains("var id: Long? = null,"));
                    assertTrue(rendered.contains("var age: Int? = null,"));
                    assertTrue(rendered.contains("var createTime: LocalDateTime? = null"));
                    assertTrue(rendered.contains(") : Serializable"));
                }
                case "mapperInterface" -> {
                    assertEquals("UserMapper.kt", current.getFileNameWithSuffix());
                    assertTrue(rendered.contains("interface UserMapper : BaseMapper<User>"));
                }
                case "serviceInterface" -> {
                    assertEquals("UserService.kt", current.getFileNameWithSuffix());
                    assertTrue(rendered.contains("interface UserService : IService<User>"));
                }
                case "serviceImpl" -> {
                    assertEquals("UserServiceImpl.kt", current.getFileNameWithSuffix());
                    assertTrue(rendered.contains("open class UserServiceImpl : ServiceImpl<UserMapper, User>(), UserService"));
                }
                case "mapperXml" -> {
                    assertEquals("UserMapper.xml", current.getFileNameWithSuffix());
                    assertTrue(rendered.contains("<mapper namespace=\"com.example.mapper.UserMapper\">"));
                    assertTrue(rendered.contains("<resultMap id=\"BaseResultMap\" type=\"com.example.domain.User\">"));
                }
            }
        }
    }

    private static IntrospectedTable buildSampleTable() {
        Context context = new Context(ModelType.CONDITIONAL);
        TableConfiguration tc = new TableConfiguration(context);
        tc.setTableName("t_user");
        tc.setDomainObjectName("User");

        IntrospectedTable table = new org.mybatis.generator.codegen.mybatis3.IntrospectedTableMyBatis3Impl();
        table.setContext(context);
        table.setTableConfiguration(tc);
        table.setFullyQualifiedTable(new org.mybatis.generator.api.FullyQualifiedTable(
            null, null, "t_user", "User", null, false, null, null, null, false, null, context
        ));
        table.setBaseRecordType("com.example.domain.User");
        table.setRemarks("用户表");

        IntrospectedColumn id = new IntrospectedColumn();
        id.setActualColumnName("id");
        id.setJavaProperty("id");
        id.setJdbcType(Types.BIGINT);
        id.setJdbcTypeName("BIGINT");
        id.setFullyQualifiedJavaType(new FullyQualifiedJavaType("java.lang.Long"));
        id.setAutoIncrement(true);
        id.setRemarks("主键");
        table.addColumn(id);
        table.addPrimaryKeyColumn("id");

        IntrospectedColumn age = new IntrospectedColumn();
        age.setActualColumnName("age");
        age.setJavaProperty("age");
        age.setJdbcType(Types.INTEGER);
        age.setJdbcTypeName("INTEGER");
        age.setFullyQualifiedJavaType(new FullyQualifiedJavaType("java.lang.Integer"));
        age.setRemarks("年龄");
        table.addColumn(age);

        IntrospectedColumn createTime = new IntrospectedColumn();
        createTime.setActualColumnName("create_time");
        createTime.setJavaProperty("createTime");
        createTime.setJdbcType(Types.TIMESTAMP);
        createTime.setJdbcTypeName("TIMESTAMP");
        createTime.setFullyQualifiedJavaType(new FullyQualifiedJavaType("java.time.LocalDateTime"));
        createTime.setRemarks("创建时间");
        table.addColumn(createTime);

        return table;
    }
}
