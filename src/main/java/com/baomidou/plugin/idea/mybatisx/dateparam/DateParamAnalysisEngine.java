package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamContextAnalyzer.ComparisonOp;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DateParamHintDisplayStyle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java inference engine that combines:
 * <ol>
 *   <li>Java parameter type (from Mapper method / POJO / {@code <foreach>} / {@code <bind>})</li>
 *   <li>MyBatis XML placeholder options ({@code jdbcType}, {@code javaType}, {@code typeHandler})</li>
 *   <li>Database dialect &amp; target column metadata ({@code DATE}, {@code DATETIME}, {@code TIMESTAMP}, {@code VARCHAR}, ...)</li>
 *   <li>SQL comparison operator ({@code >=}, {@code <=}, {@code BETWEEN}, {@code =}, ...)</li>
 * </ol>
 * to determine exact runtime parameter granularity, MyBatis {@code TypeHandler} behavior,
 * dialect-aware runtime SQL examples, and mismatch warnings.
 */
public final class DateParamAnalysisEngine {

    public static final String SAMPLE_DATE = "2026-12-26";
    public static final String SAMPLE_TIME = "14:35:20";
    public static final String SAMPLE_DATETIME = SAMPLE_DATE + " " + SAMPLE_TIME;

    private static final Set<String> JDBC_DATE_TIME_TYPES = Set.of(
        "DATE", "TIME", "TIMESTAMP", "DATETIME",
        "TIME_WITH_TIMEZONE", "TIMESTAMP_WITH_TIMEZONE", "DATETIMEOFFSET"
    );

    public enum DateParamGranularity {
        DATE_TIME,
        DATE_ONLY,
        TIME_ONLY,
        RAW_STRING,
        CUSTOM_HANDLER,
        UNKNOWN
    }

    public enum DbColumnTemporalKind {
        DATE_ONLY,
        DATE_TIME,
        TIME_ONLY,
        STRING,
        OTHER,
        UNKNOWN
    }

    public enum JavaTemporalKind {
        UTIL_DATE,
        CALENDAR,
        SQL_DATE,
        SQL_TIME,
        SQL_TIMESTAMP,
        LOCAL_DATE,
        LOCAL_TIME,
        LOCAL_DATE_TIME,
        INSTANT,
        OFFSET_DATE_TIME,
        ZONED_DATE_TIME,
        OFFSET_TIME,
        STRING,
        OTHER,
        UNKNOWN
    }

    public enum RiskKind {
        INEFFECTIVE_JDBC_TYPE_ON_JAVA_TIME,
        DATE_ONLY_ON_DATETIME_UPPER_BOUND,
        DATE_ONLY_ON_DATETIME_EQUALITY,
        DATETIME_ON_DATE_ONLY_COLUMN,
        ORACLE_TIMESTAMP_ON_DATE_COLUMN,
        TEMPORAL_PARAM_ON_STRING_COLUMN,
        STRING_PARAM_ON_TEMPORAL_COLUMN
    }

    public enum RiskSeverity {
        WARNING,
        WEAK_WARNING
    }

    public enum SuggestedFix {
        NONE,
        REMOVE_JDBC_TYPE,
        SET_JDBC_TYPE_DATE,
        SET_JDBC_TYPE_TIMESTAMP
    }

    public record DateParamRisk(
        @NotNull RiskKind kind,
        @NotNull RiskSeverity severity,
        @NotNull String message,
        @NotNull SuggestedFix suggestedFix
    ) {
    }

    public record RuntimeExample(
        @NotNull String sampleInput,
        @NotNull String preparingSql,
        @NotNull String parametersLog,
        @NotNull String effectiveDbSql,
        @Nullable String effectiveDbNote
    ) {
    }

    public record AnalysisInput(
        @NotNull String placeholderText,
        @NotNull String variableExpr,
        @Nullable String jdbcType,
        @Nullable String javaTypeAttr,
        @Nullable String typeHandler,
        @Nullable String javaTypeFqn,
        @Nullable String javaOwnerLabel,
        @Nullable String dbDialectId,
        boolean dataSourceConnected,
        @Nullable String tableName,
        @Nullable String columnName,
        @Nullable String columnDisplayExpr,
        @Nullable String columnDataType,
        @NotNull ComparisonOp operator
    ) {
    }

    public record AnalysisResult(
        @NotNull AnalysisInput input,
        @NotNull JavaTemporalKind javaKind,
        @NotNull DateParamGranularity granularity,
        @NotNull DbColumnTemporalKind columnKind,
        @NotNull String effectiveDialectDisplay,
        @NotNull String typeHandlerDisplay,
        @NotNull String jdbcBindingMethod,
        @NotNull RuntimeExample runtimeExample,
        @NotNull List<DateParamRisk> risks,
        boolean canSwitchToDateOnly,
        boolean canSwitchToDateTime,
        boolean hasIneffectiveJdbcType
    ) {
        public boolean hasWarnings() {
            return !risks.isEmpty();
        }

        public @Nullable DateParamRisk primaryRisk() {
            return risks.isEmpty() ? null : risks.get(0);
        }

        public @NotNull String formatInlayLabel(@NotNull DateParamHintDisplayStyle style) {
            String base = switch (granularity) {
                case DATE_TIME -> switch (style) {
                    case FORMAT -> "yyyy-MM-dd HH:mm:ss";
                    case EXAMPLE -> SAMPLE_DATETIME;
                    case LABEL -> MybatisXBundle.message("dateParam.granularity.short.dateTime");
                };
                case DATE_ONLY -> switch (style) {
                    case FORMAT -> "yyyy-MM-dd";
                    case EXAMPLE -> SAMPLE_DATE;
                    case LABEL -> MybatisXBundle.message("dateParam.granularity.short.dateOnly");
                };
                case TIME_ONLY -> switch (style) {
                    case FORMAT -> "HH:mm:ss";
                    case EXAMPLE -> SAMPLE_TIME;
                    case LABEL -> MybatisXBundle.message("dateParam.granularity.short.timeOnly");
                };
                case RAW_STRING -> MybatisXBundle.message("dateParam.granularity.short.rawString");
                case CUSTOM_HANDLER -> MybatisXBundle.message("dateParam.granularity.short.customHandler");
                case UNKNOWN -> MybatisXBundle.message("dateParam.granularity.short.unknown");
            };
            if (hasWarnings()) {
                return "⚠ " + base;
            }
            String prefix = switch (granularity) {
                case DATE_ONLY -> "📅 ";
                case DATE_TIME, TIME_ONLY -> "⏱ ";
                default -> "";
            };
            return prefix + base;
        }
    }

    private DateParamAnalysisEngine() {
    }

    /**
     * Returns {@code null} when the placeholder is not date/time-relevant (so non-date parameters stay completely silent).
     */
    public static @Nullable AnalysisResult analyze(@NotNull AnalysisInput input) {
        String effectiveJavaType = firstNonBlank(input.javaTypeFqn(), input.javaTypeAttr());
        JavaTemporalKind javaKind = classifyJavaType(effectiveJavaType);
        String jdbcUpper = normalizeUpper(input.jdbcType());
        boolean jdbcIsTemporal = jdbcUpper != null && JDBC_DATE_TIME_TYPES.contains(jdbcUpper);

        String canonicalDialect = normalizeDialect(input.dbDialectId());
        DbColumnTemporalKind columnKind = classifyDbColumn(input.columnDataType(), canonicalDialect);
        boolean columnIsTemporal = columnKind == DbColumnTemporalKind.DATE_ONLY
            || columnKind == DbColumnTemporalKind.DATE_TIME
            || columnKind == DbColumnTemporalKind.TIME_ONLY;

        boolean javaIsTemporal = isTemporalJavaKind(javaKind);
        boolean javaIsStringOrUnknown = javaKind == JavaTemporalKind.STRING || javaKind == JavaTemporalKind.UNKNOWN;

        // Only activate for date/time parameters (Java temporal, jdbcType temporal, or temporal DB column with String/unknown param)
        if (!javaIsTemporal && !jdbcIsTemporal && !(columnIsTemporal && javaIsStringOrUnknown)) {
            return null;
        }

        // Step 1: Determine MyBatis TypeHandler & runtime binding granularity
        String typeHandlerAttr = normalizeTrim(input.typeHandler());
        DateParamGranularity granularity;
        String typeHandlerDisplay;
        String jdbcBindingMethod;
        boolean ineffectiveJdbcType = false;

        if (typeHandlerAttr != null) {
            granularity = DateParamGranularity.CUSTOM_HANDLER;
            typeHandlerDisplay = shortClassName(typeHandlerAttr);
            jdbcBindingMethod = "TypeHandler.setParameter()";
        } else {
            HandlerInference inferred = inferBuiltInHandler(javaKind, jdbcUpper);
            granularity = inferred.granularity();
            typeHandlerDisplay = inferred.handlerName();
            jdbcBindingMethod = inferred.jdbcMethod();
            ineffectiveJdbcType = inferred.ineffectiveJdbcType();
        }

        // Step 2: Detect risks
        List<DateParamRisk> risks = detectRisks(
            input, javaKind, jdbcUpper, granularity, columnKind, canonicalDialect, ineffectiveJdbcType
        );

        // Step 3: Build realistic runtime SQL example
        RuntimeExample example = buildRuntimeExample(
            input, javaKind, granularity, columnKind, canonicalDialect
        );

        // Step 4: Determine toggle capabilities
        boolean supportsJdbcTruncation = (javaKind == JavaTemporalKind.UTIL_DATE
            || javaKind == JavaTemporalKind.CALENDAR
            || javaKind == JavaTemporalKind.UNKNOWN) && typeHandlerAttr == null;
        boolean canSwitchToDateOnly = supportsJdbcTruncation && !"DATE".equals(jdbcUpper);
        boolean canSwitchToDateTime = typeHandlerAttr == null
            && ("DATE".equals(jdbcUpper) || "TIME".equals(jdbcUpper));

        return new AnalysisResult(
            input,
            javaKind,
            granularity,
            columnKind,
            formatDialectDisplay(canonicalDialect),
            typeHandlerDisplay,
            jdbcBindingMethod,
            example,
            List.copyOf(risks),
            canSwitchToDateOnly,
            canSwitchToDateTime,
            ineffectiveJdbcType
        );
    }

    private record HandlerInference(
        @NotNull DateParamGranularity granularity,
        @NotNull String handlerName,
        @NotNull String jdbcMethod,
        boolean ineffectiveJdbcType
    ) {
    }

    private static @NotNull HandlerInference inferBuiltInHandler(@NotNull JavaTemporalKind javaKind,
                                                                 @Nullable String jdbcUpper) {
        return switch (javaKind) {
            case UTIL_DATE, CALENDAR -> {
                if ("DATE".equals(jdbcUpper)) {
                    yield new HandlerInference(DateParamGranularity.DATE_ONLY, "DateOnlyTypeHandler", "PreparedStatement.setDate()", false);
                }
                if ("TIME".equals(jdbcUpper)) {
                    yield new HandlerInference(DateParamGranularity.TIME_ONLY, "TimeOnlyTypeHandler", "PreparedStatement.setTime()", false);
                }
                yield new HandlerInference(DateParamGranularity.DATE_TIME, "DateTypeHandler", "PreparedStatement.setTimestamp()", false);
            }
            case LOCAL_DATE -> new HandlerInference(
                DateParamGranularity.DATE_ONLY, "LocalDateTypeHandler", "PreparedStatement.setObject(LocalDate)", false
            );
            case SQL_DATE -> new HandlerInference(
                DateParamGranularity.DATE_ONLY, "SqlDateTypeHandler", "PreparedStatement.setDate()", false
            );
            case LOCAL_TIME -> new HandlerInference(
                DateParamGranularity.TIME_ONLY, "LocalTimeTypeHandler", "PreparedStatement.setObject(LocalTime)", false
            );
            case SQL_TIME -> new HandlerInference(
                DateParamGranularity.TIME_ONLY, "SqlTimeTypeHandler", "PreparedStatement.setTime()", false
            );
            case LOCAL_DATE_TIME -> new HandlerInference(
                DateParamGranularity.DATE_TIME,
                "LocalDateTimeTypeHandler",
                "PreparedStatement.setObject(LocalDateTime)",
                "DATE".equals(jdbcUpper) || "TIME".equals(jdbcUpper)
            );
            case INSTANT -> new HandlerInference(
                DateParamGranularity.DATE_TIME,
                "InstantTypeHandler",
                "PreparedStatement.setTimestamp()",
                "DATE".equals(jdbcUpper) || "TIME".equals(jdbcUpper)
            );
            case OFFSET_DATE_TIME -> new HandlerInference(
                DateParamGranularity.DATE_TIME,
                "OffsetDateTimeTypeHandler",
                "PreparedStatement.setObject(OffsetDateTime)",
                "DATE".equals(jdbcUpper) || "TIME".equals(jdbcUpper)
            );
            case ZONED_DATE_TIME -> new HandlerInference(
                DateParamGranularity.DATE_TIME,
                "ZonedDateTimeTypeHandler",
                "PreparedStatement.setObject(ZonedDateTime)",
                "DATE".equals(jdbcUpper) || "TIME".equals(jdbcUpper)
            );
            case OFFSET_TIME -> new HandlerInference(
                DateParamGranularity.TIME_ONLY,
                "OffsetTimeTypeHandler",
                "PreparedStatement.setObject(OffsetTime)",
                "DATE".equals(jdbcUpper)
            );
            case SQL_TIMESTAMP -> new HandlerInference(
                DateParamGranularity.DATE_TIME,
                "SqlTimestampTypeHandler",
                "PreparedStatement.setTimestamp()",
                "DATE".equals(jdbcUpper) || "TIME".equals(jdbcUpper)
            );
            case STRING -> new HandlerInference(
                DateParamGranularity.RAW_STRING,
                "StringTypeHandler",
                "PreparedStatement.setString()",
                false
            );
            case OTHER, UNKNOWN -> {
                if ("DATE".equals(jdbcUpper)) {
                    yield new HandlerInference(DateParamGranularity.DATE_ONLY, "jdbcType=DATE", "PreparedStatement.setDate()", false);
                }
                if ("TIME".equals(jdbcUpper)) {
                    yield new HandlerInference(DateParamGranularity.TIME_ONLY, "jdbcType=TIME", "PreparedStatement.setTime()", false);
                }
                if ("TIMESTAMP".equals(jdbcUpper) || "DATETIME".equals(jdbcUpper) || "TIMESTAMP_WITH_TIMEZONE".equals(jdbcUpper)) {
                    yield new HandlerInference(DateParamGranularity.DATE_TIME, "jdbcType=" + jdbcUpper, "PreparedStatement.setTimestamp()", false);
                }
                yield new HandlerInference(DateParamGranularity.UNKNOWN, "UnknownTypeHandler", "PreparedStatement.setObject()", false);
            }
        };
    }

    private static @NotNull List<DateParamRisk> detectRisks(@NotNull AnalysisInput input,
                                                            @NotNull JavaTemporalKind javaKind,
                                                            @Nullable String jdbcUpper,
                                                            @NotNull DateParamGranularity granularity,
                                                            @NotNull DbColumnTemporalKind columnKind,
                                                            @NotNull String canonicalDialect,
                                                            boolean ineffectiveJdbcType) {
        List<DateParamRisk> risks = new ArrayList<>();
        String colLabel = input.columnDisplayExpr() != null ? input.columnDisplayExpr()
            : (input.columnName() != null ? input.columnName() : "column");
        String colTypeDisplay = input.columnDataType() != null ? input.columnDataType() : columnKind.name();
        String javaShort = shortClassName(firstNonBlank(input.javaTypeFqn(), input.javaTypeAttr()));
        if (javaShort.isEmpty()) {
            javaShort = javaKind.name();
        }

        // 1. Ineffective jdbcType=DATE/TIME on java.time.LocalDateTime / Timestamp / Instant / OffsetDateTime / ZonedDateTime
        if (ineffectiveJdbcType && jdbcUpper != null) {
            risks.add(new DateParamRisk(
                RiskKind.INEFFECTIVE_JDBC_TYPE_ON_JAVA_TIME,
                RiskSeverity.WARNING,
                MybatisXBundle.message("dateParam.risk.ineffectiveJdbcType", javaShort, jdbcUpper),
                SuggestedFix.REMOVE_JDBC_TYPE
            ));
        }

        // 2. DATE_ONLY param against DATETIME / TIMESTAMP (or Oracle/DM DATE) column
        if (granularity == DateParamGranularity.DATE_ONLY && columnKind == DbColumnTemporalKind.DATE_TIME) {
            SuggestedFix fix = (javaKind == JavaTemporalKind.UTIL_DATE || javaKind == JavaTemporalKind.CALENDAR)
                && "DATE".equals(jdbcUpper)
                ? SuggestedFix.REMOVE_JDBC_TYPE
                : SuggestedFix.NONE;
            if (input.operator().isUpperBoundExclusiveOrInclusive()) {
                risks.add(new DateParamRisk(
                    RiskKind.DATE_ONLY_ON_DATETIME_UPPER_BOUND,
                    RiskSeverity.WARNING,
                    MybatisXBundle.message("dateParam.risk.dateOnlyUpperBound", colLabel, colTypeDisplay, input.operator().sqlSymbol()),
                    fix
                ));
            } else if (input.operator() == ComparisonOp.EQ) {
                risks.add(new DateParamRisk(
                    RiskKind.DATE_ONLY_ON_DATETIME_EQUALITY,
                    RiskSeverity.WEAK_WARNING,
                    MybatisXBundle.message("dateParam.risk.dateOnlyEquality", colLabel, colTypeDisplay),
                    fix
                ));
            }
        }

        // 3. DATE_TIME param against DATE_ONLY column (e.g. MySQL / PG / SQL Server DATE)
        if (granularity == DateParamGranularity.DATE_TIME
            && columnKind == DbColumnTemporalKind.DATE_ONLY
            && input.operator().isRangeOrEquality()) {
            SuggestedFix fix = (javaKind == JavaTemporalKind.UTIL_DATE || javaKind == JavaTemporalKind.CALENDAR)
                ? SuggestedFix.SET_JDBC_TYPE_DATE
                : SuggestedFix.NONE;
            risks.add(new DateParamRisk(
                RiskKind.DATETIME_ON_DATE_ONLY_COLUMN,
                RiskSeverity.WARNING,
                MybatisXBundle.message("dateParam.risk.dateTimeOnDateColumn", colLabel, colTypeDisplay),
                fix
            ));
        }

        // 4. Oracle / DM DATE column compared with Timestamp binding (potential INTERNAL_FUNCTION index invalidation)
        if (isOracleLikeDialect(canonicalDialect)
            && isRawOracleDateColumn(input.columnDataType())
            && granularity == DateParamGranularity.DATE_TIME
            && input.operator().isRangeOrEquality()
            && (javaKind == JavaTemporalKind.UTIL_DATE || javaKind == JavaTemporalKind.SQL_TIMESTAMP || javaKind == JavaTemporalKind.LOCAL_DATE_TIME)) {
            risks.add(new DateParamRisk(
                RiskKind.ORACLE_TIMESTAMP_ON_DATE_COLUMN,
                RiskSeverity.WEAK_WARNING,
                MybatisXBundle.message("dateParam.risk.oracleTimestampOnDate", formatDialectDisplay(canonicalDialect), colLabel),
                SuggestedFix.NONE
            ));
        }

        // 5. Temporal Java param compared against VARCHAR/CHAR string column
        if (isTemporalJavaKind(javaKind) && columnKind == DbColumnTemporalKind.STRING) {
            risks.add(new DateParamRisk(
                RiskKind.TEMPORAL_PARAM_ON_STRING_COLUMN,
                RiskSeverity.WARNING,
                MybatisXBundle.message("dateParam.risk.temporalOnStringColumn", javaShort, colLabel, colTypeDisplay),
                SuggestedFix.NONE
            ));
        }

        // 6. String Java param compared against temporal DB column
        if (javaKind == JavaTemporalKind.STRING
            && (columnKind == DbColumnTemporalKind.DATE_ONLY
                || columnKind == DbColumnTemporalKind.DATE_TIME
                || columnKind == DbColumnTemporalKind.TIME_ONLY)) {
            RiskSeverity sev = isPostgresLikeDialect(canonicalDialect) ? RiskSeverity.WARNING : RiskSeverity.WEAK_WARNING;
            String key = isPostgresLikeDialect(canonicalDialect)
                ? "dateParam.risk.stringOnTemporalPg"
                : "dateParam.risk.stringOnTemporal";
            risks.add(new DateParamRisk(
                RiskKind.STRING_PARAM_ON_TEMPORAL_COLUMN,
                sev,
                MybatisXBundle.message(key, colLabel, colTypeDisplay),
                SuggestedFix.NONE
            ));
        }

        return risks;
    }

    private static @NotNull RuntimeExample buildRuntimeExample(@NotNull AnalysisInput input,
                                                               @NotNull JavaTemporalKind javaKind,
                                                               @NotNull DateParamGranularity granularity,
                                                               @NotNull DbColumnTemporalKind columnKind,
                                                               @NotNull String canonicalDialect) {
        String colExpr = input.columnDisplayExpr() != null ? input.columnDisplayExpr() : input.variableExpr();
        String opSymbol = input.operator() == ComparisonOp.BETWEEN_START || input.operator() == ComparisonOp.BETWEEN_END
            ? "BETWEEN"
            : input.operator().sqlSymbol();

        String preparingSql = buildPreparingSnippet(colExpr, input.operator());

        String sampleInput = switch (javaKind) {
            case LOCAL_DATE, SQL_DATE -> SAMPLE_DATE;
            case LOCAL_TIME, SQL_TIME, OFFSET_TIME -> SAMPLE_TIME;
            case STRING -> columnKind == DbColumnTemporalKind.DATE_ONLY ? "\"" + SAMPLE_DATE + "\"" : "\"" + SAMPLE_DATETIME + "\"";
            default -> SAMPLE_DATETIME;
        };

        String parametersLog = switch (granularity) {
            case DATE_ONLY -> switch (javaKind) {
                case LOCAL_DATE -> SAMPLE_DATE + "(LocalDate)";
                default -> SAMPLE_DATE + "(Date)";
            };
            case TIME_ONLY -> switch (javaKind) {
                case LOCAL_TIME -> SAMPLE_TIME + "(LocalTime)";
                case OFFSET_TIME -> SAMPLE_TIME + "+08:00(OffsetTime)";
                default -> SAMPLE_TIME + "(Time)";
            };
            case DATE_TIME -> switch (javaKind) {
                case LOCAL_DATE_TIME -> SAMPLE_DATE + "T" + SAMPLE_TIME + "(LocalDateTime)";
                case INSTANT -> SAMPLE_DATE + "T" + SAMPLE_TIME + "Z(Instant)";
                case OFFSET_DATE_TIME -> SAMPLE_DATE + "T" + SAMPLE_TIME + "+08:00(OffsetDateTime)";
                case ZONED_DATE_TIME -> SAMPLE_DATE + "T" + SAMPLE_TIME + "+08:00[Asia/Shanghai](ZonedDateTime)";
                default -> SAMPLE_DATETIME + ".0(Timestamp)";
            };
            case RAW_STRING -> (columnKind == DbColumnTemporalKind.DATE_ONLY ? SAMPLE_DATE : SAMPLE_DATETIME) + "(String)";
            case CUSTOM_HANDLER -> "<" + shortClassName(input.typeHandler()) + ">";
            case UNKNOWN -> "?";
        };

        String dbLiteral = formatDialectLiteral(granularity, columnKind, canonicalDialect);
        String effectiveDbSql = buildEffectiveSnippet(colExpr, input.operator(), opSymbol, dbLiteral);

        String effectiveDbNote = null;
        if (granularity == DateParamGranularity.DATE_ONLY && columnKind == DbColumnTemporalKind.DATE_TIME) {
            effectiveDbNote = MybatisXBundle.message("dateParam.example.note.midnightPad", SAMPLE_DATE + " 00:00:00");
        } else if (granularity == DateParamGranularity.RAW_STRING) {
            effectiveDbNote = MybatisXBundle.message("dateParam.example.note.rawString");
        }

        return new RuntimeExample(sampleInput, preparingSql, parametersLog, effectiveDbSql, effectiveDbNote);
    }

    private static @NotNull String buildPreparingSnippet(@NotNull String colExpr, @NotNull ComparisonOp op) {
        return switch (op) {
            case BETWEEN_START -> colExpr + " BETWEEN ? AND ...";
            case BETWEEN_END -> colExpr + " BETWEEN ... AND ?";
            case IN -> colExpr + " IN (?)";
            case SET_ASSIGN -> "SET " + colExpr + " = ?";
            case UNKNOWN -> "?";
            default -> colExpr + " " + op.sqlSymbol() + " ?";
        };
    }

    private static @NotNull String buildEffectiveSnippet(@NotNull String colExpr,
                                                         @NotNull ComparisonOp op,
                                                         @NotNull String opSymbol,
                                                         @NotNull String literal) {
        return switch (op) {
            case BETWEEN_START -> colExpr + " BETWEEN " + literal + " AND ...";
            case BETWEEN_END -> colExpr + " BETWEEN ... AND " + literal;
            case IN -> colExpr + " IN (" + literal + ")";
            case SET_ASSIGN -> "SET " + colExpr + " = " + literal;
            case UNKNOWN -> literal;
            default -> colExpr + " " + opSymbol + " " + literal;
        };
    }

    private static @NotNull String formatDialectLiteral(@NotNull DateParamGranularity granularity,
                                                        @NotNull DbColumnTemporalKind columnKind,
                                                        @NotNull String canonicalDialect) {
        if (granularity == DateParamGranularity.DATE_ONLY) {
            if (isOracleLikeDialect(canonicalDialect) || isPostgresLikeDialect(canonicalDialect)) {
                return "DATE '" + SAMPLE_DATE + "'";
            }
            if ("sqlserver".equals(canonicalDialect)) {
                return "CAST('" + SAMPLE_DATE + "' AS DATE)";
            }
            return "'" + SAMPLE_DATE + "'";
        }
        if (granularity == DateParamGranularity.TIME_ONLY) {
            if (isPostgresLikeDialect(canonicalDialect)) {
                return "TIME '" + SAMPLE_TIME + "'";
            }
            return "'" + SAMPLE_TIME + "'";
        }
        if (granularity == DateParamGranularity.DATE_TIME) {
            if (isOracleLikeDialect(canonicalDialect) || isPostgresLikeDialect(canonicalDialect)) {
                return "TIMESTAMP '" + SAMPLE_DATETIME + "'";
            }
            if ("sqlserver".equals(canonicalDialect)) {
                return "CAST('" + SAMPLE_DATETIME + "' AS DATETIME2)";
            }
            return "'" + SAMPLE_DATETIME + "'";
        }
        if (granularity == DateParamGranularity.RAW_STRING) {
            return columnKind == DbColumnTemporalKind.DATE_ONLY
                ? "'" + SAMPLE_DATE + "'"
                : "'" + SAMPLE_DATETIME + "'";
        }
        return "?";
    }

    public static @NotNull JavaTemporalKind classifyJavaType(@Nullable String fqn) {
        if (fqn == null || fqn.isBlank()) {
            return JavaTemporalKind.UNKNOWN;
        }
        String clean = fqn.trim();
        int genericIdx = clean.indexOf('<');
        if (genericIdx >= 0) {
            clean = clean.substring(0, genericIdx).trim();
        }
        String lower = clean.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "java.util.date", "date" -> JavaTemporalKind.UTIL_DATE;
            case "java.util.calendar", "java.util.gregoriancalendar", "calendar" -> JavaTemporalKind.CALENDAR;
            case "java.sql.date" -> JavaTemporalKind.SQL_DATE;
            case "java.sql.time" -> JavaTemporalKind.SQL_TIME;
            case "java.sql.timestamp", "timestamp" -> JavaTemporalKind.SQL_TIMESTAMP;
            case "java.time.localdate", "localdate", "org.joda.time.localdate" -> JavaTemporalKind.LOCAL_DATE;
            case "java.time.localtime", "localtime", "org.joda.time.localtime" -> JavaTemporalKind.LOCAL_TIME;
            case "java.time.localdatetime", "localdatetime", "org.joda.time.localdatetime", "org.joda.time.datetime" ->
                JavaTemporalKind.LOCAL_DATE_TIME;
            case "java.time.instant", "instant" -> JavaTemporalKind.INSTANT;
            case "java.time.offsetdatetime", "offsetdatetime" -> JavaTemporalKind.OFFSET_DATE_TIME;
            case "java.time.zoneddatetime", "zoneddatetime" -> JavaTemporalKind.ZONED_DATE_TIME;
            case "java.time.offsettime", "offsettime" -> JavaTemporalKind.OFFSET_TIME;
            case "java.lang.string", "string" -> JavaTemporalKind.STRING;
            default -> {
                if (lower.equals("java.lang.object") || lower.equals("object")) {
                    yield JavaTemporalKind.UNKNOWN;
                }
                yield JavaTemporalKind.OTHER;
            }
        };
    }

    public static boolean isTemporalJavaKind(@NotNull JavaTemporalKind kind) {
        return switch (kind) {
            case UTIL_DATE, CALENDAR, SQL_DATE, SQL_TIME, SQL_TIMESTAMP,
                 LOCAL_DATE, LOCAL_TIME, LOCAL_DATE_TIME, INSTANT,
                 OFFSET_DATE_TIME, ZONED_DATE_TIME, OFFSET_TIME -> true;
            default -> false;
        };
    }

    public static @NotNull DbColumnTemporalKind classifyDbColumn(@Nullable String rawColumnType,
                                                                 @NotNull String canonicalDialect) {
        if (rawColumnType == null || rawColumnType.isBlank()) {
            return DbColumnTemporalKind.UNKNOWN;
        }
        String base = rawColumnType.trim().toUpperCase(Locale.ROOT);
        int paren = base.indexOf('(');
        if (paren >= 0) {
            base = base.substring(0, paren).trim();
        }
        // Strip modifiers like UNSIGNED
        int space = base.indexOf(' ');
        String firstWord = space >= 0 ? base.substring(0, space) : base;

        if ("DATETIME".equals(firstWord) || "DATETIME2".equals(firstWord) || "SMALLDATETIME".equals(firstWord)
            || "DATETIMEOFFSET".equals(firstWord) || "DATETIME64".equals(firstWord)
            || firstWord.startsWith("TIMESTAMP")) {
            return DbColumnTemporalKind.DATE_TIME;
        }
        if ("DATE".equals(firstWord) || "DATE32".equals(firstWord)) {
            // Oracle and DM (达梦) DATE columns store year-month-day + hour-minute-second!
            if (isOracleLikeDialect(canonicalDialect)) {
                return DbColumnTemporalKind.DATE_TIME;
            }
            return DbColumnTemporalKind.DATE_ONLY;
        }
        if ("TIME".equals(firstWord) || "TIMETZ".equals(firstWord)) {
            return DbColumnTemporalKind.TIME_ONLY;
        }
        if (firstWord.contains("CHAR") || firstWord.contains("TEXT") || "CLOB".equals(firstWord)
            || "NCLOB".equals(firstWord) || "STRING".equals(firstWord)) {
            return DbColumnTemporalKind.STRING;
        }
        return DbColumnTemporalKind.OTHER;
    }

    private static boolean isRawOracleDateColumn(@Nullable String rawColumnType) {
        if (rawColumnType == null || rawColumnType.isBlank()) {
            return false;
        }
        String base = rawColumnType.trim().toUpperCase(Locale.ROOT);
        int paren = base.indexOf('(');
        if (paren >= 0) {
            base = base.substring(0, paren).trim();
        }
        return "DATE".equals(base);
    }

    public static @NotNull String normalizeDialect(@Nullable String rawDialect) {
        if (rawDialect == null || rawDialect.isBlank()) {
            return "ansi";
        }
        String lower = rawDialect.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("mysql") || lower.contains("mariadb") || lower.contains("tidb") || lower.contains("doris") || lower.contains("starrocks")) {
            return "mysql";
        }
        if (lower.contains("oracle")) {
            return "oracle";
        }
        if (lower.equals("dm") || lower.contains("dameng")) {
            return "dm";
        }
        if (lower.contains("postgres") || lower.equals("pg") || lower.contains("kingbase") || lower.contains("opengauss") || lower.contains("gauss")) {
            return "postgresql";
        }
        if (lower.contains("sqlserver") || lower.contains("mssql")) {
            return "sqlserver";
        }
        if (lower.contains("oceanbase")) {
            return "oceanbase";
        }
        if (lower.contains("sqlite")) {
            return "sqlite";
        }
        if (lower.contains("db2")) {
            return "db2";
        }
        if (lower.contains("h2")) {
            return "h2";
        }
        if (lower.contains("clickhouse")) {
            return "clickhouse";
        }
        return lower;
    }

    private static boolean isOracleLikeDialect(@NotNull String canonicalDialect) {
        return "oracle".equals(canonicalDialect) || "dm".equals(canonicalDialect);
    }

    private static boolean isPostgresLikeDialect(@NotNull String canonicalDialect) {
        return "postgresql".equals(canonicalDialect);
    }

    private static @NotNull String formatDialectDisplay(@NotNull String canonicalDialect) {
        return switch (canonicalDialect) {
            case "mysql" -> "MySQL";
            case "oracle" -> "Oracle";
            case "dm" -> "DM (达梦)";
            case "postgresql" -> "PostgreSQL";
            case "sqlserver" -> "SQL Server";
            case "oceanbase" -> "OceanBase";
            case "sqlite" -> "SQLite";
            case "db2" -> "DB2";
            case "h2" -> "H2";
            case "clickhouse" -> "ClickHouse";
            case "ansi" -> "ANSI SQL";
            default -> canonicalDialect.toUpperCase(Locale.ROOT);
        };
    }

    private static @Nullable String firstNonBlank(@Nullable String a, @Nullable String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        if (b != null && !b.isBlank()) {
            return b.trim();
        }
        return null;
    }

    private static @Nullable String normalizeTrim(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static @Nullable String normalizeUpper(@Nullable String s) {
        String t = normalizeTrim(s);
        return t == null ? null : t.toUpperCase(Locale.ROOT);
    }

    public static @NotNull String shortClassName(@Nullable String fqn) {
        if (fqn == null || fqn.isBlank()) {
            return "";
        }
        String trimmed = fqn.trim();
        int dot = trimmed.lastIndexOf('.');
        return dot >= 0 && dot + 1 < trimmed.length() ? trimmed.substring(dot + 1) : trimmed;
    }
}
