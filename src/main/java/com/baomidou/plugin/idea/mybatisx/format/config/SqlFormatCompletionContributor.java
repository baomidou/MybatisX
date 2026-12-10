package com.baomidou.plugin.idea.mybatisx.format.config;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.json.psi.JsonObject;
import com.intellij.json.psi.JsonProperty;
import com.intellij.openapi.editor.Document;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.yaml.psi.YAMLKeyValue;
import org.jetbrains.yaml.psi.YAMLMapping;
import org.jetbrains.yaml.psi.YAMLValue;

import javax.swing.Icon;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Provides localized auto-completion (with human-readable meanings and uppercase enum/dialect values)
 * for {@code .sqlformat}, {@code .sqlformat.yml}, {@code .sqlformat.yaml}, and {@code .sqlformat.json}.
 */
public class SqlFormatCompletionContributor extends CompletionContributor {

    private static final List<ValueSpec> DIALECT_VALUES = List.of(
        val("ANSI", "sqlformat.completion.val.dialect.ANSI"),
        val("MYSQL", "sqlformat.completion.val.dialect.MYSQL"),
        val("POSTGRESQL", "sqlformat.completion.val.dialect.POSTGRESQL"),
        val("SQLSERVER", "sqlformat.completion.val.dialect.SQLSERVER"),
        val("ORACLE", "sqlformat.completion.val.dialect.ORACLE"),
        val("SQLITE", "sqlformat.completion.val.dialect.SQLITE"),
        val("BIGQUERY", "sqlformat.completion.val.dialect.BIGQUERY"),
        val("SNOWFLAKE", "sqlformat.completion.val.dialect.SNOWFLAKE"),
        val("MARIADB", "sqlformat.completion.val.dialect.MARIADB"),
        val("TIDB", "sqlformat.completion.val.dialect.TIDB"),
        val("POSTGRES", "sqlformat.completion.val.dialect.POSTGRES"),
        val("PG", "sqlformat.completion.val.dialect.PG"),
        val("PGSQL", "sqlformat.completion.val.dialect.PGSQL"),
        val("MSSQL", "sqlformat.completion.val.dialect.MSSQL"),
        val("TSQL", "sqlformat.completion.val.dialect.TSQL"),
        val("SQL_SERVER", "sqlformat.completion.val.dialect.SQL_SERVER"),
        val("PLSQL", "sqlformat.completion.val.dialect.PLSQL"),
        val("BQ", "sqlformat.completion.val.dialect.BQ")
    );

    private static final List<ValueSpec> BOOLEAN_VALUES = List.of(
        val("true", "sqlformat.completion.val.bool.true"),
        val("false", "sqlformat.completion.val.bool.false")
    );

    private static final List<ValueSpec> CASE_VALUES = List.of(
        val("UPPER", "sqlformat.completion.val.case.UPPER"),
        val("LOWER", "sqlformat.completion.val.case.LOWER"),
        val("PRESERVE", "sqlformat.completion.val.case.PRESERVE")
    );

    private static final List<ValueSpec> WRAP_VALUES = List.of(
        val("AUTO", "sqlformat.completion.val.wrap.AUTO"),
        val("ALWAYS", "sqlformat.completion.val.wrap.ALWAYS"),
        val("NEVER", "sqlformat.completion.val.wrap.NEVER")
    );

    private static final List<ValueSpec> WIDTH_VALUES = List.of(
        val("ADAPTIVE", "sqlformat.completion.val.width.ADAPTIVE"),
        val("FIXED", "sqlformat.completion.val.width.FIXED")
    );

    private static final List<ValueSpec> TAG_INDENT_VALUES = List.of(
        val("INDENT", "sqlformat.completion.val.tagIndent.INDENT"),
        val("ALIGN", "sqlformat.completion.val.tagIndent.ALIGN")
    );

    private static final Map<String, List<KeySpec>> OBJECT_KEYS = new LinkedHashMap<>();
    private static final Map<String, List<ValueSpec>> VALUE_CHOICES = new LinkedHashMap<>();

    static {
        OBJECT_KEYS.put("", List.of(
            key("dialect", false, "sqlformat.completion.key.dialect"),
            key("customDialects", true, "sqlformat.completion.key.customDialects"),
            key("style", true, "sqlformat.completion.key.style"),
            key("mybatis", true, "sqlformat.completion.key.mybatis")
        ));

        OBJECT_KEYS.put("customDialects.*", List.of(
            key("extends", false, "sqlformat.completion.key.customDialects.extends"),
            key("extendsDialect", false, "sqlformat.completion.key.customDialects.extendsDialect"),
            key("extraKeywords", false, "sqlformat.completion.key.customDialects.extraKeywords"),
            key("extraFunctions", false, "sqlformat.completion.key.customDialects.extraFunctions"),
            key("extraDataTypes", false, "sqlformat.completion.key.customDialects.extraDataTypes"),
            key("identifierQuote", false, "sqlformat.completion.key.customDialects.identifierQuote"),
            key("stringQuote", false, "sqlformat.completion.key.customDialects.stringQuote"),
            key("supportsDollarQuotedStrings", false, "sqlformat.completion.key.customDialects.supportsDollarQuotedStrings"),
            key("supportsHashLineComment", false, "sqlformat.completion.key.customDialects.supportsHashLineComment")
        ));

        OBJECT_KEYS.put("style", List.of(
            key("preset", false, "sqlformat.completion.key.style.preset"),
            key("indentSize", false, "sqlformat.completion.key.style.indentSize"),
            key("useTabs", false, "sqlformat.completion.key.style.useTabs"),
            key("maxLineLength", false, "sqlformat.completion.key.style.maxLineLength"),
            key("preserveBlankLines", false, "sqlformat.completion.key.style.preserveBlankLines"),
            key("semicolon", false, "sqlformat.completion.key.style.semicolon"),
            key("case", true, "sqlformat.completion.key.style.case"),
            key("newlines", true, "sqlformat.completion.key.style.newlines"),
            key("alignment", true, "sqlformat.completion.key.style.alignment")
        ));

        OBJECT_KEYS.put("style.case", List.of(
            key("keywords", false, "sqlformat.completion.key.style.case.keywords"),
            key("functions", false, "sqlformat.completion.key.style.case.functions"),
            key("dataTypes", false, "sqlformat.completion.key.style.case.dataTypes"),
            key("identifiers", false, "sqlformat.completion.key.style.case.identifiers")
        ));

        OBJECT_KEYS.put("style.newlines", List.of(
            key("majorClauses", false, "sqlformat.completion.key.style.newlines.majorClauses"),
            key("selectColumns", false, "sqlformat.completion.key.style.newlines.selectColumns"),
            key("selectWidthMode", false, "sqlformat.completion.key.style.newlines.selectWidthMode"),
            key("selectMaxLineLength", false, "sqlformat.completion.key.style.newlines.selectMaxLineLength"),
            key("insertColumns", false, "sqlformat.completion.key.style.newlines.insertColumns"),
            key("insertWidthMode", false, "sqlformat.completion.key.style.newlines.insertWidthMode"),
            key("insertMaxLineLength", false, "sqlformat.completion.key.style.newlines.insertMaxLineLength"),
            key("commaPosition", false, "sqlformat.completion.key.style.newlines.commaPosition"),
            key("joinBreak", false, "sqlformat.completion.key.style.newlines.joinBreak"),
            key("joinOnNewLine", false, "sqlformat.completion.key.style.newlines.joinOnNewLine"),
            key("logicalOperator", false, "sqlformat.completion.key.style.newlines.logicalOperator"),
            key("subqueryNewline", false, "sqlformat.completion.key.style.newlines.subqueryNewline"),
            key("windowOverWrap", false, "sqlformat.completion.key.style.newlines.windowOverWrap"),
            key("functionCallWrap", false, "sqlformat.completion.key.style.newlines.functionCallWrap"),
            key("functionCallMaxLength", false, "sqlformat.completion.key.style.newlines.functionCallMaxLength")
        ));

        OBJECT_KEYS.put("style.alignment", List.of(
            key("keywords", false, "sqlformat.completion.key.style.alignment.keywords"),
            key("aliases", false, "sqlformat.completion.key.style.alignment.aliases"),
            key("operators", false, "sqlformat.completion.key.style.alignment.operators"),
            key("parenOpen", false, "sqlformat.completion.key.style.alignment.parenOpen"),
            key("parenClose", false, "sqlformat.completion.key.style.alignment.parenClose")
        ));

        OBJECT_KEYS.put("mybatis", List.of(
            key("preservePlaceholders", false, "sqlformat.completion.key.mybatis.preservePlaceholders"),
            key("formatDynamicTags", false, "sqlformat.completion.key.mybatis.formatDynamicTags"),
            key("dynamicTagAlignment", false, "sqlformat.completion.key.mybatis.dynamicTagAlignment"),
            key("branchTagBodyIndent", false, "sqlformat.completion.key.mybatis.branchTagBodyIndent"),
            key("containerTagBodyIndent", false, "sqlformat.completion.key.mybatis.containerTagBodyIndent"),
            key("formatAnnotationSql", false, "sqlformat.completion.key.mybatis.formatAnnotationSql"),
            key("annotationSqlStyle", false, "sqlformat.completion.key.mybatis.annotationSqlStyle")
        ));

        VALUE_CHOICES.put("dialect", DIALECT_VALUES);
        VALUE_CHOICES.put("customDialects.*.extends", DIALECT_VALUES);
        VALUE_CHOICES.put("customDialects.*.extendsDialect", DIALECT_VALUES);
        VALUE_CHOICES.put("customDialects.*.supportsDollarQuotedStrings", BOOLEAN_VALUES);
        VALUE_CHOICES.put("customDialects.*.supportsHashLineComment", BOOLEAN_VALUES);

        VALUE_CHOICES.put("style.preset", List.of(
            val("STANDARD", "sqlformat.completion.val.preset.STANDARD"),
            val("COMPACT", "sqlformat.completion.val.preset.COMPACT"),
            val("ALIGNED", "sqlformat.completion.val.preset.ALIGNED")
        ));
        VALUE_CHOICES.put("style.useTabs", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.preserveBlankLines", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.semicolon", List.of(
            val("PRESERVE", "sqlformat.completion.val.semicolon.PRESERVE"),
            val("ALWAYS", "sqlformat.completion.val.semicolon.ALWAYS"),
            val("NEVER", "sqlformat.completion.val.semicolon.NEVER")
        ));

        VALUE_CHOICES.put("style.case.keywords", CASE_VALUES);
        VALUE_CHOICES.put("style.case.functions", CASE_VALUES);
        VALUE_CHOICES.put("style.case.dataTypes", CASE_VALUES);
        VALUE_CHOICES.put("style.case.identifiers", CASE_VALUES);

        VALUE_CHOICES.put("style.newlines.majorClauses", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.newlines.selectColumns", WRAP_VALUES);
        VALUE_CHOICES.put("style.newlines.selectWidthMode", WIDTH_VALUES);
        VALUE_CHOICES.put("style.newlines.insertColumns", WRAP_VALUES);
        VALUE_CHOICES.put("style.newlines.insertWidthMode", WIDTH_VALUES);
        VALUE_CHOICES.put("style.newlines.commaPosition", List.of(
            val("AFTER", "sqlformat.completion.val.comma.AFTER"),
            val("BEFORE", "sqlformat.completion.val.comma.BEFORE")
        ));
        VALUE_CHOICES.put("style.newlines.joinBreak", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.newlines.joinOnNewLine", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.newlines.logicalOperator", List.of(
            val("BEFORE", "sqlformat.completion.val.logical.BEFORE"),
            val("AFTER", "sqlformat.completion.val.logical.AFTER")
        ));
        VALUE_CHOICES.put("style.newlines.subqueryNewline", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.newlines.windowOverWrap", WRAP_VALUES);
        VALUE_CHOICES.put("style.newlines.functionCallWrap", WRAP_VALUES);

        VALUE_CHOICES.put("style.alignment.keywords", List.of(
            val("NONE", "sqlformat.completion.val.kwAlign.NONE"),
            val("LEFT", "sqlformat.completion.val.kwAlign.LEFT"),
            val("RIGHT", "sqlformat.completion.val.kwAlign.RIGHT")
        ));
        VALUE_CHOICES.put("style.alignment.aliases", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.alignment.operators", BOOLEAN_VALUES);
        VALUE_CHOICES.put("style.alignment.parenOpen", List.of(
            val("AFTER_OPENING", "sqlformat.completion.val.parenOpen.AFTER_OPENING"),
            val("NEWLINE_INDENT", "sqlformat.completion.val.parenOpen.NEWLINE_INDENT"),
            val("LINE_START_INDENT", "sqlformat.completion.val.parenOpen.LINE_START_INDENT")
        ));
        VALUE_CHOICES.put("style.alignment.parenClose", List.of(
            val("LINE_START", "sqlformat.completion.val.parenClose.LINE_START"),
            val("WITH_OPENING", "sqlformat.completion.val.parenClose.WITH_OPENING")
        ));

        VALUE_CHOICES.put("mybatis.preservePlaceholders", BOOLEAN_VALUES);
        VALUE_CHOICES.put("mybatis.formatDynamicTags", BOOLEAN_VALUES);
        VALUE_CHOICES.put("mybatis.dynamicTagAlignment", List.of(
            val("WITH_SQL", "sqlformat.completion.val.tagAlign.WITH_SQL"),
            val("LEFTMOST", "sqlformat.completion.val.tagAlign.LEFTMOST")
        ));
        VALUE_CHOICES.put("mybatis.branchTagBodyIndent", TAG_INDENT_VALUES);
        VALUE_CHOICES.put("mybatis.containerTagBodyIndent", TAG_INDENT_VALUES);
        VALUE_CHOICES.put("mybatis.formatAnnotationSql", BOOLEAN_VALUES);
        VALUE_CHOICES.put("mybatis.annotationSqlStyle", List.of(
            val("PRESERVE", "sqlformat.completion.val.annoStyle.PRESERVE"),
            val("TEXT_BLOCK", "sqlformat.completion.val.annoStyle.TEXT_BLOCK"),
            val("STRING_ARRAY", "sqlformat.completion.val.annoStyle.STRING_ARRAY"),
            val("STRING_CONCAT", "sqlformat.completion.val.annoStyle.STRING_CONCAT")
        ));
    }

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        PsiFile originalFile = parameters.getOriginalFile();
        if (!isSqlFormatFile(originalFile)) {
            return;
        }

        PsiElement position = parameters.getPosition();
        ContextInfo context = resolveContext(position);
        if (context == null) {
            return;
        }

        Set<String> suppressedLowercase = new HashSet<>();
        if (context.isValue) {
            List<ValueSpec> values = VALUE_CHOICES.get(context.path);
            if (values != null) {
                for (int i = 0; i < values.size(); i++) {
                    ValueSpec spec = values.get(i);
                    String meaning = MybatisXBundle.message(spec.descKey);
                    LookupElement element = LookupElementBuilder.create(spec.value)
                        .withIcon(AllIcons.Nodes.Constant)
                        .withTypeText(meaning, true)
                        .bold();
                    result.addElement(PrioritizedLookupElement.withPriority(element, 200.0 - i));
                    suppressedLowercase.add(spec.value.toLowerCase(Locale.ROOT));
                }
            }
        } else {
            List<KeySpec> keys = OBJECT_KEYS.get(context.path);
            if (keys != null) {
                boolean isYaml = !context.isJson;
                for (int i = 0; i < keys.size(); i++) {
                    KeySpec spec = keys.get(i);
                    String meaning = MybatisXBundle.message(spec.descKey);
                    Icon icon = spec.isObject ? AllIcons.Json.Object : AllIcons.Nodes.Property;
                    LookupElementBuilder builder = LookupElementBuilder.create(spec.key)
                        .withIcon(icon)
                        .withTypeText(meaning, true);
                    if (isYaml) {
                        builder = builder.withInsertHandler(yamlKeyInsertHandler(spec.isObject));
                    }
                    result.addElement(PrioritizedLookupElement.withPriority(builder, 200.0 - i));
                    suppressedLowercase.add(spec.key.toLowerCase(Locale.ROOT));
                }
            }
        }

        if (!suppressedLowercase.isEmpty()) {
            result.runRemainingContributors(parameters, completionResult -> {
                String lower = completionResult.getLookupElement().getLookupString().toLowerCase(Locale.ROOT);
                if (!suppressedLowercase.contains(lower)) {
                    result.passResult(completionResult);
                }
            });
        }
    }

    private static boolean isSqlFormatFile(@Nullable PsiFile file) {
        if (file == null) {
            return false;
        }
        String name = file.getName().toLowerCase(Locale.ROOT);
        return ConfigLoader.DEFAULT_CONFIG_FILE_NAMES.contains(name);
    }

    private static @Nullable ContextInfo resolveContext(@NotNull PsiElement position) {
        if (PsiTreeUtil.getParentOfType(position, JsonObject.class, JsonProperty.class) != null) {
            return resolveJsonContext(position);
        }
        return resolveYamlContext(position);
    }

    private static @Nullable ContextInfo resolveYamlContext(@NotNull PsiElement position) {
        YAMLKeyValue currentKv = PsiTreeUtil.getParentOfType(position, YAMLKeyValue.class);
        if (currentKv != null) {
            PsiElement keyElem = currentKv.getKey();
            boolean inKey = keyElem != null && PsiTreeUtil.isAncestor(keyElem, position, false);
            if (!inKey) {
                YAMLValue value = currentKv.getValue();
                boolean inValue = value != null && PsiTreeUtil.isAncestor(value, position, false);
                boolean afterColonOnSameLine = false;
                if (!inValue && keyElem != null) {
                    int posOffset = position.getTextRange().getStartOffset();
                    int keyEnd = keyElem.getTextRange().getEndOffset();
                    if (posOffset > keyEnd) {
                        String between = position.getContainingFile().getText().substring(keyEnd, posOffset);
                        afterColonOnSameLine = between.indexOf(':') >= 0 && between.indexOf('\n') < 0;
                    }
                }
                if (inValue || afterColonOnSameLine) {
                    if (value instanceof YAMLMapping) {
                        return new ContextInfo(false, true, normalizePath(buildYamlPath(currentKv, true)));
                    }
                    return new ContextInfo(true, false, normalizePath(buildYamlPath(currentKv, true)));
                }
            }
            YAMLKeyValue parentKv = PsiTreeUtil.getParentOfType(currentKv, YAMLKeyValue.class, true);
            return new ContextInfo(false, false, normalizePath(buildYamlPath(parentKv, true)));
        }

        YAMLMapping mapping = PsiTreeUtil.getParentOfType(position, YAMLMapping.class);
        if (mapping != null) {
            YAMLKeyValue owner = PsiTreeUtil.getParentOfType(mapping, YAMLKeyValue.class);
            return new ContextInfo(false, false, normalizePath(buildYamlPath(owner, true)));
        }
        return new ContextInfo(false, false, "");
    }

    private static @Nullable ContextInfo resolveJsonContext(@NotNull PsiElement position) {
        JsonProperty prop = PsiTreeUtil.getParentOfType(position, JsonProperty.class);
        if (prop != null) {
            boolean inKey = PsiTreeUtil.isAncestor(prop.getNameElement(), position, false);
            if (!inKey && prop.getValue() != null && PsiTreeUtil.isAncestor(prop.getValue(), position, false)) {
                if (prop.getValue() instanceof JsonObject) {
                    return new ContextInfo(false, true, normalizePath(buildJsonPath(prop)));
                }
                return new ContextInfo(true, true, normalizePath(buildJsonPath(prop)));
            }
            JsonProperty parentProp = PsiTreeUtil.getParentOfType(prop, JsonProperty.class, true);
            return new ContextInfo(false, true, normalizePath(buildJsonPath(parentProp)));
        }
        JsonObject obj = PsiTreeUtil.getParentOfType(position, JsonObject.class);
        if (obj != null) {
            JsonProperty owner = PsiTreeUtil.getParentOfType(obj, JsonProperty.class);
            return new ContextInfo(false, true, normalizePath(buildJsonPath(owner)));
        }
        return new ContextInfo(false, true, "");
    }

    private static List<String> buildYamlPath(@Nullable YAMLKeyValue kv, boolean includeSelf) {
        List<String> parts = new ArrayList<>();
        YAMLKeyValue cursor = includeSelf ? kv : PsiTreeUtil.getParentOfType(kv, YAMLKeyValue.class, true);
        while (cursor != null) {
            parts.add(cursor.getKeyText());
            cursor = PsiTreeUtil.getParentOfType(cursor, YAMLKeyValue.class, true);
        }
        Collections.reverse(parts);
        return parts;
    }

    private static List<String> buildJsonPath(@Nullable JsonProperty prop) {
        List<String> parts = new ArrayList<>();
        JsonProperty cursor = prop;
        while (cursor != null) {
            parts.add(cursor.getName());
            cursor = PsiTreeUtil.getParentOfType(cursor, JsonProperty.class, true);
        }
        Collections.reverse(parts);
        return parts;
    }

    private static String normalizePath(List<String> parts) {
        if (parts.isEmpty()) {
            return "";
        }
        if (parts.size() >= 2 && "customDialects".equals(parts.get(0))) {
            List<String> normalized = new ArrayList<>(parts);
            normalized.set(1, "*");
            return String.join(".", normalized);
        }
        return String.join(".", parts);
    }

    private static InsertHandler<LookupElement> yamlKeyInsertHandler(boolean isObject) {
        return (InsertionContext context, LookupElement item) -> {
            if (context.getCompletionChar() == ':') {
                return;
            }
            Document document = context.getDocument();
            int tailOffset = context.getTailOffset();
            CharSequence seq = document.getCharsSequence();
            int check = tailOffset;
            while (check < seq.length() && (seq.charAt(check) == ' ' || seq.charAt(check) == '\t')) {
                check++;
            }
            if (check < seq.length() && seq.charAt(check) == ':') {
                return;
            }
            if (isObject) {
                int lineNum = document.getLineNumber(tailOffset);
                int lineStart = document.getLineStartOffset(lineNum);
                StringBuilder indent = new StringBuilder();
                for (int i = lineStart; i < tailOffset; i++) {
                    char c = seq.charAt(i);
                    if (c == ' ' || c == '\t') {
                        indent.append(c);
                    } else {
                        break;
                    }
                }
                String suffix = ":\n" + indent + "  ";
                document.insertString(tailOffset, suffix);
                context.getEditor().getCaretModel().moveToOffset(tailOffset + suffix.length());
            } else {
                document.insertString(tailOffset, ": ");
                context.getEditor().getCaretModel().moveToOffset(tailOffset + 2);
            }
        };
    }

    private static KeySpec key(String key, boolean isObject, String descKey) {
        return new KeySpec(key, isObject, descKey);
    }

    private static ValueSpec val(String value, String descKey) {
        return new ValueSpec(value, descKey);
    }

    private record KeySpec(String key, boolean isObject, String descKey) {
    }

    private record ValueSpec(String value, String descKey) {
    }

    private record ContextInfo(boolean isValue, boolean isJson, String path) {
    }
}
