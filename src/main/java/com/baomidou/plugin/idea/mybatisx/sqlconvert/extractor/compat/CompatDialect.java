package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.BuiltInResultFormatters;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * DataGrip-compatible {@code DIALECT} object exposed to extractor scripts.
 */
public class CompatDialect {

    private final CompatDbms dbms;

    public CompatDialect(@Nullable String dialectId) {
        this.dbms = new CompatDbms(dialectId);
    }

    public @NotNull CompatDbms getDbms() {
        return dbms;
    }

    public @NotNull CompatDbms getFamilyId() {
        return dbms;
    }

    public @NotNull String getName() {
        return dbms.getName();
    }

    public @NotNull String getDisplayName() {
        return dbms.getDisplayName();
    }

    public @NotNull String quoteIdentifier(@NotNull String identifier) {
        return BuiltInResultFormatters.quoteIdentifier(identifier, dbms.getName());
    }

    @Override
    public String toString() {
        return dbms.getName();
    }
}
