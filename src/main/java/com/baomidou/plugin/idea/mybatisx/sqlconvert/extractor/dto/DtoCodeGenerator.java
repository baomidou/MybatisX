package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure Java code generator for copying query result rows as DTO instantiation code
 * and generating new DTO class source files.
 */
public final class DtoCodeGenerator {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final Set<String> JAVA_KEYWORDS = Set.of(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "var", "record",
        "sealed", "permits", "yield", "true", "false", "null"
    );

    /**
     * Metadata snapshot of an existing DTO field discovered from PSI.
     */
    public record ExistingFieldInfo(
        @NotNull String fieldName,
        @NotNull String javaType,
        @NotNull String simpleType,
        boolean hasSetter,
        @Nullable String setterName,
        boolean recordComponent
    ) {
    }

    /**
     * Options controlling DTO instantiation code generation.
     */
    public record DtoGenerationOptions(
        @NotNull DtoListWrapper listWrapper,
        boolean includeNulls
    ) {
        public static DtoGenerationOptions defaults() {
            return new DtoGenerationOptions(DtoListWrapper.LIST_OF, false);
        }
    }

    /**
     * Options controlling new DTO class source file generation.
     */
    public record DtoClassOptions(
        boolean useLombok,
        boolean generateBuilder
    ) {
        public static DtoClassOptions defaults() {
            return new DtoClassOptions(true, true);
        }
    }

    private DtoCodeGenerator() {
    }

    /**
     * Infers a sensible default DTO class name from a table name or Mapper method name.
     */
    public static @NotNull String inferDefaultClassName(@Nullable String tableName,
                                                        @Nullable String methodName) {
        String candidate = null;
        if (tableName != null && !tableName.isBlank() && !"MY_TABLE".equalsIgnoreCase(tableName.trim())) {
            String clean = tableName.trim();
            int dot = clean.lastIndexOf('.');
            if (dot >= 0 && dot + 1 < clean.length()) {
                clean = clean.substring(dot + 1);
            }
            clean = stripIdentifierQuotes(clean);
            if (!clean.isBlank()) {
                candidate = toPascalCase(clean);
            }
        }
        if ((candidate == null || candidate.isBlank()) && methodName != null && !methodName.isBlank()) {
            String m = methodName.trim();
            for (String prefix : List.of("select", "query", "find", "list", "get", "search", "fetch")) {
                if (m.startsWith(prefix) && m.length() > prefix.length()
                    && Character.isUpperCase(m.charAt(prefix.length()))) {
                    m = m.substring(prefix.length());
                    break;
                }
            }
            if (!m.isBlank()) {
                candidate = toPascalCase(m);
            }
        }
        if (candidate == null || candidate.isBlank()) {
            return "QueryResultDTO";
        }
        if (candidate.endsWith("DTO") || candidate.endsWith("VO") || candidate.endsWith("Vo")) {
            return candidate;
        }
        if (candidate.endsWith("Dto")) {
            return candidate.substring(0, candidate.length() - 3) + "DTO";
        }
        return candidate + "DTO";
    }

    public static @NotNull String toCamelCase(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "field";
        }
        String clean = stripIdentifierQuotes(raw.trim());
        if (clean.isEmpty()) {
            return "field";
        }
        if (!containsSeparator(clean)) {
            if (isAllUpperOrDigits(clean)) {
                return clean.toLowerCase(Locale.ROOT);
            }
            if (clean.length() == 1) {
                return clean.toLowerCase(Locale.ROOT);
            }
            if (Character.isUpperCase(clean.charAt(0)) && Character.isLowerCase(clean.charAt(1))) {
                return Character.toLowerCase(clean.charAt(0)) + clean.substring(1);
            }
            if (Character.isUpperCase(clean.charAt(0)) && Character.isUpperCase(clean.charAt(1))) {
                return Character.toLowerCase(clean.charAt(0)) + clean.substring(1);
            }
            return clean;
        }
        String[] parts = clean.split("[_\\-\\s.]+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            String lower = part.toLowerCase(Locale.ROOT);
            if (sb.length() == 0) {
                sb.append(lower);
            } else {
                sb.append(Character.toUpperCase(lower.charAt(0))).append(lower.substring(1));
            }
        }
        return sb.length() == 0 ? "field" : sb.toString();
    }

    public static @NotNull String toPascalCase(@Nullable String raw) {
        String camel = toCamelCase(raw);
        if (camel.isEmpty()) {
            return "QueryResult";
        }
        return Character.toUpperCase(camel.charAt(0)) + camel.substring(1);
    }

    public static @NotNull String sanitizeIdentifier(@NotNull String raw) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (sb.length() == 0) {
                if (Character.isJavaIdentifierStart(ch)) {
                    sb.append(ch);
                } else if (Character.isDigit(ch)) {
                    sb.append("col").append(ch);
                }
            } else if (Character.isJavaIdentifierPart(ch)) {
                sb.append(ch);
            }
        }
        String result = sb.length() == 0 ? "field" : sb.toString();
        if (JAVA_KEYWORDS.contains(result)) {
            return result + "Value";
        }
        return result;
    }

    public static @NotNull String inferJavaType(@NotNull ResultColumnMeta col) {
        String typeUpper = col.typeName().toUpperCase(Locale.ROOT);
        if (col.isBoolean() || (typeUpper.startsWith("TINYINT") && typeUpper.contains("(1)"))) {
            return "java.lang.Boolean";
        }
        return switch (col.jdbcType()) {
            case Types.BIGINT -> "java.lang.Long";
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER -> "java.lang.Integer";
            case Types.DECIMAL, Types.NUMERIC -> "java.math.BigDecimal";
            case Types.DOUBLE -> "java.lang.Double";
            case Types.FLOAT, Types.REAL -> "java.lang.Float";
            case Types.DATE -> "java.time.LocalDate";
            case Types.TIME -> "java.time.LocalTime";
            case Types.TIMESTAMP -> "java.time.LocalDateTime";
            case Types.TIMESTAMP_WITH_TIMEZONE -> "java.time.OffsetDateTime";
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> "byte[]";
            default -> inferJavaTypeByName(typeUpper);
        };
    }

    private static @NotNull String inferJavaTypeByName(@NotNull String typeUpper) {
        if (typeUpper.contains("BIGINT") || typeUpper.equals("INT8") || typeUpper.contains("BIGSERIAL")) {
            return "java.lang.Long";
        }
        if (typeUpper.contains("INT") || typeUpper.contains("SERIAL")) {
            return "java.lang.Integer";
        }
        if (typeUpper.contains("DECIMAL") || typeUpper.contains("NUMERIC") || typeUpper.contains("NUMBER")) {
            return "java.math.BigDecimal";
        }
        if (typeUpper.contains("DOUBLE") || typeUpper.equals("FLOAT8")) {
            return "java.lang.Double";
        }
        if (typeUpper.contains("FLOAT") || typeUpper.contains("REAL") || typeUpper.equals("FLOAT4")) {
            return "java.lang.Float";
        }
        if (typeUpper.contains("DATETIME") || typeUpper.contains("TIMESTAMP")) {
            return "java.time.LocalDateTime";
        }
        if (typeUpper.equals("DATE")) {
            return "java.time.LocalDate";
        }
        if (typeUpper.equals("TIME")) {
            return "java.time.LocalTime";
        }
        if (typeUpper.contains("BLOB") || typeUpper.contains("BINARY") || typeUpper.equals("BYTEA")) {
            return "byte[]";
        }
        return "java.lang.String";
    }

    public static @NotNull String simpleTypeName(@NotNull String qualifiedType) {
        String trimmed = qualifiedType.trim();
        int lt = trimmed.indexOf('<');
        if (lt >= 0 && trimmed.endsWith(">")) {
            String base = simpleTypeName(trimmed.substring(0, lt));
            String inner = trimmed.substring(lt + 1, trimmed.length() - 1);
            String[] args = inner.split(",");
            List<String> simpleArgs = new ArrayList<>(args.length);
            for (String arg : args) {
                simpleArgs.add(simpleTypeName(arg));
            }
            return base + "<" + String.join(", ", simpleArgs) + ">";
        }
        int dot = trimmed.lastIndexOf('.');
        return dot >= 0 && dot + 1 < trimmed.length() ? trimmed.substring(dot + 1) : trimmed;
    }

    /**
     * Builds field specs for a brand-new DTO directly from query result columns.
     */
    public static @NotNull List<DtoFieldSpec> buildFieldsForNewDto(@NotNull ResultSelectionData selection,
                                                                   @Nullable Map<String, Map<String, String>> commentsByTable) {
        List<ResultColumnMeta> columns = selection.getColumns();
        List<DtoFieldSpec> fields = new ArrayList<>(columns.size());
        Set<String> usedNames = new HashSet<>();
        for (int i = 0; i < columns.size(); i++) {
            ResultColumnMeta col = columns.get(i);
            String baseName = sanitizeIdentifier(toCamelCase(col.name()));
            String uniqueName = baseName;
            int suffix = 2;
            while (!usedNames.add(uniqueName)) {
                uniqueName = baseName + suffix++;
            }
            String javaType = inferJavaType(col);
            String simpleType = simpleTypeName(javaType);
            String comment = lookupColumnComment(col, commentsByTable);
            fields.add(new DtoFieldSpec(
                uniqueName,
                javaType,
                simpleType,
                i,
                col.name(),
                comment,
                false,
                true,
                DtoFieldSpec.defaultSetterName(uniqueName),
                false
            ));
        }
        return fields;
    }

    /**
     * Matches query result columns against an existing DTO's fields using:
     * 1. exact case-insensitive name match
     * 2. snake_case -> camelCase case-insensitive match
     */
    public static @NotNull DtoTargetSpec buildTargetForExistingDto(@NotNull String className,
                                                                   @Nullable String packageName,
                                                                   @NotNull ResultSelectionData selection,
                                                                   @NotNull List<ExistingFieldInfo> existingFields,
                                                                   boolean hasBuilder,
                                                                   boolean hasNoArgConstructor,
                                                                   boolean hasAllArgsConstructor,
                                                                   boolean isRecord,
                                                                   @NotNull List<String> constructorFieldOrder,
                                                                   @NotNull DtoGenerationStyle recommendedStyle) {
        Map<String, ExistingFieldInfo> byLower = new LinkedHashMap<>();
        for (ExistingFieldInfo info : existingFields) {
            byLower.putIfAbsent(info.fieldName().toLowerCase(Locale.ROOT), info);
        }

        List<ResultColumnMeta> columns = selection.getColumns();
        List<DtoFieldSpec> matchedSpecs = new ArrayList<>();
        Set<String> usedExistingFields = new HashSet<>();
        int matchedCount = 0;

        for (int i = 0; i < columns.size(); i++) {
            ResultColumnMeta col = columns.get(i);
            String colName = col.name();
            ExistingFieldInfo match = byLower.get(colName.trim().toLowerCase(Locale.ROOT));
            if (match == null) {
                String camelLower = toCamelCase(colName).toLowerCase(Locale.ROOT);
                match = byLower.get(camelLower);
            }
            if (match == null && col.originColumnName() != null && !col.originColumnName().isBlank()) {
                match = byLower.get(col.originColumnName().trim().toLowerCase(Locale.ROOT));
                if (match == null) {
                    match = byLower.get(toCamelCase(col.originColumnName()).toLowerCase(Locale.ROOT));
                }
            }
            if (match != null && usedExistingFields.add(match.fieldName())) {
                matchedCount++;
                matchedSpecs.add(new DtoFieldSpec(
                    match.fieldName(),
                    match.javaType(),
                    match.simpleType(),
                    i,
                    colName,
                    null,
                    true,
                    match.hasSetter(),
                    match.setterName(),
                    match.recordComponent()
                ));
            }
        }

        return new DtoTargetSpec(
            className,
            packageName,
            true,
            recommendedStyle,
            recommendedStyle,
            hasBuilder,
            hasNoArgConstructor,
            hasAllArgsConstructor,
            isRecord,
            List.copyOf(constructorFieldOrder),
            matchedSpecs,
            columns.size(),
            matchedCount
        );
    }

    /**
     * Generates Java instantiation code for the selected result rows.
     */
    public static @NotNull String generateInstantiationCode(@NotNull ResultSelectionData selection,
                                                            @NotNull DtoTargetSpec target,
                                                            @NotNull DtoGenerationOptions options) {
        if (selection.isEmpty() || target.fields().isEmpty()) {
            return "// 没有可生成的匹配字段";
        }
        String className = target.className();
        int rowCount = selection.getRowCount();
        return switch (target.style()) {
            case SETTER -> generateSetterCode(selection, target, className, rowCount, options);
            case BUILDER -> generateBuilderCode(selection, target, className, rowCount, options);
            case CONSTRUCTOR -> generateConstructorCode(selection, target, className, rowCount, options);
        };
    }

    private static @NotNull String generateSetterCode(@NotNull ResultSelectionData selection,
                                                      @NotNull DtoTargetSpec target,
                                                      @NotNull String className,
                                                      int rowCount,
                                                      @NotNull DtoGenerationOptions options) {
        StringBuilder sb = new StringBuilder();
        if (rowCount == 1) {
            String varName = "dto";
            sb.append(className).append(" ").append(varName).append(" = new ").append(className).append("();\n");
            appendSetterStatements(sb, varName, selection, 0, target.fields(), options.includeNulls());
            return sb.toString().stripTrailing();
        }
        List<String> varNames = new ArrayList<>(rowCount);
        for (int r = 0; r < rowCount; r++) {
            String varName = "item" + (r + 1);
            varNames.add(varName);
            sb.append(className).append(" ").append(varName).append(" = new ").append(className).append("();\n");
            appendSetterStatements(sb, varName, selection, r, target.fields(), options.includeNulls());
            sb.append('\n');
        }
        sb.append("List<").append(className).append("> list = ")
            .append(options.listWrapper().getFactoryExpression())
            .append("(").append(String.join(", ", varNames)).append(");");
        return sb.toString();
    }

    private static void appendSetterStatements(@NotNull StringBuilder sb,
                                               @NotNull String varName,
                                               @NotNull ResultSelectionData selection,
                                               int rowIdx,
                                               @NotNull List<DtoFieldSpec> fields,
                                               boolean includeNulls) {
        for (DtoFieldSpec field : fields) {
            Object raw = selection.getValueAt(rowIdx, field.columnIndex());
            if (raw == null && !includeNulls) {
                continue;
            }
            sb.append(varName)
                .append('.')
                .append(field.effectiveSetterName())
                .append('(')
                .append(formatJavaLiteral(raw, field.javaType()))
                .append(");\n");
        }
    }

    private static @NotNull String generateBuilderCode(@NotNull ResultSelectionData selection,
                                                       @NotNull DtoTargetSpec target,
                                                       @NotNull String className,
                                                       int rowCount,
                                                       @NotNull DtoGenerationOptions options) {
        StringBuilder sb = new StringBuilder();
        if (rowCount == 1) {
            sb.append(className).append(" dto = ");
            appendBuilderExpression(sb, className, selection, 0, target.fields(), options.includeNulls(), "");
            sb.append(';');
            return sb.toString();
        }
        sb.append("List<").append(className).append("> list = ")
            .append(options.listWrapper().getFactoryExpression())
            .append("(\n");
        for (int r = 0; r < rowCount; r++) {
            sb.append("    ");
            appendBuilderExpression(sb, className, selection, r, target.fields(), options.includeNulls(), "    ");
            if (r + 1 < rowCount) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append(");");
        return sb.toString();
    }

    private static void appendBuilderExpression(@NotNull StringBuilder sb,
                                                @NotNull String className,
                                                @NotNull ResultSelectionData selection,
                                                int rowIdx,
                                                @NotNull List<DtoFieldSpec> fields,
                                                boolean includeNulls,
                                                @NotNull String baseIndent) {
        String stepIndent = baseIndent + "    ";
        sb.append(className).append(".builder()\n");
        for (DtoFieldSpec field : fields) {
            Object raw = selection.getValueAt(rowIdx, field.columnIndex());
            if (raw == null && !includeNulls) {
                continue;
            }
            sb.append(stepIndent)
                .append('.')
                .append(field.fieldName())
                .append('(')
                .append(formatJavaLiteral(raw, field.javaType()))
                .append(")\n");
        }
        sb.append(stepIndent).append(".build()");
    }

    private static @NotNull String generateConstructorCode(@NotNull ResultSelectionData selection,
                                                           @NotNull DtoTargetSpec target,
                                                           @NotNull String className,
                                                           int rowCount,
                                                           @NotNull DtoGenerationOptions options) {
        List<DtoFieldSpec> orderedArgs = resolveConstructorArgs(target);
        StringBuilder sb = new StringBuilder();
        if (rowCount == 1) {
            sb.append(className).append(" dto = ");
            appendConstructorExpression(sb, className, selection, 0, orderedArgs, "");
            sb.append(';');
            return sb.toString();
        }
        sb.append("List<").append(className).append("> list = ")
            .append(options.listWrapper().getFactoryExpression())
            .append("(\n");
        for (int r = 0; r < rowCount; r++) {
            sb.append("    ");
            appendConstructorExpression(sb, className, selection, r, orderedArgs, "    ");
            if (r + 1 < rowCount) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append(");");
        return sb.toString();
    }

    private static @NotNull List<DtoFieldSpec> resolveConstructorArgs(@NotNull DtoTargetSpec target) {
        if (target.constructorFieldOrder().isEmpty()) {
            return target.fields();
        }
        Map<String, DtoFieldSpec> byName = new HashMap<>();
        for (DtoFieldSpec field : target.fields()) {
            byName.put(field.fieldName().toLowerCase(Locale.ROOT), field);
        }
        List<DtoFieldSpec> ordered = new ArrayList<>(target.constructorFieldOrder().size());
        for (String paramName : target.constructorFieldOrder()) {
            DtoFieldSpec matched = byName.get(paramName.toLowerCase(Locale.ROOT));
            if (matched != null) {
                ordered.add(matched);
            } else {
                // Keep placeholder so generated constructor call preserves exact parameter arity.
                ordered.add(new DtoFieldSpec(paramName, "java.lang.Object", "Object", -1, paramName, null, false, false, null, target.isRecord()));
            }
        }
        return ordered;
    }

    private static void appendConstructorExpression(@NotNull StringBuilder sb,
                                                    @NotNull String className,
                                                    @NotNull ResultSelectionData selection,
                                                    int rowIdx,
                                                    @NotNull List<DtoFieldSpec> args,
                                                    @NotNull String baseIndent) {
        sb.append("new ").append(className).append('(');
        if (args.size() <= 3) {
            for (int i = 0; i < args.size(); i++) {
                DtoFieldSpec arg = args.get(i);
                Object raw = arg.columnIndex() >= 0 ? selection.getValueAt(rowIdx, arg.columnIndex()) : null;
                sb.append(formatJavaLiteral(raw, arg.javaType()));
                if (i + 1 < args.size()) {
                    sb.append(", ");
                }
            }
            sb.append(')');
            return;
        }
        String argIndent = baseIndent + "    ";
        sb.append('\n');
        for (int i = 0; i < args.size(); i++) {
            DtoFieldSpec arg = args.get(i);
            Object raw = arg.columnIndex() >= 0 ? selection.getValueAt(rowIdx, arg.columnIndex()) : null;
            sb.append(argIndent).append(formatJavaLiteral(raw, arg.javaType()));
            if (i + 1 < args.size()) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append(baseIndent).append(')');
    }

    /**
     * Formats a runtime query cell value into a valid Java literal matching {@code targetJavaType}.
     */
    public static @NotNull String formatJavaLiteral(@Nullable Object value, @NotNull String targetJavaType) {
        String normalizedType = targetJavaType.trim();
        if (value == null) {
            return defaultPrimitiveOrNull(normalizedType);
        }
        String str = value.toString();

        if (isBooleanType(normalizedType)) {
            boolean boolVal = parseBooleanValue(value);
            return boolVal ? "true" : "false";
        }
        if (isLongType(normalizedType)) {
            Long num = parseLongSafely(value);
            return num != null ? num + "L" : defaultPrimitiveOrNull(normalizedType);
        }
        if (isIntType(normalizedType)) {
            Long num = parseLongSafely(value);
            return num != null ? String.valueOf(num.intValue()) : defaultPrimitiveOrNull(normalizedType);
        }
        if (isShortType(normalizedType)) {
            Long num = parseLongSafely(value);
            return num != null ? "(short) " + num.shortValue() : defaultPrimitiveOrNull(normalizedType);
        }
        if (isByteType(normalizedType)) {
            Long num = parseLongSafely(value);
            return num != null ? "(byte) " + num.byteValue() : defaultPrimitiveOrNull(normalizedType);
        }
        if (isBigDecimalType(normalizedType)) {
            String cleaned = cleanNumericString(str);
            return "new BigDecimal(\"" + escapeJavaString(cleaned) + "\")";
        }
        if (isBigIntegerType(normalizedType)) {
            String cleaned = cleanNumericString(str);
            return "new BigInteger(\"" + escapeJavaString(cleaned) + "\")";
        }
        if (isDoubleType(normalizedType)) {
            String cleaned = cleanNumericString(str);
            return cleaned.contains(".") || cleaned.contains("e") || cleaned.contains("E")
                ? cleaned
                : cleaned + "d";
        }
        if (isFloatType(normalizedType)) {
            String cleaned = cleanNumericString(str);
            return cleaned + "f";
        }
        if (normalizedType.endsWith("LocalDate") && !normalizedType.endsWith("LocalDateTime")) {
            return "LocalDate.parse(\"" + escapeJavaString(formatDatePart(value)) + "\")";
        }
        if (normalizedType.endsWith("LocalTime")) {
            return "LocalTime.parse(\"" + escapeJavaString(formatTimePart(value)) + "\")";
        }
        if (normalizedType.endsWith("LocalDateTime")) {
            return "LocalDateTime.parse(\"" + escapeJavaString(formatDateTimePart(value)) + "\")";
        }
        if (normalizedType.endsWith("OffsetDateTime")) {
            String dt = value instanceof OffsetDateTime odt ? odt.toString() : str.replace(' ', 'T');
            return "OffsetDateTime.parse(\"" + escapeJavaString(dt) + "\")";
        }
        if (normalizedType.equals("byte[]")) {
            if (value instanceof byte[] bytes) {
                return "Base64.getDecoder().decode(\"" + Base64.getEncoder().encodeToString(bytes) + "\")";
            }
            return "\"" + escapeJavaString(str) + "\".getBytes()";
        }
        return "\"" + escapeJavaString(str) + "\"";
    }

    /**
     * Generates a complete compilable Java source file for a new DTO class.
     */
    public static @NotNull String generateDtoClassSource(@NotNull DtoTargetSpec target,
                                                         @NotNull DtoClassOptions options) {
        StringBuilder sb = new StringBuilder();
        if (target.packageName() != null && !target.packageName().isBlank()) {
            sb.append("package ").append(target.packageName().trim()).append(";\n\n");
        }

        Set<String> imports = new TreeSet<>();
        if (options.useLombok()) {
            imports.add("lombok.Data");
            if (options.generateBuilder()) {
                imports.add("lombok.Builder");
                imports.add("lombok.NoArgsConstructor");
                imports.add("lombok.AllArgsConstructor");
            }
        }
        for (DtoFieldSpec field : target.fields()) {
            String t = field.javaType().trim();
            if (t.contains(".") && !t.startsWith("java.lang.")) {
                imports.add(t);
            }
        }
        if (!imports.isEmpty()) {
            for (String imp : imports) {
                sb.append("import ").append(imp).append(";\n");
            }
            sb.append('\n');
        }

        if (options.useLombok()) {
            sb.append("@Data\n");
            if (options.generateBuilder()) {
                sb.append("@Builder\n");
                sb.append("@NoArgsConstructor\n");
                sb.append("@AllArgsConstructor\n");
            }
        }
        sb.append("public class ").append(target.className()).append(" {\n");
        for (DtoFieldSpec field : target.fields()) {
            sb.append('\n');
            if (field.comment() != null && !field.comment().isBlank()) {
                String commentLine = field.comment().replace("*/", "* /").replace("\r\n", " ").replace('\n', ' ').trim();
                sb.append("    /**\n");
                sb.append("     * ").append(commentLine).append('\n');
                sb.append("     */\n");
            }
            sb.append("    private ").append(field.simpleType()).append(' ').append(field.fieldName()).append(";\n");
        }

        if (!options.useLombok()) {
            for (DtoFieldSpec field : target.fields()) {
                String cap = capitalizeField(field.fieldName());
                String getterPrefix = "boolean".equals(field.simpleType()) ? "is" : "get";
                sb.append('\n');
                sb.append("    public ").append(field.simpleType()).append(' ').append(getterPrefix).append(cap).append("() {\n");
                sb.append("        return ").append(field.fieldName()).append(";\n");
                sb.append("    }\n\n");
                sb.append("    public void ").append(field.effectiveSetterName()).append('(')
                    .append(field.simpleType()).append(' ').append(field.fieldName()).append(") {\n");
                sb.append("        this.").append(field.fieldName()).append(" = ").append(field.fieldName()).append(";\n");
                sb.append("    }\n");
            }
        }

        sb.append("}\n");
        return sb.toString();
    }

    private static @Nullable String lookupColumnComment(@NotNull ResultColumnMeta col,
                                                        @Nullable Map<String, Map<String, String>> commentsByTable) {
        if (commentsByTable == null || commentsByTable.isEmpty()) {
            return null;
        }
        String table = col.originTableName() != null && !col.originTableName().isBlank()
            ? col.originTableName()
            : col.tableName();
        String originCol = col.originColumnName() != null && !col.originColumnName().isBlank()
            ? col.originColumnName()
            : col.name();
        if (table != null && !table.isBlank()) {
            Map<String, String> tableMap = commentsByTable.get(table.trim().toLowerCase(Locale.ROOT));
            if (tableMap != null) {
                String found = findCaseInsensitive(tableMap, originCol);
                if (found != null && !found.isBlank()) {
                    return found;
                }
                found = findCaseInsensitive(tableMap, col.name());
                if (found != null && !found.isBlank()) {
                    return found;
                }
            }
        }
        return null;
    }

    private static @Nullable String findCaseInsensitive(@NotNull Map<String, String> map, @Nullable String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String exact = map.get(key);
        if (exact != null) {
            return exact;
        }
        String lower = key.trim().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (entry.getKey() != null && entry.getKey().trim().toLowerCase(Locale.ROOT).equals(lower)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static @NotNull String defaultPrimitiveOrNull(@NotNull String type) {
        return switch (type) {
            case "boolean" -> "false";
            case "byte" -> "(byte) 0";
            case "short" -> "(short) 0";
            case "int" -> "0";
            case "long" -> "0L";
            case "float" -> "0f";
            case "double" -> "0d";
            case "char" -> "'\\0'";
            default -> "null";
        };
    }

    private static boolean isBooleanType(@NotNull String t) {
        return "boolean".equals(t) || "Boolean".equals(t) || "java.lang.Boolean".equals(t);
    }

    private static boolean isLongType(@NotNull String t) {
        return "long".equals(t) || "Long".equals(t) || "java.lang.Long".equals(t);
    }

    private static boolean isIntType(@NotNull String t) {
        return "int".equals(t) || "Integer".equals(t) || "java.lang.Integer".equals(t);
    }

    private static boolean isShortType(@NotNull String t) {
        return "short".equals(t) || "Short".equals(t) || "java.lang.Short".equals(t);
    }

    private static boolean isByteType(@NotNull String t) {
        return "byte".equals(t) || "Byte".equals(t) || "java.lang.Byte".equals(t);
    }

    private static boolean isBigDecimalType(@NotNull String t) {
        return "BigDecimal".equals(t) || "java.math.BigDecimal".equals(t);
    }

    private static boolean isBigIntegerType(@NotNull String t) {
        return "BigInteger".equals(t) || "java.math.BigInteger".equals(t);
    }

    private static boolean isDoubleType(@NotNull String t) {
        return "double".equals(t) || "Double".equals(t) || "java.lang.Double".equals(t);
    }

    private static boolean isFloatType(@NotNull String t) {
        return "float".equals(t) || "Float".equals(t) || "java.lang.Float".equals(t);
    }

    private static boolean parseBooleanValue(@NotNull Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.intValue() != 0;
        }
        String s = value.toString().trim().toLowerCase(Locale.ROOT);
        return "true".equals(s) || "1".equals(s) || "y".equals(s) || "yes".equals(s);
    }

    private static @Nullable Long parseLongSafely(@NotNull Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        String s = value.toString().trim();
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ex) {
            try {
                return new BigDecimal(s).longValue();
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
    }

    private static @NotNull String cleanNumericString(@NotNull String raw) {
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? "0" : trimmed;
    }

    private static @NotNull String formatDatePart(@NotNull Object value) {
        if (value instanceof LocalDate ld) {
            return ld.format(DATE_FMT);
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt.toLocalDate().format(DATE_FMT);
        }
        if (value instanceof Date d) {
            return d.toInstant().atZone(ZoneId.systemDefault()).toLocalDate().format(DATE_FMT);
        }
        String s = value.toString().trim();
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    private static @NotNull String formatTimePart(@NotNull Object value) {
        if (value instanceof LocalTime lt) {
            return lt.format(TIME_FMT);
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt.toLocalTime().format(TIME_FMT);
        }
        String s = value.toString().trim();
        int spaceIdx = s.indexOf(' ');
        if (spaceIdx >= 0 && spaceIdx + 1 < s.length()) {
            return s.substring(spaceIdx + 1);
        }
        int tIdx = s.indexOf('T');
        if (tIdx >= 0 && tIdx + 1 < s.length()) {
            return s.substring(tIdx + 1);
        }
        return s;
    }

    private static @NotNull String formatDateTimePart(@NotNull Object value) {
        if (value instanceof LocalDateTime ldt) {
            return ldt.format(DATETIME_FMT);
        }
        if (value instanceof Date d) {
            return d.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime().format(DATETIME_FMT);
        }
        String s = value.toString().trim().replace(' ', 'T');
        if (s.endsWith(".0")) {
            s = s.substring(0, s.length() - 2);
        }
        return s;
    }

    private static @NotNull String escapeJavaString(@NotNull String raw) {
        StringBuilder sb = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            switch (ch) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static @NotNull String stripIdentifierQuotes(@NotNull String raw) {
        String s = raw.trim();
        if (s.length() >= 2 && ((s.startsWith("`") && s.endsWith("`"))
            || (s.startsWith("\"") && s.endsWith("\""))
            || (s.startsWith("[") && s.endsWith("]")))) {
            return s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    private static boolean containsSeparator(@NotNull String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '_' || ch == '-' || ch == ' ' || ch == '.') {
                return true;
            }
        }
        return false;
    }

    private static boolean isAllUpperOrDigits(@NotNull String s) {
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLetter(ch)) {
                hasLetter = true;
                if (!Character.isUpperCase(ch)) {
                    return false;
                }
            }
        }
        return hasLetter;
    }

    private static @NotNull String capitalizeField(@NotNull String fieldName) {
        if (fieldName.isEmpty()) {
            return fieldName;
        }
        if (fieldName.length() > 1 && Character.isLowerCase(fieldName.charAt(0)) && Character.isUpperCase(fieldName.charAt(1))) {
            return fieldName;
        }
        return Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
    }
}
