package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java snapshot describing the syntactic SQL completion context at the caret.
 * Contains zero IntelliJ or {@code com.intellij.database.*} dependencies.
 */
public final class SqlCompletionContext {

    public enum Kind {
        SUPPRESSED,
        STATEMENT_START,
        TABLE_OR_SCHEMA,
        QUALIFIED_TABLE,
        QUALIFIED_COLUMN,
        INSERT_COLUMNS,
        COLUMN_OR_EXPR,
        DATA_TYPE,
        AFTER_TABLE_REF,
        AFTER_VALUE_OR_COLUMN,
        AFTER_ORDER_BY_ITEM,
        KEYWORD_ONLY
    }

    public record TableRef(@Nullable String schemaQualifier,
                           @NotNull String tableName,
                           @Nullable String alias) {
        public @NotNull String effectiveName() {
            return alias != null && !alias.isBlank() ? alias : tableName;
        }

        public @NotNull String displayQualifier() {
            return alias != null && !alias.isBlank() ? alias : tableName;
        }

        public boolean matchesQualifier(@NotNull String qualifier) {
            if (alias != null && !alias.isBlank() && alias.equalsIgnoreCase(qualifier)) {
                return true;
            }
            return tableName.equalsIgnoreCase(qualifier);
        }

        public boolean matchesQualifiedTable(@NotNull String schema, @NotNull String table) {
            return tableName.equalsIgnoreCase(table)
                && (schemaQualifier == null || schemaQualifier.equalsIgnoreCase(schema));
        }

        public @NotNull String lowercaseTableName() {
            return tableName.toLowerCase(Locale.ROOT);
        }
    }

    public record CteDef(@NotNull String name, @NotNull List<String> columns) {
        public boolean matchesName(@NotNull String candidate) {
            return name.equalsIgnoreCase(candidate);
        }
    }

    private final Kind kind;
    private final String prefix;
    private final char quoteChar;
    private final @Nullable String qualifier;
    private final @Nullable String secondQualifier;
    private final @Nullable String previousKeyword;
    private final @Nullable String targetTable;
    private final List<TableRef> tableRefs;
    private final List<CteDef> cteDefs;
    private final boolean inSelectList;
    private final boolean inSetClause;

    public SqlCompletionContext(@NotNull Kind kind,
                                @NotNull String prefix,
                                char quoteChar,
                                @Nullable String qualifier,
                                @Nullable String secondQualifier,
                                @Nullable String previousKeyword,
                                @Nullable String targetTable,
                                @NotNull List<TableRef> tableRefs,
                                @NotNull List<CteDef> cteDefs,
                                boolean inSelectList,
                                boolean inSetClause) {
        this.kind = kind;
        this.prefix = prefix;
        this.quoteChar = quoteChar;
        this.qualifier = qualifier;
        this.secondQualifier = secondQualifier;
        this.previousKeyword = previousKeyword;
        this.targetTable = targetTable;
        this.tableRefs = Collections.unmodifiableList(tableRefs);
        this.cteDefs = Collections.unmodifiableList(cteDefs);
        this.inSelectList = inSelectList;
        this.inSetClause = inSetClause;
    }

    public static SqlCompletionContext suppressed() {
        return new SqlCompletionContext(
            Kind.SUPPRESSED, "", (char) 0, null, null, null, null,
            List.of(), List.of(), false, false
        );
    }

    public @NotNull Kind kind() {
        return kind;
    }

    public @NotNull String prefix() {
        return prefix;
    }

    public char quoteChar() {
        return quoteChar;
    }

    public @Nullable String qualifier() {
        return qualifier;
    }

    public @Nullable String secondQualifier() {
        return secondQualifier;
    }

    public @Nullable String previousKeyword() {
        return previousKeyword;
    }

    public @Nullable String targetTable() {
        return targetTable;
    }

    public @NotNull List<TableRef> tableRefs() {
        return tableRefs;
    }

    public @NotNull List<CteDef> cteDefs() {
        return cteDefs;
    }

    public boolean inSelectList() {
        return inSelectList;
    }

    public boolean inSetClause() {
        return inSetClause;
    }

    public @Nullable String effectiveSchemaQualifier() {
        if (kind == Kind.QUALIFIED_TABLE) {
            if (secondQualifier != null && qualifier != null) {
                return secondQualifier + "." + qualifier;
            }
            return qualifier;
        }
        return null;
    }

    public char closingQuoteChar() {
        return switch (quoteChar) {
            case '[' -> ']';
            case '`' -> '`';
            case '"' -> '"';
            default -> (char) 0;
        };
    }

    public boolean isSuppressed() {
        return kind == Kind.SUPPRESSED;
    }
}
