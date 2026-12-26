package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Utilities for inspecting Alibaba Druid JAR archives and comparing Druid version strings.
 * Pure Java with zero IntelliJ Platform or direct {@code com.alibaba.druid.*} imports.
 */
public final class DruidVersion {

    public static final String FALLBACK_BUNDLED_VERSION = "1.2.28";

    static final String SQL_PARSER_UTILS_ENTRY = "com/alibaba/druid/sql/parser/SQLParserUtils.class";
    static final String DB_TYPE_ENTRY = "com/alibaba/druid/DbType.class";
    static final String MAVEN_POM_PROPS_ENTRY = "META-INF/maven/com.alibaba/druid/pom.properties";
    static final String MANIFEST_ENTRY = "META-INF/MANIFEST.MF";

    private static final Pattern JAR_FILENAME_VERSION_PATTERN = Pattern.compile(
        "(?i)^druid[-_](\\d+(?:\\.\\d+)*(?:[-._][A-Za-z0-9]+)*)\\.jar$"
    );
    private static final Pattern VALID_VERSION_PATTERN = Pattern.compile(
        "^[0-9]+(?:\\.[0-9]+)*(?:[-._][A-Za-z0-9]+)*$"
    );
    private static final Pattern NUMERIC_PREFIX_PATTERN = Pattern.compile("^(\\d+(?:\\.\\d+)*)(?:[-._](.+))?$");

    private static volatile @Nullable String cachedBundledVersion;

    private DruidVersion() {
    }

    /**
     * Returns the Druid version bundled with the plugin archive.
     */
    public static @NotNull String getBundledVersion() {
        String cached = cachedBundledVersion;
        if (cached != null) {
            return cached;
        }
        String detected = readBundledVersionSafely();
        cachedBundledVersion = detected;
        return detected;
    }

    private static @NotNull String readBundledVersionSafely() {
        // 1. Prefer com.alibaba.druid.VERSION.getVersionNumber() / VersionNumber (avoids pom.properties stripped by buildPlugin)
        try {
            Class<?> versionClass = Class.forName(
                "com.alibaba.druid.VERSION",
                false,
                DruidVersion.class.getClassLoader()
            );
            try {
                Method getVersion = versionClass.getMethod("getVersionNumber");
                Object v = getVersion.invoke(null);
                if (v instanceof String s && !s.isBlank()) {
                    return s.trim();
                }
            } catch (NoSuchMethodException ignored) {
            }
            Field major = versionClass.getField("MajorVersion");
            Field minor = versionClass.getField("MinorVersion");
            Field rev = versionClass.getField("RevisionVersion");
            return major.getInt(null) + "." + minor.getInt(null) + "." + rev.getInt(null);
        } catch (Throwable ignored) {
        }

        // 2. Try Maven pom.properties if present
        try (InputStream in = DruidVersion.class.getClassLoader().getResourceAsStream(MAVEN_POM_PROPS_ENTRY)) {
            if (in != null) {
                Properties props = new Properties();
                props.load(in);
                String v = props.getProperty("version");
                if (v != null && !v.isBlank()) {
                    return v.trim();
                }
            }
        } catch (IOException ignored) {
        }

        return FALLBACK_BUNDLED_VERSION;
    }

    /**
     * Checks whether {@code version} is syntactically safe for use in Maven coordinates and filenames.
     */
    public static boolean isValidVersionSyntax(@Nullable String version) {
        if (version == null) {
            return false;
        }
        String trimmed = version.trim();
        return !trimmed.isEmpty()
            && !trimmed.contains("..")
            && VALID_VERSION_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Checks whether {@code version} is a stable release (no alpha/beta/rc/milestone/snapshot suffix).
     */
    public static boolean isStableRelease(@Nullable String version) {
        if (version == null || version.isBlank()) {
            return false;
        }
        String lower = version.trim().toLowerCase(Locale.ROOT);
        return !lower.contains("alpha")
            && !lower.contains("beta")
            && !lower.contains("snapshot")
            && !lower.contains("milestone")
            && !lower.matches(".*[-._]rc\\d*.*")
            && !lower.matches(".*[-._]m\\d+.*");
    }

    /**
     * Returns {@code true} when {@code jarPath} is a readable ZIP/JAR containing Druid's SQL parser classes.
     */
    public static boolean hasParserClasses(@Nullable Path jarPath) {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return false;
        }
        try (ZipFile zf = new ZipFile(jarPath.toFile())) {
            return zf.getEntry(SQL_PARSER_UTILS_ENTRY) != null
                && zf.getEntry(DB_TYPE_ENTRY) != null;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Extracts the Druid version string from a JAR archive using Maven metadata, MANIFEST.MF,
     * or the JAR filename as fallback. Returns {@code null} when indeterminate.
     */
    public static @Nullable String readVersionFromJar(@Nullable Path jarPath) {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return null;
        }
        try (ZipFile zf = new ZipFile(jarPath.toFile())) {
            // 1. META-INF/maven/com.alibaba/druid/pom.properties
            ZipEntry pomEntry = zf.getEntry(MAVEN_POM_PROPS_ENTRY);
            if (pomEntry != null) {
                try (InputStream in = zf.getInputStream(pomEntry)) {
                    Properties props = new Properties();
                    props.load(in);
                    String v = props.getProperty("version");
                    if (v != null && !v.isBlank()) {
                        return v.trim();
                    }
                }
            }
            // 2. META-INF/MANIFEST.MF
            ZipEntry manifestEntry = zf.getEntry(MANIFEST_ENTRY);
            if (manifestEntry != null) {
                try (InputStream in = zf.getInputStream(manifestEntry)) {
                    Manifest mf = new Manifest(in);
                    Attributes attrs = mf.getMainAttributes();
                    for (String key : new String[]{"Implementation-Version", "Bundle-Version", "Specification-Version"}) {
                        String val = attrs.getValue(key);
                        if (val != null && !val.isBlank()) {
                            return val.trim();
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
        // 3. Filename pattern fallback (e.g. druid-1.2.29.jar)
        return extractVersionFromFileName(jarPath.getFileName() != null ? jarPath.getFileName().toString() : null);
    }

    public static @Nullable String extractVersionFromFileName(@Nullable String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        Matcher m = JAR_FILENAME_VERSION_PATTERN.matcher(fileName.trim());
        return m.matches() ? m.group(1) : null;
    }

    /**
     * Returns {@code true} if {@code candidateVersion} is strictly newer than {@code baselineVersion}.
     */
    public static boolean isNewer(@Nullable String candidateVersion, @Nullable String baselineVersion) {
        if (candidateVersion == null || candidateVersion.isBlank()) {
            return false;
        }
        if (baselineVersion == null || baselineVersion.isBlank()) {
            return true;
        }
        return compare(candidateVersion, baselineVersion) > 0;
    }

    /**
     * Returns {@code true} if {@code candidateVersion} is strictly older than {@code baselineVersion}.
     */
    public static boolean isOlder(@Nullable String candidateVersion, @Nullable String baselineVersion) {
        if (candidateVersion == null || candidateVersion.isBlank()
            || baselineVersion == null || baselineVersion.isBlank()) {
            return false;
        }
        return compare(candidateVersion, baselineVersion) < 0;
    }

    /**
     * Compares two Druid version strings (numeric dot-separated segments followed by optional qualifier).
     * Pre-release qualifiers ({@code snapshot}, {@code alpha}, {@code beta}, {@code m}, {@code rc}) sort
     * below the corresponding final release.
     */
    public static int compare(@NotNull String v1, @NotNull String v2) {
        ParsedVersion p1 = parse(v1);
        ParsedVersion p2 = parse(v2);

        int maxLen = Math.max(p1.numbers.size(), p2.numbers.size());
        for (int i = 0; i < maxLen; i++) {
            int n1 = i < p1.numbers.size() ? p1.numbers.get(i) : 0;
            int n2 = i < p2.numbers.size() ? p2.numbers.get(i) : 0;
            if (n1 != n2) {
                return Integer.compare(n1, n2);
            }
        }
        if (p1.qualifierRank != p2.qualifierRank) {
            return Integer.compare(p1.qualifierRank, p2.qualifierRank);
        }
        if (p1.qualifierNumber != p2.qualifierNumber) {
            return Integer.compare(p1.qualifierNumber, p2.qualifierNumber);
        }
        return p1.qualifierText.compareToIgnoreCase(p2.qualifierText);
    }

    private record ParsedVersion(
        @NotNull List<Integer> numbers,
        int qualifierRank,
        int qualifierNumber,
        @NotNull String qualifierText
    ) {
    }

    private static @NotNull ParsedVersion parse(@NotNull String raw) {
        String trimmed = raw.trim();
        Matcher m = NUMERIC_PREFIX_PATTERN.matcher(trimmed);
        if (!m.matches()) {
            return new ParsedVersion(List.of(0), 0, 0, trimmed);
        }
        String[] numParts = m.group(1).split("\\.");
        List<Integer> numbers = new ArrayList<>(numParts.length);
        for (String part : numParts) {
            try {
                numbers.add(Integer.parseInt(part));
            } catch (NumberFormatException ignored) {
                numbers.add(0);
            }
        }
        String qualifier = m.group(2);
        if (qualifier == null || qualifier.isBlank()) {
            return new ParsedVersion(numbers, 100, 0, "");
        }
        String qLower = qualifier.toLowerCase(Locale.ROOT);
        int rank;
        if (qLower.startsWith("snapshot")) {
            rank = 10;
        } else if (qLower.startsWith("alpha") || qLower.matches("^a\\d+$")) {
            rank = 20;
        } else if (qLower.startsWith("beta") || qLower.matches("^b\\d+$")) {
            rank = 30;
        } else if (qLower.startsWith("milestone") || qLower.matches("^m\\d+$")) {
            rank = 40;
        } else if (qLower.startsWith("rc")) {
            rank = 50;
        } else if (qLower.startsWith("ga") || qLower.startsWith("final") || qLower.startsWith("release")) {
            rank = 100;
        } else {
            rank = 110;
        }
        int qNum = extractTrailingNumber(qLower);
        return new ParsedVersion(numbers, rank, qNum, qualifier);
    }

    private static int extractTrailingNumber(@NotNull String lower) {
        int end = lower.length();
        int start = end;
        while (start > 0 && Character.isDigit(lower.charAt(start - 1))) {
            start--;
        }
        if (start == end) {
            return 0;
        }
        try {
            return Integer.parseInt(lower.substring(start, end));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
