package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import java.util.List;
import java.util.Locale;

/**
 * 在已扫描到的映射文件中决定下拉框选中项。
 */
public final class TypeMappingSelection {
    public static final String DEFAULT_FILE = "mysql.json";

    private TypeMappingSelection() {
    }

    public static TypeMappingOption choose(List<TypeMappingOption> options, String savedFileName) {
        return choose(options, savedFileName, null);
    }

    public static TypeMappingOption choose(List<TypeMappingOption> options, String savedFileName, String databaseType) {
        if (options == null || options.isEmpty()) {
            return null;
        }
        if (savedFileName != null && !savedFileName.isBlank()) {
            for (TypeMappingOption option : options) {
                if (savedFileName.equals(option.getFileName())) {
                    return option;
                }
            }
        }
        String preferredByDb = preferredFileForDatabase(databaseType);
        if (preferredByDb != null) {
            for (TypeMappingOption option : options) {
                if (preferredByDb.equals(option.getFileName())) {
                    return option;
                }
            }
        }
        for (TypeMappingOption option : options) {
            if (DEFAULT_FILE.equals(option.getFileName())) {
                return option;
            }
        }
        return options.get(0);
    }

    private static String preferredFileForDatabase(String databaseType) {
        if (databaseType == null || databaseType.isBlank()) {
            return null;
        }
        return switch (databaseType.toLowerCase(Locale.ROOT)) {
            case "postgresql" -> "postgresql.json";
            case "oracle" -> "oracle.json";
            case "sqlserver" -> "sqlserver.json";
            case "sqlite" -> "sqlite.json";
            case "mysql" -> "mysql.json";
            default -> null;
        };
    }
}
