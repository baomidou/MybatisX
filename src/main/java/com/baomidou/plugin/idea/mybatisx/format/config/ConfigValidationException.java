package com.baomidou.plugin.idea.mybatisx.format.config;

/**
 * Exception thrown when formatter configuration values fail validation or parsing.
 */
public class ConfigValidationException extends RuntimeException {
    private final String configPath;

    public ConfigValidationException(String configPath, String message) {
        super(formatMessage(configPath, message));
        this.configPath = configPath;
    }

    public ConfigValidationException(String configPath, String message, Throwable cause) {
        super(formatMessage(configPath, message), cause);
        this.configPath = configPath;
    }

    public String getConfigPath() {
        return configPath;
    }

    private static String formatMessage(String configPath, String message) {
        if (configPath == null || configPath.isBlank()) {
            return message;
        }
        return "Invalid configuration at '" + configPath + "': " + message;
    }
}
