package com.baomidou.plugin.idea.mybatisx.sqlconvert.match;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java parser for Spring Boot YAML ({@code application*.yml}/{@code yaml}, {@code bootstrap*.yml}),
 * Java {@code .properties} files, and XML Spring/MyBatis config files.
 * Extracts JDBC URLs, dynamic datasource keys, active profiles, and {@code spring.application.name}
 * with lightweight {@code ${VAR:default}} and same-file property placeholder resolution.
 */
public final class SpringConfigDataSourceScanner {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?\\}");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_JDBC_URL = Pattern.compile("(jdbc:[a-zA-Z0-9_+.-]+:[^\"'<>\\s]+)");
    private static final Pattern PROFILE_FILENAME = Pattern.compile(
        "^(?:application|bootstrap)-([a-zA-Z0-9_.-]+)\\.(?:ya?ml|properties)$",
        Pattern.CASE_INSENSITIVE
    );

    private SpringConfigDataSourceScanner() {
    }

    public record ParsedConfigFile(@NotNull String fileName,
                                   @Nullable String fileProfile,
                                   @NotNull Set<String> activeProfiles,
                                   @NotNull Set<String> applicationNames,
                                   @NotNull List<RawJdbcEntry> jdbcEntries) {
    }

    public record RawJdbcEntry(@NotNull String propertyKey,
                               @NotNull JdbcUrlParser.ParsedJdbcUrl parsedUrl,
                               @Nullable String configKey,
                               @Nullable String documentProfile) {
    }

    public static @Nullable String extractProfileFromFileName(@Nullable String fileName) {
        if (fileName == null) {
            return null;
        }
        Matcher m = PROFILE_FILENAME.matcher(fileName.trim());
        if (m.matches()) {
            return m.group(1).trim().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    public static boolean isCandidateConfigFileName(@Nullable String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return false;
        }
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
            return lower.startsWith("application") || lower.startsWith("bootstrap");
        }
        if (lower.endsWith(".properties")) {
            return lower.startsWith("application")
                || lower.startsWith("bootstrap")
                || lower.equals("jdbc.properties")
                || lower.equals("db.properties")
                || lower.equals("database.properties")
                || lower.equals("datasource.properties")
                || lower.contains("datasource");
        }
        if (lower.endsWith(".xml")) {
            return lower.equals("mybatis-config.xml")
                || lower.startsWith("applicationcontext")
                || lower.startsWith("spring-datasource")
                || lower.startsWith("spring-db");
        }
        return false;
    }

    public static @NotNull ParsedConfigFile parseContent(@NotNull String fileName, @Nullable String content) {
        String fileProfile = extractProfileFromFileName(fileName);
        if (content == null || content.isBlank()) {
            return new ParsedConfigFile(fileName, fileProfile, Set.of(), Set.of(), List.of());
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
            return parseYaml(fileName, fileProfile, content);
        }
        if (lower.endsWith(".properties")) {
            return parseProperties(fileName, fileProfile, content);
        }
        if (lower.endsWith(".xml")) {
            return parseXml(fileName, fileProfile, content);
        }
        return new ParsedConfigFile(fileName, fileProfile, Set.of(), Set.of(), List.of());
    }

    private static @NotNull ParsedConfigFile parseYaml(@NotNull String fileName,
                                                       @Nullable String fileProfile,
                                                       @NotNull String content) {
        // Split multi-document YAML by "---" lines
        List<String> docs = splitYamlDocuments(content);
        Set<String> activeProfiles = new LinkedHashSet<>();
        Set<String> appNames = new LinkedHashSet<>();
        List<RawJdbcEntry> entries = new ArrayList<>();

        for (String doc : docs) {
            Map<String, String> flat = flattenYamlDocument(doc);
            String docProfile = firstNonBlank(
                flat.get("spring.config.activate.on-profile"),
                flat.get("spring.config.activate.onprofile"),
                flat.get("spring.profiles")
            );
            String effectiveProfile = docProfile != null ? docProfile.toLowerCase(Locale.ROOT) : fileProfile;
            collectFromFlatMap(flat, effectiveProfile, activeProfiles, appNames, entries);
        }

        return new ParsedConfigFile(fileName, fileProfile, activeProfiles, appNames, entries);
    }

    private static @NotNull ParsedConfigFile parseProperties(@NotNull String fileName,
                                                             @Nullable String fileProfile,
                                                             @NotNull String content) {
        Map<String, String> flat = new LinkedHashMap<>();
        String[] lines = content.split("\\r?\\n");
        StringBuilder continued = new StringBuilder();
        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (continued.isEmpty()) {
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                    continue;
                }
            }
            if (trimmed.endsWith("\\") && !trimmed.endsWith("\\\\")) {
                continued.append(trimmed, 0, trimmed.length() - 1);
                continue;
            }
            String fullLine = continued.isEmpty() ? trimmed : continued.append(trimmed).toString();
            continued.setLength(0);

            int sep = findPropertySeparator(fullLine);
            if (sep <= 0) {
                continue;
            }
            String key = fullLine.substring(0, sep).trim();
            String val = unquote(fullLine.substring(sep + 1).trim());
            if (!key.isEmpty()) {
                flat.put(key, val);
            }
        }

        Set<String> activeProfiles = new LinkedHashSet<>();
        Set<String> appNames = new LinkedHashSet<>();
        List<RawJdbcEntry> entries = new ArrayList<>();
        collectFromFlatMap(flat, fileProfile, activeProfiles, appNames, entries);
        return new ParsedConfigFile(fileName, fileProfile, activeProfiles, appNames, entries);
    }

    private static @NotNull ParsedConfigFile parseXml(@NotNull String fileName,
                                                      @Nullable String fileProfile,
                                                      @NotNull String content) {
        String cleaned = XML_COMMENT.matcher(content).replaceAll(" ");
        List<RawJdbcEntry> entries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Matcher m = XML_JDBC_URL.matcher(cleaned);
        while (m.find()) {
            String raw = m.group(1)
                .replace("&amp;", "&")
                .trim();
            if (!seen.add(raw)) {
                continue;
            }
            String resolved = resolvePlaceholders(raw, Map.of());
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(resolved);
            if (parsed != null) {
                entries.add(new RawJdbcEntry("xml.jdbc.url", parsed, null, fileProfile));
            }
        }
        return new ParsedConfigFile(fileName, fileProfile, Set.of(), Set.of(), entries);
    }

    private static void collectFromFlatMap(@NotNull Map<String, String> flat,
                                           @Nullable String docProfile,
                                           @NotNull Set<String> activeProfiles,
                                           @NotNull Set<String> appNames,
                                           @NotNull List<RawJdbcEntry> entries) {
        String active = resolvePlaceholders(flat.get("spring.profiles.active"), flat);
        if (active != null && !active.isBlank()) {
            for (String p : active.split("[,\\s]+")) {
                String clean = p.trim().toLowerCase(Locale.ROOT);
                if (!clean.isEmpty() && !clean.startsWith("@") && !clean.contains("${")) {
                    activeProfiles.add(clean);
                }
            }
        }

        String appName = resolvePlaceholders(flat.get("spring.application.name"), flat);
        if (appName != null && !appName.isBlank() && !appName.contains("${")) {
            appNames.add(appName.trim());
        }

        for (Map.Entry<String, String> e : flat.entrySet()) {
            String key = e.getKey();
            String rawVal = e.getValue();
            if (rawVal == null || !rawVal.toLowerCase(Locale.ROOT).contains("jdbc:")) {
                continue;
            }
            String resolved = resolvePlaceholders(rawVal, flat);
            if (resolved == null) {
                continue;
            }
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(resolved);
            if (parsed != null) {
                String configKey = extractDatasourceConfigKey(key);
                entries.add(new RawJdbcEntry(key, parsed, configKey, docProfile));
            }
        }
    }

    /**
     * Extracts dynamic or multi-datasource logical key from a Spring property path.
     * Examples:
     * <ul>
     *   <li>{@code spring.datasource.dynamic.datasource.master.url} -> {@code master}</li>
     *   <li>{@code spring.datasource.dynamic.datasource.slave_1.url} -> {@code slave_1}</li>
     *   <li>{@code spring.datasource.ftw.jdbc-url} -> {@code ftw}</li>
     *   <li>{@code spring.datasource.url} -> {@code null}</li>
     * </ul>
     */
    static @Nullable String extractDatasourceConfigKey(@NotNull String propertyKey) {
        String lower = propertyKey.toLowerCase(Locale.ROOT);
        String[] parts = lower.split("\\.");
        if (parts.length < 3) {
            return null;
        }
        String last = parts[parts.length - 1];
        if (!last.contains("url")) {
            return null;
        }
        String candidate = parts[parts.length - 2];
        if (candidate.equals("datasource")
            || candidate.equals("druid")
            || candidate.equals("hikari")
            || candidate.equals("dbcp")
            || candidate.equals("dbcp2")
            || candidate.equals("tomcat")
            || candidate.equals("spring")
            || candidate.equals("jdbc")
            || candidate.equals("db")
            || candidate.equals("dynamic")) {
            return null;
        }
        return candidate;
    }

    private static @NotNull List<String> splitYamlDocuments(@NotNull String content) {
        List<String> docs = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : content.split("\\r?\\n")) {
            if (line.trim().equals("---")) {
                if (!current.isEmpty()) {
                    docs.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(line).append('\n');
            }
        }
        if (!current.isEmpty()) {
            docs.add(current.toString());
        }
        return docs;
    }

    private static @NotNull Map<String, String> flattenYamlDocument(@NotNull String doc) {
        Map<String, String> flat = new LinkedHashMap<>();
        Deque<YamlLevel> stack = new ArrayDeque<>();

        for (String rawLine : doc.split("\\r?\\n")) {
            String stripped = stripYamlComment(rawLine);
            if (stripped.trim().isEmpty()) {
                continue;
            }
            int indent = countLeadingIndent(stripped);
            String trimmed = stripped.trim();
            // Skip YAML list-only items without key: value
            if (trimmed.startsWith("- ")) {
                trimmed = trimmed.substring(2).trim();
                indent += 2;
            }
            int colonIdx = findYamlKeyColon(trimmed);
            if (colonIdx <= 0) {
                continue;
            }
            String key = unquote(trimmed.substring(0, colonIdx).trim());
            String value = trimmed.substring(colonIdx + 1).trim();

            while (!stack.isEmpty() && stack.peek().indent >= indent) {
                stack.pop();
            }
            String fullKey = buildYamlPath(stack, key);
            if (value.isEmpty() || value.equals("|") || value.equals(">")) {
                stack.push(new YamlLevel(indent, key));
            } else {
                flat.put(fullKey, unquote(value));
            }
        }
        return flat;
    }

    private static @NotNull String buildYamlPath(@NotNull Deque<YamlLevel> stack, @NotNull String key) {
        if (stack.isEmpty()) {
            return key;
        }
        List<String> parts = new ArrayList<>(stack.size() + 1);
        for (YamlLevel lvl : stack) {
            parts.add(0, lvl.key);
        }
        parts.add(key);
        return String.join(".", parts);
    }

    private static int countLeadingIndent(@NotNull String line) {
        int indent = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ' ') {
                indent++;
            } else if (c == '\t') {
                indent += 2;
            } else {
                break;
            }
        }
        return indent;
    }

    private static @NotNull String stripYamlComment(@NotNull String line) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle && (i == 0 || line.charAt(i - 1) != '\\')) {
                inDouble = !inDouble;
            } else if (c == '#' && !inSingle && !inDouble) {
                if (i == 0 || Character.isWhitespace(line.charAt(i - 1))) {
                    return line.substring(0, i);
                }
            }
        }
        return line;
    }

    private static int findYamlKeyColon(@NotNull String trimmed) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == ':' && !inSingle && !inDouble) {
                if (i + 1 == trimmed.length() || Character.isWhitespace(trimmed.charAt(i + 1))) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int findPropertySeparator(@NotNull String line) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '=' || c == ':') {
                return i;
            }
        }
        return -1;
    }

    private static @NotNull String unquote(@NotNull String val) {
        if (val.length() >= 2) {
            char first = val.charAt(0);
            char last = val.charAt(val.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return val.substring(1, val.length() - 1);
            }
        }
        return val;
    }

    static @Nullable String resolvePlaceholders(@Nullable String value, @NotNull Map<String, String> flatProps) {
        if (value == null || !value.contains("${")) {
            return value;
        }
        String current = value;
        for (int pass = 0; pass < 4 && current.contains("${"); pass++) {
            Matcher m = PLACEHOLDER_PATTERN.matcher(current);
            StringBuilder sb = new StringBuilder();
            boolean replaced = false;
            while (m.find()) {
                String varName = m.group(1).trim();
                String defaultVal = m.group(2);
                String lookup = flatProps.get(varName);
                String replacement;
                if (lookup != null && !lookup.isBlank()) {
                    replacement = lookup;
                    replaced = true;
                } else if (defaultVal != null) {
                    replacement = defaultVal;
                    replaced = true;
                } else {
                    replacement = m.group(0);
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            }
            m.appendTail(sb);
            current = sb.toString();
            if (!replaced) {
                break;
            }
        }
        return current;
    }

    private static @Nullable String firstNonBlank(@Nullable String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private record YamlLevel(int indent, @NotNull String key) {
    }
}
