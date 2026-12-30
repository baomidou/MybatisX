package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto;

/**
 * Multi-row list wrapper expression used when generating DTO instantiation code for multiple rows.
 */
public enum DtoListWrapper {
    LIST_OF("List.of"),
    ARRAYS_AS_LIST("Arrays.asList");

    private final String factoryExpression;

    DtoListWrapper(String factoryExpression) {
        this.factoryExpression = factoryExpression;
    }

    public String getFactoryExpression() {
        return factoryExpression;
    }
}
