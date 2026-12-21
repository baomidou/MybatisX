package com.baomidou.plugin.idea.mybatisx.generate.type;

import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateAnnotationType;


public class AnnotationTypeOperatorFactory {
    public static AnnotationTypeOperator findByType(String type) {
        return findByType(type, JpaAnnotationTypeOperator.JAVAX_PERSISTENCE_PACKAGE);
    }

    public static AnnotationTypeOperator findByType(String type, String jpaPackage) {
        TemplateAnnotationType templateAnnotationType = TemplateAnnotationType.valueOf(type);
        return switch (templateAnnotationType) {
            case JPA -> new JpaAnnotationTypeOperator(jpaPackage);
            case MYBATIS_PLUS3 -> new MybatisPlus3AnnotationTypeOperator();
            case MYBATIS_PLUS2 -> new MybatisPlus2AnnotationTypeOperator();
            default -> new NoneAnnotationTypeOperator();
        };
    }
}
