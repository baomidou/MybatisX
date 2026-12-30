package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteConfig.EffectiveLogicDelete;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.Combinator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.CompareOp;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ConditionNode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.DynamicGuard;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OperationKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OrderByItem;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.PaginationSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.UpdateAssignment;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ValueExpr;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure, PSI-free renderer that translates {@link WrapperSqlIr} into MyBatis dynamic XML
 * ({@code <where>}, {@code <set>}, {@code <if>}, {@code <trim>}, {@code <foreach>}) for a given
 * {@link LogicDeleteMode}, feeding directly into {@link SqlStatementSource} and the existing
 * interactive SQL preview/execution pipeline.
 */
public final class WrapperSqlRenderer {

    private static final Pattern APPLY_PLACEHOLDER = Pattern.compile("\\{(\\d+)}");

    public record RenderedStatement(
        @NotNull String tagName,
        @NotNull String rawXmlBody,
        @NotNull List<String> warnings
    ) {
    }

    private WrapperSqlRenderer() {
    }

    public static @NotNull SqlStatementSource toStatementSource(@NotNull WrapperSqlIr ir,
                                                                @NotNull LogicDeleteMode initialMode) {
        return toStatementSource(ir, initialMode, SqlStatementSource.SourceKind.DEFAULT_WRAPPER);
    }

    public static @NotNull SqlStatementSource toStatementSource(@NotNull WrapperSqlIr ir,
                                                                @NotNull LogicDeleteMode initialMode,
                                                                @NotNull SqlStatementSource.SourceKind sourceKind) {
        RenderedStatement initial = render(ir, initialMode);
        return new SqlStatementSource(
            ir.statementKey(),
            ir.namespace(),
            ir.methodName(),
            initial.tagName(),
            initial.rawXmlBody(),
            Map.of(),
            ir.javaTypeHints(),
            ir.collectionElementHints(),
            ir.javaTypeDisplayNames(),
            ir.filePath(),
            sourceKind,
            initial.warnings(),
            initialMode,
            mode -> {
                RenderedStatement next = render(ir, mode);
                return new SqlStatementSource.RenderedVariant(next.tagName(), next.rawXmlBody(), next.warnings());
            }
        );
    }

    public static @NotNull RenderedStatement render(@NotNull WrapperSqlIr ir,
                                                    @NotNull LogicDeleteMode mode) {
        EffectiveLogicDelete logicDelete = ir.logicDeleteConfig().resolve(mode);
        List<String> effectiveWarnings = new ArrayList<>(ir.warnings());

        StringBuilder sb = new StringBuilder();
        String tagName = "select";
        OperationKind op = ir.operation();

        switch (op) {
            case INSERT -> {
                tagName = "insert";
                appendInsertStatement(sb, ir, effectiveWarnings);
            }
            case DELETE -> {
                if (logicDelete.enabled()) {
                    tagName = "update";
                    sb.append("UPDATE ").append(ir.tableName())
                        .append("\nSET ").append(logicDelete.buildDeletedAssignment());
                    appendWhereClause(sb, ir.whereConditions(), logicDelete);
                    if (logicDelete.usingFallback()) {
                        effectiveWarnings.add("Logic delete forced using fallback: "
                            + logicDelete.buildDeletedAssignment() + " / " + logicDelete.buildNotDeletedCondition());
                    }
                } else {
                    tagName = "delete";
                    sb.append("DELETE FROM ").append(ir.tableName());
                    appendWhereClause(sb, ir.whereConditions(), null);
                }
            }
            case UPDATE -> {
                tagName = "update";
                sb.append("UPDATE ").append(ir.tableName());
                appendSetClause(sb, ir.updateAssignments(), effectiveWarnings);
                appendWhereClause(sb, ir.whereConditions(), logicDelete.enabled() ? logicDelete : null);
            }
            case SELECT_COUNT -> {
                tagName = "select";
                sb.append("SELECT COUNT(*) FROM ").append(ir.tableName());
                appendWhereClause(sb, ir.whereConditions(), logicDelete.enabled() ? logicDelete : null);
                appendGroupByAndHaving(sb, ir);
            }
            case SELECT_EXISTS -> {
                tagName = "select";
                sb.append("SELECT 1 FROM ").append(ir.tableName());
                appendWhereClause(sb, ir.whereConditions(), logicDelete.enabled() ? logicDelete : null);
                sb.append("\nLIMIT 1");
            }
            case SELECT_LIST, SELECT_ONE, SELECT_FIRST_ONE, SELECT_PAGE -> {
                tagName = "select";
                sb.append("SELECT ");
                if (ir.distinct()) {
                    sb.append("DISTINCT ");
                }
                List<String> cols = !ir.explicitSelectColumns().isEmpty()
                    ? ir.explicitSelectColumns()
                    : ir.allEntityColumns();
                if (cols.isEmpty()) {
                    sb.append("*");
                } else {
                    sb.append(String.join(", ", cols));
                }
                sb.append("\nFROM ").append(ir.tableName());
                appendWhereClause(sb, ir.whereConditions(), logicDelete.enabled() ? logicDelete : null);
                appendGroupByAndHaving(sb, ir);
                appendOrderBy(sb, ir.orderByItems());
                if (ir.pagination() != null) {
                    appendPagination(sb, ir.pagination());
                } else if (ir.limit() != null && ir.limit() > 0) {
                    sb.append("\nLIMIT ").append(ir.limit());
                } else if (op == OperationKind.SELECT_FIRST_ONE && (ir.rawLastSql() == null || ir.rawLastSql().isBlank())) {
                    sb.append("\nLIMIT 1");
                }
                if (ir.rawLastSql() != null && !ir.rawLastSql().isBlank()) {
                    sb.append('\n').append(escapeXmlText(ir.rawLastSql().trim()));
                }
            }
        }

        return new RenderedStatement(tagName, sb.toString(), List.copyOf(effectiveWarnings));
    }

    private static void appendInsertStatement(@NotNull StringBuilder sb,
                                              @NotNull WrapperSqlIr ir,
                                              @NotNull List<String> warnings) {
        List<UpdateAssignment> inserts = ir.insertAssignments();
        if (inserts.isEmpty()) {
            warnings.add("No entity columns detected for INSERT; please fill columns and values before executing.");
            sb.append("INSERT INTO ").append(ir.tableName()).append(" (/* TODO: columns */)\nVALUES (/* TODO: values */)");
            return;
        }
        boolean anyGuarded = inserts.stream().anyMatch(item -> !(item.guard() instanceof DynamicGuard.Always));
        if (!anyGuarded) {
            List<String> cols = new ArrayList<>(inserts.size());
            List<String> vals = new ArrayList<>(inserts.size());
            for (UpdateAssignment item : inserts) {
                if (item.value() == null) {
                    continue;
                }
                cols.add(item.column());
                vals.add(renderValueExpr(item.value()));
            }
            sb.append("INSERT INTO ").append(ir.tableName())
                .append(" (").append(String.join(", ", cols)).append(")\nVALUES (")
                .append(String.join(", ", vals)).append(")");
            return;
        }
        sb.append("INSERT INTO ").append(ir.tableName());
        sb.append("\n<trim prefix=\"(\" suffix=\")\" suffixOverrides=\",\">");
        for (UpdateAssignment item : inserts) {
            if (item.value() == null) {
                continue;
            }
            sb.append('\n');
            appendWithGuard(sb, item.guard(), item.column() + ",", "    ");
        }
        sb.append("\n</trim>");
        sb.append("\n<trim prefix=\"VALUES (\" suffix=\")\" suffixOverrides=\",\">");
        for (UpdateAssignment item : inserts) {
            if (item.value() == null) {
                continue;
            }
            sb.append('\n');
            appendWithGuard(sb, item.guard(), renderValueExpr(item.value()) + ",", "    ");
        }
        sb.append("\n</trim>");
    }

    private static void appendPagination(@NotNull StringBuilder sb, @NotNull PaginationSpec pagination) {
        sb.append("\nLIMIT ").append(renderValueExpr(pagination.limit()));
        ValueExpr offset = pagination.offset();
        if (offset != null) {
            if (offset instanceof ValueExpr.Literal lit && "0".equals(lit.sqlLiteral().trim())) {
                return;
            }
            sb.append(" OFFSET ").append(renderValueExpr(offset));
        }
    }

    private static void appendSetClause(@NotNull StringBuilder sb,
                                        @NotNull List<UpdateAssignment> assignments,
                                        @NotNull List<String> warnings) {
        if (assignments.isEmpty()) {
            warnings.add("No explicit SET assignments detected in update call; please fill SET columns before executing.");
            sb.append("\nSET /* TODO: columns */");
            return;
        }
        sb.append("\n<set>");
        for (UpdateAssignment assign : assignments) {
            String body;
            if (assign.rawSql() != null && !assign.rawSql().isBlank()) {
                body = escapeXmlText(assign.rawSql().trim()) + ",";
            } else if (assign.value() != null) {
                body = assign.column() + " = " + renderValueExpr(assign.value()) + ",";
            } else {
                continue;
            }
            sb.append('\n');
            appendWithGuard(sb, assign.guard(), body, "    ");
        }
        sb.append("\n</set>");
    }

    private static void appendWhereClause(@NotNull StringBuilder sb,
                                          @NotNull List<ConditionNode> conditions,
                                          @Nullable EffectiveLogicDelete logicDelete) {
        boolean includeLogicDelete = logicDelete != null
            && logicDelete.enabled()
            && !containsExplicitColumnCondition(conditions, logicDelete.column());
        if (conditions.isEmpty() && !includeLogicDelete) {
            return;
        }
        sb.append("\n<where>");
        if (includeLogicDelete) {
            sb.append("\n    AND ").append(escapeXmlText(logicDelete.buildNotDeletedCondition()));
        }
        for (ConditionNode node : conditions) {
            renderConditionNode(sb, node, Combinator.AND, "    ");
        }
        sb.append("\n</where>");
    }

    private static void appendGroupByAndHaving(@NotNull StringBuilder sb, @NotNull WrapperSqlIr ir) {
        if (!ir.groupByColumns().isEmpty()) {
            sb.append("\nGROUP BY ").append(String.join(", ", ir.groupByColumns()));
        }
        if (ir.havingSql() != null && !ir.havingSql().isBlank()) {
            sb.append("\nHAVING ").append(escapeXmlText(ir.havingSql().trim()));
        }
    }

    private static void appendOrderBy(@NotNull StringBuilder sb, @NotNull List<OrderByItem> items) {
        if (items.isEmpty()) {
            return;
        }
        boolean anyGuarded = items.stream().anyMatch(item -> !(item.guard() instanceof DynamicGuard.Always));
        if (!anyGuarded) {
            sb.append("\nORDER BY ");
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                OrderByItem item = items.get(i);
                sb.append(item.column()).append(item.ascending() ? " ASC" : " DESC");
            }
            return;
        }
        sb.append("\n<trim prefix=\"ORDER BY \" suffixOverrides=\",\">");
        for (OrderByItem item : items) {
            String body = item.column() + (item.ascending() ? " ASC," : " DESC,");
            sb.append('\n');
            appendWithGuard(sb, item.guard(), body, "    ");
        }
        sb.append("\n</trim>");
    }

    private static void renderConditionNode(@NotNull StringBuilder sb,
                                            @NotNull ConditionNode node,
                                            @NotNull Combinator combinator,
                                            @NotNull String indent) {
        String prefix = combinator == Combinator.OR ? "OR " : "AND ";
        if (node instanceof ConditionNode.Comparison cmp) {
            String expr = renderComparison(cmp);
            sb.append('\n');
            appendWithGuard(sb, cmp.guard(), prefix + expr, indent);
            return;
        }
        if (node instanceof ConditionNode.In inNode) {
            String expr = renderIn(inNode);
            sb.append('\n');
            appendWithGuard(sb, inNode.guard(), prefix + expr, indent);
            return;
        }
        if (node instanceof ConditionNode.Between between) {
            renderBetween(sb, between, prefix, indent);
            return;
        }
        if (node instanceof ConditionNode.NullCheck nullCheck) {
            String expr = nullCheck.column() + (nullCheck.isNull() ? " IS NULL" : " IS NOT NULL");
            sb.append('\n');
            appendWithGuard(sb, nullCheck.guard(), prefix + expr, indent);
            return;
        }
        if (node instanceof ConditionNode.RawSql rawSql) {
            String expr = renderRawSql(rawSql);
            sb.append('\n');
            appendWithGuard(sb, rawSql.guard(), prefix + expr, indent);
            return;
        }
        if (node instanceof ConditionNode.LogicalGroup group) {
            if (group.children().isEmpty()) {
                return;
            }
            StringBuilder inner = new StringBuilder();
            inner.append("<trim prefix=\"").append(prefix).append("(\" suffix=\")\" prefixOverrides=\"AND |OR \">");
            for (ConditionNode child : group.children()) {
                renderConditionNode(inner, child, group.combinator(), indent + "    ");
            }
            inner.append('\n').append(indent).append("</trim>");
            sb.append('\n');
            appendWithGuard(sb, group.guard(), inner.toString(), indent);
        }
    }

    private static @NotNull String renderComparison(@NotNull ConditionNode.Comparison cmp) {
        CompareOp op = cmp.operator();
        ValueExpr val = cmp.value();
        if (op == CompareOp.LIKE || op == CompareOp.NOT_LIKE || op == CompareOp.LIKE_LEFT || op == CompareOp.LIKE_RIGHT) {
            String keyword = op == CompareOp.NOT_LIKE ? "NOT LIKE" : "LIKE";
            if (val instanceof ValueExpr.Literal lit && isSingleQuotedString(lit.sqlLiteral())) {
                String inner = lit.sqlLiteral().substring(1, lit.sqlLiteral().length() - 1);
                String pattern = switch (op) {
                    case LIKE, NOT_LIKE -> "%" + inner + "%";
                    case LIKE_LEFT -> "%" + inner;
                    case LIKE_RIGHT -> inner + "%";
                    default -> inner;
                };
                return cmp.column() + " " + keyword + " '" + pattern + "'";
            }
            String renderedVal = renderValueExpr(val);
            String concatExpr = switch (op) {
                case LIKE, NOT_LIKE -> "CONCAT('%', " + renderedVal + ", '%')";
                case LIKE_LEFT -> "CONCAT('%', " + renderedVal + ")";
                case LIKE_RIGHT -> "CONCAT(" + renderedVal + ", '%')";
                default -> renderedVal;
            };
            return cmp.column() + " " + keyword + " " + concatExpr;
        }
        return cmp.column() + " " + escapeXmlText(op.getSqlOp()) + " " + renderValueExpr(val);
    }

    private static @NotNull String renderIn(@NotNull ConditionNode.In inNode) {
        String keyword = inNode.negated() ? "NOT IN" : "IN";
        ValueExpr val = inNode.value();
        if (val instanceof ValueExpr.LiteralList litList) {
            if (litList.sqlLiterals().isEmpty()) {
                return inNode.negated() ? "1 = 1" : "1 = 0";
            }
            return inNode.column() + " " + keyword + " (" + String.join(", ", litList.sqlLiterals()) + ")";
        }
        if (val instanceof ValueExpr.Variable var) {
            return inNode.column() + " " + keyword
                + " <foreach collection=\"" + escapeXmlAttr(var.name())
                + "\" item=\"item\" open=\"(\" separator=\", \" close=\")\">#{item}</foreach>";
        }
        return inNode.column() + " " + keyword + " (" + renderValueExpr(val) + ")";
    }

    private static void renderBetween(@NotNull StringBuilder sb,
                                      @NotNull ConditionNode.Between between,
                                      @NotNull String prefix,
                                      @NotNull String indent) {
        String keyword = between.negated() ? "NOT BETWEEN" : "BETWEEN";
        if (!between.partialIfPresent()) {
            String expr = between.column() + " " + keyword + " "
                + renderValueExpr(between.start()) + " AND " + renderValueExpr(between.end());
            sb.append('\n');
            appendWithGuard(sb, between.guard(), prefix + expr, indent);
            return;
        }
        // Dynamic betweenIfPresent semantics:
        // - both non-null -> BETWEEN start AND end
        // - only start non-null -> >= start
        // - only end non-null -> <= end
        boolean startIsVar = between.start() instanceof ValueExpr.Variable;
        boolean endIsVar = between.end() instanceof ValueExpr.Variable;
        if (startIsVar && endIsVar) {
            String sName = ((ValueExpr.Variable) between.start()).name();
            String eName = ((ValueExpr.Variable) between.end()).name();
            String bothTest = sName + " != null and " + eName + " != null";
            String startOnlyTest = sName + " != null and " + eName + " == null";
            String endOnlyTest = sName + " == null and " + eName + " != null";

            DynamicGuard bothGuard = DynamicGuard.And.combine(between.guard(), new DynamicGuard.CustomOgnl(bothTest));
            sb.append('\n');
            appendWithGuard(
                sb,
                bothGuard,
                prefix + between.column() + " " + keyword + " "
                    + renderValueExpr(between.start()) + " AND " + renderValueExpr(between.end()),
                indent
            );
            if (!between.negated()) {
                DynamicGuard startOnlyGuard = DynamicGuard.And.combine(between.guard(), new DynamicGuard.CustomOgnl(startOnlyTest));
                sb.append('\n');
                appendWithGuard(
                    sb,
                    startOnlyGuard,
                    prefix + between.column() + " &gt;= " + renderValueExpr(between.start()),
                    indent
                );
                DynamicGuard endOnlyGuard = DynamicGuard.And.combine(between.guard(), new DynamicGuard.CustomOgnl(endOnlyTest));
                sb.append('\n');
                appendWithGuard(
                    sb,
                    endOnlyGuard,
                    prefix + between.column() + " &lt;= " + renderValueExpr(between.end()),
                    indent
                );
            }
            return;
        }
        // Fallback when one side is a literal
        DynamicGuard combined = between.guard();
        if (startIsVar) {
            combined = DynamicGuard.And.combine(combined, new DynamicGuard.NotNull(((ValueExpr.Variable) between.start()).name()));
        }
        if (endIsVar) {
            combined = DynamicGuard.And.combine(combined, new DynamicGuard.NotNull(((ValueExpr.Variable) between.end()).name()));
        }
        String expr = between.column() + " " + keyword + " "
            + renderValueExpr(between.start()) + " AND " + renderValueExpr(between.end());
        sb.append('\n');
        appendWithGuard(sb, combined, prefix + expr, indent);
    }

    private static @NotNull String renderRawSql(@NotNull ConditionNode.RawSql rawSql) {
        String template = rawSql.sqlTemplate();
        List<ValueExpr> params = rawSql.params();
        if (params.isEmpty()) {
            return escapeXmlText(template);
        }
        Matcher m = APPLY_PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find()) {
            out.append(escapeXmlText(template.substring(last, m.start())));
            int idx = Integer.parseInt(m.group(1));
            if (idx >= 0 && idx < params.size()) {
                out.append(renderValueExpr(params.get(idx)));
            } else {
                out.append(escapeXmlText(m.group(0)));
            }
            last = m.end();
        }
        out.append(escapeXmlText(template.substring(last)));
        return out.toString();
    }

    private static @NotNull String renderValueExpr(@NotNull ValueExpr value) {
        if (value instanceof ValueExpr.Literal lit) {
            return escapeXmlText(lit.sqlLiteral());
        }
        if (value instanceof ValueExpr.LiteralList litList) {
            return "(" + String.join(", ", litList.sqlLiterals()) + ")";
        }
        ValueExpr.Variable var = (ValueExpr.Variable) value;
        return "#{" + var.name() + "}";
    }

    private static void appendWithGuard(@NotNull StringBuilder sb,
                                        @NotNull DynamicGuard guard,
                                        @NotNull String content,
                                        @NotNull String indent) {
        String ognl = renderGuardOgnl(guard);
        if (ognl == null || ognl.isBlank()) {
            sb.append(indent).append(content);
            return;
        }
        sb.append(indent).append("<if test=\"").append(escapeXmlAttr(ognl)).append("\">\n");
        sb.append(indent).append("    ").append(content).append('\n');
        sb.append(indent).append("</if>");
    }

    public static @Nullable String renderGuardOgnl(@NotNull DynamicGuard guard) {
        if (guard instanceof DynamicGuard.Always) {
            return null;
        }
        if (guard instanceof DynamicGuard.NotNull nn) {
            return nn.varName() + " != null";
        }
        if (guard instanceof DynamicGuard.NotBlank nb) {
            return nb.varName() + " != null and " + nb.varName() + " != ''";
        }
        if (guard instanceof DynamicGuard.NotEmptyCollection nec) {
            return nec.varName() + " != null and " + nec.varName() + ".size() > 0";
        }
        if (guard instanceof DynamicGuard.CustomOgnl custom) {
            return custom.ognlExpression();
        }
        if (guard instanceof DynamicGuard.And and) {
            List<String> parts = new ArrayList<>();
            for (DynamicGuard child : and.guards()) {
                String rendered = renderGuardOgnl(child);
                if (rendered != null && !rendered.isBlank() && !parts.contains(rendered)) {
                    parts.add(rendered);
                }
            }
            return parts.isEmpty() ? null : String.join(" and ", parts);
        }
        return null;
    }

    private static boolean containsExplicitColumnCondition(@NotNull List<ConditionNode> nodes,
                                                           @NotNull String targetColumn) {
        String normTarget = stripQuotes(targetColumn).toLowerCase(Locale.ROOT);
        for (ConditionNode node : nodes) {
            if (node instanceof ConditionNode.Comparison cmp
                && stripQuotes(cmp.column()).toLowerCase(Locale.ROOT).equals(normTarget)) {
                return true;
            }
            if (node instanceof ConditionNode.NullCheck nc
                && stripQuotes(nc.column()).toLowerCase(Locale.ROOT).equals(normTarget)) {
                return true;
            }
        }
        return false;
    }

    private static @NotNull String stripQuotes(@NotNull String col) {
        String trimmed = col.trim();
        if (trimmed.length() >= 2 && ((trimmed.startsWith("`") && trimmed.endsWith("`"))
            || (trimmed.startsWith("\"") && trimmed.endsWith("\"")))) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static boolean isSingleQuotedString(@NotNull String literal) {
        return literal.length() >= 2 && literal.startsWith("'") && literal.endsWith("'");
    }

    public static @NotNull String escapeXmlText(@NotNull String text) {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }

    private static @NotNull String escapeXmlAttr(@NotNull String text) {
        return text.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }
}
