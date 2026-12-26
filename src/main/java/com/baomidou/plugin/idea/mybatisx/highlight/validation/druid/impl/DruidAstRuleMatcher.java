package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl;

import com.alibaba.druid.sql.ast.SQLObject;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOpExpr;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOperator;
import com.alibaba.druid.sql.ast.expr.SQLUnaryExpr;
import com.alibaba.druid.sql.ast.expr.SQLUnaryOperator;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet.AstRule;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/**
 * Evaluates declarative {@link SqlValidationRuleSet.AstRule} entries against Druid AST nodes.
 * Placed inside {@code ...druid.impl} so it always binds to the same Druid AST classes as
 * {@link DruidSchemaValidatorImpl} (including inside an isolated external Druid classloader).
 */
final class DruidAstRuleMatcher {

    private DruidAstRuleMatcher() {
    }

    static boolean shouldSkipAstClass(@NotNull SqlValidationRuleSet rules, @NotNull SQLObject node) {
        List<AstRule> astRules = rules.getAstRules();
        if (astRules.isEmpty()) {
            return false;
        }
        String simpleNameLower = node.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        for (AstRule rule : astRules) {
            if ("astclass".equals(rule.node())
                && "skipnode".equals(rule.action())
                && SqlValidationRuleSet.matchesPatternOrExact(rule.name(), simpleNameLower)) {
                return true;
            }
        }
        return false;
    }

    static boolean matchesBinaryAction(@NotNull SqlValidationRuleSet rules,
                                       @NotNull SQLBinaryOpExpr expr,
                                       @NotNull String actionLower) {
        List<AstRule> astRules = rules.getAstRules();
        if (astRules.isEmpty()) {
            return false;
        }
        SQLBinaryOperator op = expr.getOperator();
        String opEnumLower = op == null ? "" : op.name().toLowerCase(Locale.ROOT);
        String opTextLower = (op == null || op.name == null) ? "" : op.name.toLowerCase(Locale.ROOT);
        for (AstRule rule : astRules) {
            if (!"binaryop".equals(rule.node()) || !actionLower.equals(rule.action())) {
                continue;
            }
            String target = rule.operator();
            if (target.isEmpty() || "*".equals(target) || target.equals(opEnumLower) || target.equals(opTextLower)) {
                return true;
            }
        }
        return false;
    }

    static boolean shouldSkipUnaryNode(@NotNull SqlValidationRuleSet rules, @NotNull SQLUnaryExpr expr) {
        List<AstRule> astRules = rules.getAstRules();
        if (astRules.isEmpty()) {
            return false;
        }
        SQLUnaryOperator op = expr.getOperator();
        String opEnumLower = op == null ? "" : op.name().toLowerCase(Locale.ROOT);
        String opTextLower = (op == null || op.name == null) ? "" : op.name.toLowerCase(Locale.ROOT);
        for (AstRule rule : astRules) {
            if (!"unaryop".equals(rule.node()) || !"skipnode".equals(rule.action())) {
                continue;
            }
            String target = rule.operator();
            if (target.isEmpty() || "*".equals(target) || target.equals(opEnumLower) || target.equals(opTextLower)) {
                return true;
            }
        }
        return false;
    }
}
