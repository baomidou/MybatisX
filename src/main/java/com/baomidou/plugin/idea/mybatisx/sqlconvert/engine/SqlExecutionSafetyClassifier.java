package com.baomidou.plugin.idea.mybatisx.sqlconvert.engine;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Classifies SQL statements for execution safety checks (read-only vs mutating DML/DDL,
 * and dangerous UPDATE/DELETE statements missing a WHERE clause).
 */
public final class SqlExecutionSafetyClassifier {

    public enum RiskLevel {
        READ_ONLY,
        MUTATING,
        DANGEROUS_UNFILTERED_WRITE
    }

    private static final Set<String> READ_ONLY_KEYWORDS = Set.of(
        "SELECT", "SHOW", "DESCRIBE", "DESC", "EXPLAIN", "VALUES", "PRAGMA"
    );

    private static final Set<String> WRITE_KEYWORDS = Set.of(
        "INSERT", "UPDATE", "DELETE", "MERGE", "REPLACE",
        "DROP", "TRUNCATE", "ALTER", "CREATE", "GRANT", "REVOKE", "CALL", "EXEC"
    );

    private static final Pattern WHERE_WORD_PATTERN = Pattern.compile("(?i)\\bWHERE\\b");

    private SqlExecutionSafetyClassifier() {
    }

    public static @NotNull RiskLevel classify(@Nullable String sql) {
        if (sql == null || sql.isBlank()) {
            return RiskLevel.READ_ONLY;
        }
        String stripped = stripCommentsAndStrings(sql).trim();
        String firstWord = firstKeyword(stripped);
        if (firstWord.isEmpty()) {
            return RiskLevel.READ_ONLY;
        }
        if ("WITH".equals(firstWord)) {
            // CTE: check whether the main statement after CTE is INSERT/UPDATE/DELETE/MERGE
            String upper = stripped.toUpperCase(Locale.ROOT);
            if (containsMainDmlKeyword(upper)) {
                return RiskLevel.MUTATING;
            }
            return RiskLevel.READ_ONLY;
        }
        if (READ_ONLY_KEYWORDS.contains(firstWord)) {
            return RiskLevel.READ_ONLY;
        }
        if ("DELETE".equals(firstWord) || "UPDATE".equals(firstWord)) {
            if (!WHERE_WORD_PATTERN.matcher(stripped).find()) {
                return RiskLevel.DANGEROUS_UNFILTERED_WRITE;
            }
            return RiskLevel.MUTATING;
        }
        if ("DROP".equals(firstWord) || "TRUNCATE".equals(firstWord)) {
            return RiskLevel.DANGEROUS_UNFILTERED_WRITE;
        }
        if (WRITE_KEYWORDS.contains(firstWord)) {
            return RiskLevel.MUTATING;
        }
        return RiskLevel.MUTATING;
    }

    private static boolean containsMainDmlKeyword(@NotNull String upperStripped) {
        int depth = 0;
        int len = upperStripped.length();
        int i = 0;
        while (i < len) {
            char c = upperStripped.charAt(i);
            if (c == '(') {
                depth++;
                i++;
                continue;
            }
            if (c == ')') {
                depth = Math.max(0, depth - 1);
                i++;
                continue;
            }
            if (depth == 0 && Character.isLetter(c)) {
                int start = i;
                while (i < len && (Character.isLetterOrDigit(upperStripped.charAt(i)) || upperStripped.charAt(i) == '_')) {
                    i++;
                }
                String word = upperStripped.substring(start, i);
                if (WRITE_KEYWORDS.contains(word)) {
                    return true;
                }
                continue;
            }
            i++;
        }
        return false;
    }

    private static @NotNull String firstKeyword(@NotNull String text) {
        int i = 0;
        int len = text.length();
        while (i < len && (Character.isWhitespace(text.charAt(i)) || text.charAt(i) == '(')) {
            i++;
        }
        int start = i;
        while (i < len && (Character.isLetter(text.charAt(i)) || text.charAt(i) == '_')) {
            i++;
        }
        return text.substring(start, i).toUpperCase(Locale.ROOT);
    }

    private static @NotNull String stripCommentsAndStrings(@NotNull String sql) {
        StringBuilder sb = new StringBuilder(sql.length());
        int len = sql.length();
        int i = 0;
        while (i < len) {
            char c = sql.charAt(i);
            if (c == '-' && i + 1 < len && sql.charAt(i + 1) == '-') {
                i += 2;
                while (i < len && sql.charAt(i) != '\n' && sql.charAt(i) != '\r') {
                    i++;
                }
                sb.append(' ');
                continue;
            }
            if (c == '/' && i + 1 < len && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                i = end < 0 ? len : end + 2;
                sb.append(' ');
                continue;
            }
            if (c == '\'' || c == '"') {
                char q = c;
                i++;
                while (i < len) {
                    char ch = sql.charAt(i++);
                    if (ch == '\\' && i < len) {
                        i++;
                    } else if (ch == q) {
                        if (i < len && sql.charAt(i) == q) {
                            i++;
                        } else {
                            break;
                        }
                    }
                }
                sb.append("''");
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }
}
