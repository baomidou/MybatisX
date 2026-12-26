package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.alias.AliasFacade;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.ResultMap;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiModifier;
import com.intellij.util.xml.DomUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Parses MyBatis {@code #{variable, key=value, ...}} placeholders into independent variable and option
 * {@link TextRange} segments, and resolves option targets such as {@code jdbcType=VARCHAR}.
 */
public final class HashMarkPlaceholderParser {

    static final String PREFIX = "#{";
    public static final String DOLLAR_PREFIX = "${";
    static final String JDBC_TYPE_FQN = "org.apache.ibatis.type.JdbcType";
    static final String SQL_TYPES_FQN = "java.sql.Types";
    static final String PARAMETER_MODE_FQN = "org.apache.ibatis.mapping.ParameterMode";
    static final String TYPE_HANDLER_FQN = "org.apache.ibatis.type.TypeHandler";

    private HashMarkPlaceholderParser() {
    }

    public record OptionSegment(
        @NotNull String key,
        @NotNull TextRange keyRange,
        @Nullable String value,
        @Nullable TextRange valueRange
    ) {
    }

    public record ParsedHashMark(
        @Nullable TextRange variableRange,
        @NotNull List<OptionSegment> options
    ) {
        public boolean hasOptions() {
            return !options.isEmpty();
        }
    }

    public record ParsedPlaceholder(
        @NotNull TextRange placeholderRange,
        @Nullable TextRange variableRange,
        boolean dollar,
        @NotNull List<OptionSegment> options
    ) {
    }

    public static boolean hasPlaceholder(@Nullable String text) {
        return text != null && (text.contains(PREFIX) || text.contains(DOLLAR_PREFIX));
    }

    /**
     * Parses a single {@code #{...}} or {@code ${...}} placeholder spanning {@code [openIndex, closeIndex]}.
     */
    public static @Nullable ParsedPlaceholder parseSinglePlaceholder(@NotNull String text, int openIndex, int closeIndex) {
        if (openIndex < 0 || closeIndex >= text.length()) {
            return null;
        }
        if (text.startsWith(PREFIX, openIndex)) {
            ParsedHashMark parsed = parseSingle(text, openIndex, closeIndex);
            if (parsed == null) {
                return null;
            }
            return new ParsedPlaceholder(new TextRange(openIndex, closeIndex + 1), parsed.variableRange(), false, parsed.options());
        }
        if (text.startsWith(DOLLAR_PREFIX, openIndex) && closeIndex > openIndex + DOLLAR_PREFIX.length() && text.charAt(closeIndex) == '}') {
            TextRange varRange = trimmedRange(text, openIndex + DOLLAR_PREFIX.length(), closeIndex);
            if (varRange == null) {
                return null;
            }
            return new ParsedPlaceholder(new TextRange(openIndex, closeIndex + 1), varRange, true, Collections.emptyList());
        }
        return null;
    }

    /**
     * Parses both {@code #{...}} and {@code ${...}} placeholders in source order.
     */
    public static @NotNull List<ParsedPlaceholder> parseAllPlaceholders(@NotNull String text) {
        List<ParsedPlaceholder> results = new ArrayList<>();
        int searchFrom = 0;
        int length = text.length();
        while (searchFrom < length) {
            int hashOpen = text.indexOf(PREFIX, searchFrom);
            int dollarOpen = text.indexOf(DOLLAR_PREFIX, searchFrom);
            int openIndex;
            boolean isDollar;
            if (hashOpen == -1 && dollarOpen == -1) {
                break;
            } else if (hashOpen == -1) {
                openIndex = dollarOpen;
                isDollar = true;
            } else if (dollarOpen == -1) {
                openIndex = hashOpen;
                isDollar = false;
            } else if (dollarOpen < hashOpen) {
                openIndex = dollarOpen;
                isDollar = true;
            } else {
                openIndex = hashOpen;
                isDollar = false;
            }

            int closeIndex = text.indexOf('}', openIndex + 2);
            if (closeIndex == -1) {
                break;
            }
            TextRange fullRange = new TextRange(openIndex, closeIndex + 1);
            if (isDollar) {
                TextRange varRange = trimmedRange(text, openIndex + 2, closeIndex);
                if (varRange != null) {
                    results.add(new ParsedPlaceholder(fullRange, varRange, true, Collections.emptyList()));
                }
            } else {
                ParsedHashMark parsed = parseSingle(text, openIndex, closeIndex);
                if (parsed != null) {
                    results.add(new ParsedPlaceholder(fullRange, parsed.variableRange(), false, parsed.options()));
                }
            }
            searchFrom = closeIndex + 1;
        }
        return results;
    }

    public static @NotNull List<ParsedHashMark> parseAll(@NotNull String text) {
        List<ParsedHashMark> results = new ArrayList<>();
        int searchFrom = 0;
        int length = text.length();
        while (searchFrom < length) {
            int openIndex = text.indexOf(PREFIX, searchFrom);
            if (openIndex == -1) {
                break;
            }
            int closeIndex = text.indexOf('}', openIndex + PREFIX.length());
            if (closeIndex == -1) {
                break;
            }
            ParsedHashMark parsed = parseSingle(text, openIndex, closeIndex);
            if (parsed != null) {
                results.add(parsed);
            }
            searchFrom = closeIndex + 1;
        }
        return results;
    }

    public static @Nullable ParsedHashMark parseSingle(@NotNull String text, int openIndex, int closeIndex) {
        int innerStart = openIndex + PREFIX.length();
        if (openIndex < 0 || closeIndex <= innerStart || closeIndex >= text.length()) {
            return null;
        }
        if (!text.startsWith(PREFIX, openIndex) || text.charAt(closeIndex) != '}') {
            return null;
        }

        int firstComma = findCharInRange(text, ',', innerStart, closeIndex);
        int varRawEnd = firstComma != -1 ? firstComma : closeIndex;
        TextRange variableRange = trimmedRange(text, innerStart, varRawEnd);

        if (firstComma == -1) {
            return variableRange == null ? null : new ParsedHashMark(variableRange, Collections.emptyList());
        }

        List<OptionSegment> options = new ArrayList<>();
        int chunkStart = firstComma + 1;
        while (chunkStart < closeIndex) {
            int nextComma = findCharInRange(text, ',', chunkStart, closeIndex);
            int chunkEnd = nextComma != -1 ? nextComma : closeIndex;
            OptionSegment option = parseOption(text, chunkStart, chunkEnd);
            if (option != null) {
                options.add(option);
            }
            if (nextComma == -1) {
                break;
            }
            chunkStart = nextComma + 1;
        }

        if (variableRange == null && options.isEmpty()) {
            return null;
        }
        return new ParsedHashMark(variableRange, Collections.unmodifiableList(options));
    }

    public static boolean isNavigableOptionKey(@NotNull String key) {
        return "jdbcType".equals(key) || "mode".equals(key) || "typeHandler".equals(key);
    }

    public static boolean isNavigableOptionValue(@NotNull String key) {
        return "jdbcType".equals(key)
            || "mode".equals(key)
            || "typeHandler".equals(key)
            || "javaType".equals(key)
            || "resultMap".equals(key);
    }

    public static @Nullable PsiElement resolveOptionKey(@NotNull PsiElement context, @NotNull OptionSegment option) {
        Project project = context.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }
        return switch (option.key()) {
            case "jdbcType" -> JavaUtils.findClazz(project, JDBC_TYPE_FQN)
                .or(() -> JavaUtils.findClazz(project, SQL_TYPES_FQN))
                .orElse(null);
            case "mode" -> JavaUtils.findClazz(project, PARAMETER_MODE_FQN).orElse(null);
            case "typeHandler" -> JavaUtils.findClazz(project, TYPE_HANDLER_FQN).orElse(null);
            default -> null;
        };
    }

    public static @Nullable PsiElement resolveOptionValue(@NotNull PsiElement context, @NotNull OptionSegment option) {
        String value = option.value();
        if (value == null || value.isEmpty()) {
            return null;
        }
        Project project = context.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }
        return switch (option.key()) {
            case "jdbcType" -> resolveJdbcTypeValue(project, value);
            case "mode" -> JavaUtils.findClazz(project, PARAMETER_MODE_FQN)
                .map(psiClass -> findEnumConstant(psiClass, value))
                .orElse(null);
            case "typeHandler", "javaType" -> AliasFacade.getInstance(project)
                .findPsiClass(context, value)
                .orElse(null);
            case "resultMap" -> resolveResultMapValue(context, value);
            default -> null;
        };
    }

    private static @Nullable OptionSegment parseOption(@NotNull String text, int start, int end) {
        int eqIndex = findCharInRange(text, '=', start, end);
        if (eqIndex == -1) {
            return null;
        }
        TextRange keyRange = trimmedRange(text, start, eqIndex);
        if (keyRange == null) {
            return null;
        }
        String key = keyRange.substring(text);
        TextRange valueRange = trimmedRange(text, eqIndex + 1, end);
        String value = valueRange != null ? valueRange.substring(text) : null;
        return new OptionSegment(key, keyRange, value, valueRange);
    }

    private static int findCharInRange(@NotNull String text, char ch, int start, int end) {
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == ch) {
                return i;
            }
        }
        return -1;
    }

    private static @Nullable TextRange trimmedRange(@NotNull String text, int start, int end) {
        int s = start;
        int e = end;
        while (s < e && Character.isWhitespace(text.charAt(s))) {
            s++;
        }
        while (e > s && Character.isWhitespace(text.charAt(e - 1))) {
            e--;
        }
        return s < e ? new TextRange(s, e) : null;
    }

    private static @Nullable PsiElement resolveJdbcTypeValue(@NotNull Project project, @NotNull String value) {
        Optional<PsiClass> jdbcTypeClass = JavaUtils.findClazz(project, JDBC_TYPE_FQN);
        if (jdbcTypeClass.isPresent()) {
            return findEnumConstant(jdbcTypeClass.get(), value);
        }
        Optional<PsiClass> sqlTypesClass = JavaUtils.findClazz(project, SQL_TYPES_FQN);
        if (sqlTypesClass.isPresent()) {
            return findStaticField(sqlTypesClass.get(), value);
        }
        return null;
    }

    private static @Nullable PsiField findEnumConstant(@NotNull PsiClass psiClass, @NotNull String name) {
        String qualifiedName = psiClass.getQualifiedName();
        for (PsiField field : psiClass.getAllFields()) {
            if (!field.getName().equalsIgnoreCase(name)) {
                continue;
            }
            if (field instanceof PsiEnumConstant
                || (qualifiedName != null && field.getType().getCanonicalText().equalsIgnoreCase(qualifiedName))) {
                return field;
            }
        }
        return null;
    }

    private static @Nullable PsiField findStaticField(@NotNull PsiClass psiClass, @NotNull String name) {
        for (PsiField field : psiClass.getAllFields()) {
            if (field.getName().equalsIgnoreCase(name) && field.hasModifierProperty(PsiModifier.STATIC)) {
                return field;
            }
        }
        return null;
    }

    private static @Nullable PsiElement resolveResultMapValue(@NotNull PsiElement context, @NotNull String resultMapId) {
        Mapper mapper = resolveMapper(context);
        if (mapper == null) {
            return null;
        }
        for (ResultMap resultMap : mapper.getResultMaps()) {
            if (resultMapId.equals(MapperUtils.getId(resultMap))) {
                return resultMap.getId().getXmlAttributeValue();
            }
        }
        return null;
    }

    private static @Nullable Mapper resolveMapper(@NotNull PsiElement context) {
        Mapper mapper = DomUtil.findDomElement(context, Mapper.class);
        if (mapper != null) {
            return mapper;
        }
        PsiElement host = InjectedLanguageManager.getInstance(context.getProject()).getInjectionHost(context);
        if (host != null) {
            return DomUtil.findDomElement(host, Mapper.class);
        }
        return null;
    }
}
