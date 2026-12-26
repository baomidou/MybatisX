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
import java.util.Objects;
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
    private static final Pattern MAVEN_FILTER_TOKEN = Pattern.compile("^@[a-zA-Z0-9_.-]+@$");
    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_JDBC_URL = Pattern.compile("(jdbc:[a-zA-Z0-9_+.-]+:[^\"'<>\\s]+)");
    private static final Pattern XML_PROP_NAME_FIRST = Pattern.compile(
        "<property\\b[^>]*\\bname\\s*=\\s*[\"']([^\"']+)[\"'][^>]*\\bvalue\\s*=\\s*[\"']([^\"']*)[\"'][^>]*/?>",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern XML_PROP_VALUE_FIRST = Pattern.compile(
        "<property\\b[^>]*\\bvalue\\s*=\\s*[\"']([^\"']*)[\"'][^>]*\\bname\\s*=\\s*[\"']([^\"']+)[\"'][^>]*/?>",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern XML_PROP_CHILD_VALUE = Pattern.compile(
        "<property\\b[^>]*\\bname\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>\\s*<value>([^<]*)</value>\\s*</property>",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );
    private static final Pattern XML_P_NS_ATTR = Pattern.compile(
        "\\bp:(username|user|password|passwd|pwd)\\s*=\\s*[\"']([^\"']*)[\"']",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PROFILE_FILENAME = Pattern.compile(
        "^(?:application|bootstrap)-([a-zA-Z0-9_.-]+)\\.(?:ya?ml|properties)$",
        Pattern.CASE_INSENSITIVE
    );
    private static final List<String> POOL_PREFIX_SEGMENTS = List.of(
        "hikari.", "druid.", "dbcp.", "dbcp2.", "tomcat.", "c3p0."
    );
    private static final List<String> USERNAME_KEY_ALIASES = List.of(
        "username", "user-name", "user_name", "user"
    );
    private static final List<String> PASSWORD_KEY_ALIASES = List.of(
        "password", "pass-word", "pass_word", "passwd", "pwd"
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
                               @Nullable String documentProfile,
                               @Nullable String username,
                               @Nullable String password) {
        public RawJdbcEntry(@NotNull String propertyKey,
                            @NotNull JdbcUrlParser.ParsedJdbcUrl parsedUrl,
                            @Nullable String configKey,
                            @Nullable String documentProfile) {
            this(propertyKey, parsedUrl, configKey, documentProfile, null, null);
        }
    }

    public record CredentialPair(@Nullable String username,
                                 @Nullable String password) {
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

    /**
     * Extracts flattened key/value properties from a profile-less base Spring config file
     * ({@code application.yml}, {@code application.properties}, {@code bootstrap.yml}, etc.)
     * so profile-specific configs in the same module can inherit shared credentials or placeholders.
     */
    public static @NotNull Map<String, String> extractBaseFlatProperties(@NotNull String fileName,
                                                                           @Nullable String content) {
        if (content == null || content.isBlank() || extractProfileFromFileName(fileName) != null) {
            return Map.of();
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
            Map<String, String> baseFlat = new LinkedHashMap<>();
            for (String doc : splitYamlDocuments(content)) {
                Map<String, String> flat = flattenYamlDocument(doc);
                String docProfile = firstNonBlank(
                    flat.get("spring.config.activate.on-profile"),
                    flat.get("spring.config.activate.onprofile"),
                    flat.get("spring.profiles")
                );
                if (docProfile == null) {
                    baseFlat.putAll(flat);
                }
            }
            return baseFlat;
        }
        if (lower.endsWith(".properties")) {
            return parsePropertiesToMap(content);
        }
        return Map.of();
    }

    /**
     * Resolves fallback username/password from a shared base config map (e.g. {@code application.yml})
     * for an entry whose own file omitted credentials.
     */
    public static @NotNull CredentialPair resolveFallbackCredentials(@NotNull String urlPropertyKey,
                                                                     @Nullable String entryUsername,
                                                                     @Nullable String entryPassword,
                                                                     @NotNull Map<String, String> baseFlat) {
        if (baseFlat.isEmpty()) {
            return new CredentialPair(entryUsername, entryPassword);
        }
        CredentialPair base = extractCredentials(urlPropertyKey, baseFlat, null);
        String resolvedUser = (entryUsername != null && !entryUsername.isBlank()) ? entryUsername : base.username();
        String resolvedPass = entryPassword;
        if (resolvedPass == null || resolvedPass.isEmpty()) {
            // Inherit base password only if entry didn't override username to a different account
            if (entryUsername == null || entryUsername.isBlank()
                || base.username() == null || Objects.equals(entryUsername, base.username())) {
                resolvedPass = base.password();
            }
        }
        return new CredentialPair(resolvedUser, resolvedPass);
    }

    private static @NotNull ParsedConfigFile parseYaml(@NotNull String fileName,
                                                       @Nullable String fileProfile,
                                                       @NotNull String content) {
        // Split multi-document YAML by "---" lines
        List<String> docs = splitYamlDocuments(content);
        Set<String> activeProfiles = new LinkedHashSet<>();
        Set<String> appNames = new LinkedHashSet<>();
        List<RawJdbcEntry> entries = new ArrayList<>();

        List<YamlDoc> parsedDocs = new ArrayList<>(docs.size());
        Map<String, String> baseFlat = new LinkedHashMap<>();
        for (String doc : docs) {
            Map<String, String> flat = flattenYamlDocument(doc);
            String docProfile = firstNonBlank(
                flat.get("spring.config.activate.on-profile"),
                flat.get("spring.config.activate.onprofile"),
                flat.get("spring.profiles")
            );
            String effectiveProfile = docProfile != null ? docProfile.toLowerCase(Locale.ROOT) : fileProfile;
            boolean isBaseDoc = (fileProfile == null && docProfile == null);
            if (isBaseDoc) {
                baseFlat.putAll(flat);
            }
            parsedDocs.add(new YamlDoc(effectiveProfile, !isBaseDoc, flat));
        }

        for (YamlDoc doc : parsedDocs) {
            Map<String, String> fallback = (doc.hasProfile && !baseFlat.isEmpty()) ? baseFlat : null;
            collectFromFlatMap(doc.flat, doc.effectiveProfile, fallback, activeProfiles, appNames, entries);
        }

        return new ParsedConfigFile(fileName, fileProfile, activeProfiles, appNames, entries);
    }

    private static @NotNull ParsedConfigFile parseProperties(@NotNull String fileName,
                                                             @Nullable String fileProfile,
                                                             @NotNull String content) {
        Map<String, String> flat = parsePropertiesToMap(content);
        Set<String> activeProfiles = new LinkedHashSet<>();
        Set<String> appNames = new LinkedHashSet<>();
        List<RawJdbcEntry> entries = new ArrayList<>();
        collectFromFlatMap(flat, fileProfile, null, activeProfiles, appNames, entries);
        return new ParsedConfigFile(fileName, fileProfile, activeProfiles, appNames, entries);
    }

    private static @NotNull Map<String, String> parsePropertiesToMap(@NotNull String content) {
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
        return flat;
    }

    private static @NotNull ParsedConfigFile parseXml(@NotNull String fileName,
                                                      @Nullable String fileProfile,
                                                      @NotNull String content) {
        String cleaned = XML_COMMENT.matcher(content).replaceAll(" ");
        List<RawJdbcEntry> entries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        List<XmlUrlMatch> matches = new ArrayList<>();
        Matcher m = XML_JDBC_URL.matcher(cleaned);
        while (m.find()) {
            String raw = unescapeXmlEntities(m.group(1)).trim();
            if (!seen.add(raw)) {
                continue;
            }
            matches.add(new XmlUrlMatch(raw, m.start(), m.end()));
        }
        for (XmlUrlMatch match : matches) {
            String resolved = resolvePlaceholders(match.rawUrl, Map.of());
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(resolved);
            if (parsed != null) {
                String scope = extractEnclosingXmlBlock(cleaned, match.start, match.end, matches.size() == 1);
                CredentialPair creds = extractCredentialsFromXmlScope(scope);
                entries.add(new RawJdbcEntry(
                    "xml.jdbc.url", parsed, null, fileProfile, creds.username(), creds.password()
                ));
            }
        }
        return new ParsedConfigFile(fileName, fileProfile, Set.of(), Set.of(), entries);
    }

    private static void collectFromFlatMap(@NotNull Map<String, String> flat,
                                           @Nullable String docProfile,
                                           @Nullable Map<String, String> fallbackFlat,
                                           @NotNull Set<String> activeProfiles,
                                           @NotNull Set<String> appNames,
                                           @NotNull List<RawJdbcEntry> entries) {
        String active = resolvePlaceholders(flat.get("spring.profiles.active"), flat, fallbackFlat);
        if (active != null && !active.isBlank()) {
            for (String p : active.split("[,\\s]+")) {
                String clean = p.trim().toLowerCase(Locale.ROOT);
                if (!clean.isEmpty() && !clean.startsWith("@") && !clean.contains("${")) {
                    activeProfiles.add(clean);
                }
            }
        }

        String appName = resolvePlaceholders(flat.get("spring.application.name"), flat, fallbackFlat);
        if (appName != null && !appName.isBlank() && !appName.contains("${")) {
            appNames.add(appName.trim());
        }

        for (Map.Entry<String, String> e : flat.entrySet()) {
            String key = e.getKey();
            String rawVal = e.getValue();
            if (rawVal == null || !rawVal.toLowerCase(Locale.ROOT).contains("jdbc:")) {
                continue;
            }
            String resolved = resolvePlaceholders(rawVal, flat, fallbackFlat);
            if (resolved == null) {
                continue;
            }
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(resolved);
            if (parsed != null) {
                String configKey = extractDatasourceConfigKey(key);
                CredentialPair creds = extractCredentials(key, flat, fallbackFlat);
                entries.add(new RawJdbcEntry(
                    key, parsed, configKey, docProfile, creds.username(), creds.password()
                ));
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
                boolean isQuoted = isQuoted(value);
                if (!isQuoted && ("null".equals(value) || "~".equals(value))) {
                    flat.put(fullKey, "");
                } else {
                    flat.put(fullKey, unquote(value));
                }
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

    private static boolean isQuoted(@NotNull String val) {
        if (val.length() < 2) {
            return false;
        }
        char first = val.charAt(0);
        char last = val.charAt(val.length() - 1);
        return (first == '"' && last == '"') || (first == '\'' && last == '\'');
    }

    private static @NotNull String unquote(@NotNull String val) {
        if (isQuoted(val)) {
            return val.substring(1, val.length() - 1);
        }
        return val;
    }

    static @Nullable String resolvePlaceholders(@Nullable String value, @NotNull Map<String, String> flatProps) {
        return resolvePlaceholders(value, flatProps, null);
    }

    static @Nullable String resolvePlaceholders(@Nullable String value,
                                                @NotNull Map<String, String> flatProps,
                                                @Nullable Map<String, String> fallbackProps) {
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
                if ((lookup == null || lookup.isBlank()) && fallbackProps != null) {
                    lookup = fallbackProps.get(varName);
                }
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

    private static @NotNull CredentialPair extractCredentials(@NotNull String urlPropertyKey,
                                                             @NotNull Map<String, String> flat,
                                                             @Nullable Map<String, String> fallbackFlat) {
        List<String> prefixes = buildCandidatePrefixes(urlPropertyKey);
        KeyLookup userLookup = lookupCredentialValue(flat, prefixes, USERNAME_KEY_ALIASES, flat, fallbackFlat);
        KeyLookup passLookup = lookupCredentialValue(flat, prefixes, PASSWORD_KEY_ALIASES, flat, fallbackFlat);

        String username = (userLookup.value != null && !userLookup.value.isBlank()) ? userLookup.value.trim() : null;
        String password = (passLookup.value != null && !passLookup.value.isEmpty()) ? passLookup.value : null;

        if (fallbackFlat != null && !fallbackFlat.isEmpty()) {
            KeyLookup fbUser = lookupCredentialValue(fallbackFlat, prefixes, USERNAME_KEY_ALIASES, fallbackFlat, null);
            String fallbackUsername = (fbUser.value != null && !fbUser.value.isBlank()) ? fbUser.value.trim() : null;
            if (username == null) {
                username = fallbackUsername;
            }
            if (!passLookup.keyPresent) {
                KeyLookup fbPass = lookupCredentialValue(fallbackFlat, prefixes, PASSWORD_KEY_ALIASES, fallbackFlat, null);
                if (fbPass.value != null && !fbPass.value.isEmpty()) {
                    if (!userLookup.keyPresent || fallbackUsername == null || Objects.equals(username, fallbackUsername)) {
                        password = fbPass.value;
                    }
                }
            }
        }
        return new CredentialPair(username, password);
    }

    private static @NotNull List<String> buildCandidatePrefixes(@NotNull String urlPropertyKey) {
        String prefix = extractPrefix(urlPropertyKey);
        List<String> prefixes = new ArrayList<>();
        prefixes.add(prefix);

        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        boolean endsWithPool = false;
        for (String poolSeg : POOL_PREFIX_SEGMENTS) {
            if (lowerPrefix.endsWith(poolSeg)) {
                endsWithPool = true;
                String parentPrefix = prefix.substring(0, prefix.length() - poolSeg.length());
                if (!prefixes.contains(parentPrefix)) {
                    prefixes.add(parentPrefix);
                }
                break;
            }
        }
        if (!endsWithPool) {
            for (String poolSeg : POOL_PREFIX_SEGMENTS) {
                prefixes.add(prefix + poolSeg);
            }
        }
        return prefixes;
    }

    private static @NotNull String extractPrefix(@NotNull String propertyKey) {
        int lastDot = propertyKey.lastIndexOf('.');
        return lastDot >= 0 ? propertyKey.substring(0, lastDot + 1) : "";
    }

    private static @NotNull KeyLookup lookupCredentialValue(@NotNull Map<String, String> sourceMap,
                                                            @NotNull List<String> candidatePrefixes,
                                                            @NotNull List<String> keyAliases,
                                                            @NotNull Map<String, String> primaryProps,
                                                            @Nullable Map<String, String> fallbackProps) {
        for (String prefix : candidatePrefixes) {
            for (String alias : keyAliases) {
                String exactKey = prefix + alias;
                if (sourceMap.containsKey(exactKey)) {
                    return resolveLiteralLookup(sourceMap.get(exactKey), primaryProps, fallbackProps);
                }
            }
            for (Map.Entry<String, String> entry : sourceMap.entrySet()) {
                String entryKey = entry.getKey();
                if (entryKey == null || entryKey.length() <= prefix.length()) {
                    continue;
                }
                if (!entryKey.regionMatches(true, 0, prefix, 0, prefix.length())) {
                    continue;
                }
                String remainder = entryKey.substring(prefix.length());
                if (remainder.indexOf('.') >= 0) {
                    continue;
                }
                String normalizedLeaf = normalizeLeafKey(remainder);
                for (String alias : keyAliases) {
                    if (normalizedLeaf.equals(normalizeLeafKey(alias))) {
                        return resolveLiteralLookup(entry.getValue(), primaryProps, fallbackProps);
                    }
                }
            }
        }
        return new KeyLookup(false, null);
    }

    private static @NotNull KeyLookup resolveLiteralLookup(@Nullable String rawVal,
                                                         @NotNull Map<String, String> primaryProps,
                                                         @Nullable Map<String, String> fallbackProps) {
        if (rawVal == null) {
            return new KeyLookup(true, null);
        }
        String resolved = resolvePlaceholders(rawVal, primaryProps, fallbackProps);
        if (resolved == null || resolved.isEmpty()) {
            return new KeyLookup(true, null);
        }
        if (PLACEHOLDER_PATTERN.matcher(resolved).find()
            || MAVEN_FILTER_TOKEN.matcher(resolved.trim()).matches()) {
            return new KeyLookup(true, null);
        }
        return new KeyLookup(true, resolved);
    }

    private static @NotNull String normalizeLeafKey(@NotNull String key) {
        StringBuilder sb = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c != '-' && c != '_') {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static @NotNull String extractEnclosingXmlBlock(@NotNull String xml,
                                                            int matchStart,
                                                            int matchEnd,
                                                            boolean fallbackToEntireDoc) {
        String lower = xml.toLowerCase(Locale.ROOT);
        for (String tag : List.of("datasource", "bean")) {
            String openTag = "<" + tag;
            String closeTag = "</" + tag + ">";
            int openIdx = findLastTagOpen(lower, openTag, matchStart);
            if (openIdx >= 0) {
                int closeIdx = lower.indexOf(closeTag, matchEnd);
                if (closeIdx >= 0) {
                    return xml.substring(openIdx, closeIdx + closeTag.length());
                }
            }
        }
        return fallbackToEntireDoc ? xml : "";
    }

    private static int findLastTagOpen(@NotNull String lowerXml, @NotNull String openTag, int beforeIdx) {
        int idx = lowerXml.lastIndexOf(openTag, beforeIdx);
        while (idx >= 0) {
            int after = idx + openTag.length();
            if (after < lowerXml.length()) {
                char next = lowerXml.charAt(after);
                if (Character.isWhitespace(next) || next == '>') {
                    return idx;
                }
            }
            idx = idx == 0 ? -1 : lowerXml.lastIndexOf(openTag, idx - 1);
        }
        return -1;
    }

    private static @NotNull CredentialPair extractCredentialsFromXmlScope(@NotNull String scope) {
        if (scope.isEmpty()) {
            return new CredentialPair(null, null);
        }
        String[] pair = new String[2]; // [0]=username, [1]=password
        extractXmlPattern(scope, XML_PROP_NAME_FIRST, false, false, pair);
        extractXmlPattern(scope, XML_PROP_VALUE_FIRST, true, false, pair);
        extractXmlPattern(scope, XML_PROP_CHILD_VALUE, false, true, pair);
        extractXmlPattern(scope, XML_P_NS_ATTR, false, false, pair);
        return new CredentialPair(pair[0], pair[1]);
    }

    private static void extractXmlPattern(@NotNull String scope,
                                          @NotNull Pattern pattern,
                                          boolean valueFirst,
                                          boolean trimChildValue,
                                          @NotNull String[] pair) {
        Matcher m = pattern.matcher(scope);
        while (m.find()) {
            String rawName = m.group(valueFirst ? 2 : 1).trim();
            String rawVal = m.group(valueFirst ? 1 : 2);
            String val = unescapeXmlEntities(trimChildValue ? rawVal.trim() : rawVal);
            String norm = normalizeLeafKey(rawName);
            if (pair[0] == null && (norm.equals("username") || norm.equals("user"))) {
                pair[0] = cleanXmlCredential(val, true);
            } else if (pair[1] == null && (norm.equals("password") || norm.equals("passwd") || norm.equals("pwd"))) {
                pair[1] = cleanXmlCredential(val, false);
            }
        }
    }

    private static @Nullable String cleanXmlCredential(@Nullable String raw, boolean trim) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String resolved = resolvePlaceholders(raw, Map.of(), null);
        if (resolved == null || resolved.isEmpty()) {
            return null;
        }
        if (PLACEHOLDER_PATTERN.matcher(resolved).find()
            || MAVEN_FILTER_TOKEN.matcher(resolved.trim()).matches()) {
            return null;
        }
        return trim ? (resolved.isBlank() ? null : resolved.trim()) : resolved;
    }

    private static @NotNull String unescapeXmlEntities(@NotNull String raw) {
        return raw.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'");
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

    private record YamlDoc(@Nullable String effectiveProfile,
                           boolean hasProfile,
                           @NotNull Map<String, String> flat) {
    }

    private record XmlUrlMatch(@NotNull String rawUrl, int start, int end) {
    }

    private record KeyLookup(boolean keyPresent, @Nullable String value) {
    }
}
