package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Configuration for extending or defining a custom SQL dialect.
 */
public class CustomDialectConfig {
    private String extendsDialect;
    private List<String> extraKeywords = new ArrayList<>();
    private List<String> extraFunctions = new ArrayList<>();
    private List<String> extraDataTypes = new ArrayList<>();
    private String identifierQuote;
    private String stringQuote;
    private Boolean supportsDollarQuotedStrings;
    private Boolean supportsHashLineComment;
    private boolean extraKeywordsExplicit;
    private boolean extraFunctionsExplicit;
    private boolean extraDataTypesExplicit;

    public String getExtendsDialect() {
        return extendsDialect;
    }

    public CustomDialectConfig setExtendsDialect(String extendsDialect) {
        this.extendsDialect = extendsDialect;
        return this;
    }

    public List<String> getExtraKeywords() {
        return extraKeywords;
    }

    public CustomDialectConfig setExtraKeywords(List<String> extraKeywords) {
        this.extraKeywords = extraKeywords == null ? new ArrayList<>() : new ArrayList<>(extraKeywords);
        this.extraKeywordsExplicit = true;
        return this;
    }

    public CustomDialectConfig addExtraKeyword(String keyword) {
        if (keyword != null && !keyword.isBlank()) {
            this.extraKeywords.add(keyword.trim());
            this.extraKeywordsExplicit = true;
        }
        return this;
    }

    public List<String> getExtraFunctions() {
        return extraFunctions;
    }

    public CustomDialectConfig setExtraFunctions(List<String> extraFunctions) {
        this.extraFunctions = extraFunctions == null ? new ArrayList<>() : new ArrayList<>(extraFunctions);
        this.extraFunctionsExplicit = true;
        return this;
    }

    public CustomDialectConfig addExtraFunction(String function) {
        if (function != null && !function.isBlank()) {
            this.extraFunctions.add(function.trim());
            this.extraFunctionsExplicit = true;
        }
        return this;
    }

    public String getIdentifierQuote() {
        return identifierQuote;
    }

    public CustomDialectConfig setIdentifierQuote(String identifierQuote) {
        this.identifierQuote = identifierQuote;
        return this;
    }

    public String getStringQuote() {
        return stringQuote;
    }

    public CustomDialectConfig setStringQuote(String stringQuote) {
        this.stringQuote = stringQuote;
        return this;
    }

    public List<String> getExtraDataTypes() {
        return extraDataTypes;
    }

    public CustomDialectConfig setExtraDataTypes(List<String> extraDataTypes) {
        this.extraDataTypes = extraDataTypes == null ? new ArrayList<>() : new ArrayList<>(extraDataTypes);
        this.extraDataTypesExplicit = true;
        return this;
    }

    public Boolean getSupportsDollarQuotedStrings() {
        return supportsDollarQuotedStrings;
    }

    public CustomDialectConfig setSupportsDollarQuotedStrings(Boolean supportsDollarQuotedStrings) {
        this.supportsDollarQuotedStrings = supportsDollarQuotedStrings;
        return this;
    }

    public Boolean getSupportsHashLineComment() {
        return supportsHashLineComment;
    }

    public CustomDialectConfig setSupportsHashLineComment(Boolean supportsHashLineComment) {
        this.supportsHashLineComment = supportsHashLineComment;
        return this;
    }

    public boolean isExtraDataTypesExplicit() {
        return extraDataTypesExplicit;
    }

    public boolean isExtraKeywordsExplicit() {
        return extraKeywordsExplicit;
    }

    public boolean isExtraFunctionsExplicit() {
        return extraFunctionsExplicit;
    }

    public CustomDialectConfig mergeWith(CustomDialectConfig override) {
        if (override == null) {
            return copy();
        }
        CustomDialectConfig merged = mutableCopy();
        if (override.extendsDialect != null && !override.extendsDialect.isBlank()) {
            merged.extendsDialect = override.extendsDialect;
        }
        if (override.extraKeywordsExplicit) {
            merged.setExtraKeywords(override.extraKeywords);
        }
        if (override.extraFunctionsExplicit) {
            merged.setExtraFunctions(override.extraFunctions);
        }
        if (override.extraDataTypesExplicit) {
            merged.setExtraDataTypes(override.extraDataTypes);
        }
        if (override.identifierQuote != null && !override.identifierQuote.isBlank()) {
            merged.identifierQuote = override.identifierQuote;
        }
        if (override.stringQuote != null && !override.stringQuote.isBlank()) {
            merged.stringQuote = override.stringQuote;
        }
        if (override.supportsDollarQuotedStrings != null) {
            merged.supportsDollarQuotedStrings = override.supportsDollarQuotedStrings;
        }
        if (override.supportsHashLineComment != null) {
            merged.supportsHashLineComment = override.supportsHashLineComment;
        }
        return merged;
    }

    public CustomDialectConfig mutableCopy() {
        CustomDialectConfig copy = new CustomDialectConfig();
        copy.extendsDialect = this.extendsDialect;
        copy.extraKeywords = new ArrayList<>(this.extraKeywords);
        copy.extraFunctions = new ArrayList<>(this.extraFunctions);
        copy.extraDataTypes = new ArrayList<>(this.extraDataTypes);
        copy.identifierQuote = this.identifierQuote;
        copy.stringQuote = this.stringQuote;
        copy.supportsDollarQuotedStrings = this.supportsDollarQuotedStrings;
        copy.supportsHashLineComment = this.supportsHashLineComment;
        copy.extraKeywordsExplicit = this.extraKeywordsExplicit;
        copy.extraFunctionsExplicit = this.extraFunctionsExplicit;
        copy.extraDataTypesExplicit = this.extraDataTypesExplicit;
        return copy;
    }

    public CustomDialectConfig copy() {
        CustomDialectConfig copy = new CustomDialectConfig();
        copy.extendsDialect = this.extendsDialect;
        copy.extraKeywords = Collections.unmodifiableList(new ArrayList<>(this.extraKeywords));
        copy.extraFunctions = Collections.unmodifiableList(new ArrayList<>(this.extraFunctions));
        copy.extraDataTypes = Collections.unmodifiableList(new ArrayList<>(this.extraDataTypes));
        copy.identifierQuote = this.identifierQuote;
        copy.stringQuote = this.stringQuote;
        copy.supportsDollarQuotedStrings = this.supportsDollarQuotedStrings;
        copy.supportsHashLineComment = this.supportsHashLineComment;
        copy.extraKeywordsExplicit = this.extraKeywordsExplicit;
        copy.extraFunctionsExplicit = this.extraFunctionsExplicit;
        copy.extraDataTypesExplicit = this.extraDataTypesExplicit;
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CustomDialectConfig)) return false;
        CustomDialectConfig that = (CustomDialectConfig) o;
        return Objects.equals(extendsDialect, that.extendsDialect)
            && Objects.equals(extraKeywords, that.extraKeywords)
            && Objects.equals(extraFunctions, that.extraFunctions)
            && Objects.equals(extraDataTypes, that.extraDataTypes)
            && Objects.equals(identifierQuote, that.identifierQuote)
            && Objects.equals(stringQuote, that.stringQuote)
            && Objects.equals(supportsDollarQuotedStrings, that.supportsDollarQuotedStrings)
            && Objects.equals(supportsHashLineComment, that.supportsHashLineComment);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            extendsDialect, extraKeywords, extraFunctions, extraDataTypes,
            identifierQuote, stringQuote, supportsDollarQuotedStrings, supportsHashLineComment
        );
    }
}
