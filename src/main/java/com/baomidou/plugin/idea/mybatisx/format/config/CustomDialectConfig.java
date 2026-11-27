package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Configuration for extending or defining a custom SQL dialect.
 */
public class CustomDialectConfig {
    private String extendsDialect;
    private List<String> extraKeywords = new ArrayList<>();
    private List<String> extraFunctions = new ArrayList<>();
    private String identifierQuote;
    private String stringQuote;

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
        return this;
    }

    public CustomDialectConfig addExtraKeyword(String keyword) {
        if (keyword != null && !keyword.isBlank()) {
            this.extraKeywords.add(keyword.trim());
        }
        return this;
    }

    public List<String> getExtraFunctions() {
        return extraFunctions;
    }

    public CustomDialectConfig setExtraFunctions(List<String> extraFunctions) {
        this.extraFunctions = extraFunctions == null ? new ArrayList<>() : new ArrayList<>(extraFunctions);
        return this;
    }

    public CustomDialectConfig addExtraFunction(String function) {
        if (function != null && !function.isBlank()) {
            this.extraFunctions.add(function.trim());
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

    public CustomDialectConfig copy() {
        CustomDialectConfig copy = new CustomDialectConfig();
        copy.extendsDialect = this.extendsDialect;
        copy.extraKeywords = Collections.unmodifiableList(new ArrayList<>(this.extraKeywords));
        copy.extraFunctions = Collections.unmodifiableList(new ArrayList<>(this.extraFunctions));
        copy.identifierQuote = this.identifierQuote;
        copy.stringQuote = this.stringQuote;
        return copy;
    }
}
