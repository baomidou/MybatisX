package com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.intellij.openapi.project.Project;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiClass;
import com.intellij.psi.util.PsiUtil;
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
        AnnotationSqlStyle style = resolveEffectiveAnnotationStyle();
        return switch (style) {
            case TEXT_BLOCK -> {
                String escaped = text.replace("\"\"\"", "\\\"\"\"");
                yield "@" + annotationName + "(\"\"\"\n" + escaped + "\n\"\"\")";
            }
            case STRING_ARRAY -> "@" + annotationName + "(" + renderStringArray(text) + ")";
            case STRING_CONCAT, PRESERVE -> "@" + annotationName + "(\"" + wrappedText(text) + "\")";
        };
    }

    private AnnotationSqlStyle resolveEffectiveAnnotationStyle() {
        AnnotationSqlStyle configured = SqlFormatterProjectResolver.resolve(project)
            .getConfig().resolve().getAnnotationSqlStyle();
        boolean textBlocksSupported = isTextBlockSupported();
        if (configured == AnnotationSqlStyle.PRESERVE) {
            if (Boolean.FALSE.equals(MybatisXSettings.getInstance().getUseJdk17TextBlock())) {
                return AnnotationSqlStyle.STRING_CONCAT;
            }
            return textBlocksSupported ? AnnotationSqlStyle.TEXT_BLOCK : AnnotationSqlStyle.STRING_CONCAT;
        }
        if (configured == AnnotationSqlStyle.TEXT_BLOCK && !textBlocksSupported) {
            return AnnotationSqlStyle.STRING_CONCAT;
        }
        return configured;
    }

    private boolean isTextBlockSupported() {
        try {
            LanguageLevel level;
            if (mapperClassGenerateFactory != null && mapperClassGenerateFactory.getMapperClass() != null) {
                level = PsiUtil.getLanguageLevel(mapperClassGenerateFactory.getMapperClass());
            } else if (mapper != null && mapper.getXmlTag() != null) {
                level = PsiUtil.getLanguageLevel(mapper.getXmlTag());
            } else {
                level = PsiUtil.getLanguageLevel(project);
            }
            return level.isAtLeast(LanguageLevel.JDK_15);
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    private String renderStringArray(String text) {
        String escaped = text.replace("\"", "\\\"");
        String[] split = escaped.split("\n", -1);
        StringBuilder sb = new StringBuilder("{\n");
        for (int i = 0; i < split.length; i++) {
            sb.append('"').append(split[i]).append('"');
            if (i < split.length - 1) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append('}');
        return sb.toString();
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
