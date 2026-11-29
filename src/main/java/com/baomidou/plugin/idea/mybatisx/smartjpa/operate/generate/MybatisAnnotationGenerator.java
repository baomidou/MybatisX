package com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 生成mybatis的xml文件内容.
 * 第一版在这里预留一个形式
 * 后续可以加入:  springjpa提示, 生成mybatis注解
 */
public class MybatisAnnotationGenerator implements Generator {

    /**
     * The constant ID.
     */
    public static final String ID = "id";
    /**
     * The constant RESULT_MAP.
     */
    public static final String RESULT_MAP = "resultMap";
    /**
     * The constant RESULT_TYPE.
     */
    public static final String RESULT_TYPE = "resultType";
    private final Mapper mapper;
    private final MapperClassGenerateFactory mapperClassGenerateFactory;
    private final Project project;

    /**
     * Instantiates a new Mybatis annotation generator.
     *
     * @param mapperClassGenerateFactory
     * @param mapper
     * @param project                    the project
     */
    public MybatisAnnotationGenerator(MapperClassGenerateFactory mapperClassGenerateFactory, Mapper mapper, @NotNull Project project) {
        this.mapperClassGenerateFactory = mapperClassGenerateFactory;
        this.mapper = mapper;
        this.project = project;
    }

    @Override
    public void generateSelect(String id, String value, Boolean isResultType, String resultMap, String resultType, List<TxField> resultFields, PsiClass entityClass) {
        List<String> importClass = new ArrayList<>();

        String resultMapAnnotationPrefix = "";
        if (!isResultType) {
            resultMapAnnotationPrefix = "@ResultMap(\"BaseResultMap\")";
            importClass.add("org.apache.ibatis.annotations.ResultMap");
        }
        String text = resultMapAnnotationPrefix + formatAnnotation("Select", value) + "\n";
        importClass.add("org.apache.ibatis.annotations.Select");
        mapperClassGenerateFactory.generateMethod(text, importClass);
    }

    private String formatAnnotation(String annotationName, String value) {
        String text = "<script>" + value + "</script>";
        if (MybatisXSettings.getInstance().isUseJdk17TextBlock()) {
            String escaped = text.replace("\"\"\"", "\\\"\"\"");
            return "@" + annotationName + "(\"\"\"\n" + escaped + "\n\"\"\")";
        }
        return "@" + annotationName + "(\"" + wrappedText(text) + "\")";
    }

    private String wrappedText(String text) {
        text = text.replace("\"", "\\\"");
        String[] split = text.split("\n");
        if (split.length > 1) {
            text = String.join("\" \n + \"", split);
        }
        return text;
    }

    @Override
    public void generateDelete(String id, String value) {
        String text = formatAnnotation("Delete", value);
        mapperClassGenerateFactory.generateMethod(text, Collections.singletonList("org.apache.ibatis.annotations.Delete"));
    }

    @Override
    public void generateInsert(String id, String value) {
        String text = formatAnnotation("Insert", value);
        mapperClassGenerateFactory.generateMethod(text, Collections.singletonList("org.apache.ibatis.annotations.Insert"));
    }

    @Override
    public void generateUpdate(String id, String value) {
        String text = formatAnnotation("Update", value);
        mapperClassGenerateFactory.generateMethod(text, Collections.singletonList("org.apache.ibatis.annotations.Update"));
    }

    @Override
    public boolean checkCanGenerate(Project project, PsiClass mapperClass) {
        return true;
    }
}
