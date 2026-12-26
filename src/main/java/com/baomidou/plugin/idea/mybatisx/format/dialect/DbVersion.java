package com.baomidou.plugin.idea.mybatisx.format.dialect;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Immutable numeric database version ({@code major.minor.patch}) with tolerant parsing for
 * JDBC metadata product versions, DataGrip version objects, database banners (MySQL, PostgreSQL,
 * Oracle {@code 11g}/{@code 12c}/{@code 19c}/{@code 23ai}), and user manual input.
 * <p>
 * Pure Java with zero IntelliJ Platform dependencies.
 */
public final class DbVersion implements Comparable<DbVersion> {

    /**
     * Prefer explicit {@code Release X.Y.Z} or {@code Version X.Y.Z} segments (e.g. Oracle banners
     * {@code "Oracle Database 19c Enterprise Edition Release 19.3.0.0.0 - Production"}).
     */
    private static final Pattern RELEASE_VERSION_PATTERN = Pattern.compile(
        "(?i)\\b(?:release|version)\\s+v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?"
    );

    /**
     * General numeric version token supporting suffixes such as {@code 8.0.36-log}, {@code 16.2},
     * {@code 19c}, {@code 11g}, {@code 23ai}, or {@code v8.4}.
     */
    private static final Pattern NUMERIC_VERSION_PATTERN = Pattern.compile(
        "(?i)(?:^|[^\\d.])v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:[a-z]{1,4}\\b|(?=$|[^\\d]))"
    );

    private static final Pattern STRICT_USER_INPUT_PATTERN = Pattern.compile(
        "(?i)^v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:\\.\\d+)*(?:[cg]|ai|lts)?(?:-[\\w.-]+)?$"
    );

    private final int major;
    private final int minor;
    private final int patch;

    public DbVersion(int major, int minor, int patch) {
        this.major = Math.max(0, major);
        this.minor = Math.max(0, minor);
        this.patch = Math.max(0, patch);
    }

    /**
     * Parses a raw database product version banner or version string.
     * Returns {@code null} when blank, unparseable, or {@code major <= 0} (e.g. uninitialized {@code 0.0}).
     */
    public static @Nullable DbVersion parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        Matcher releaseMatcher = RELEASE_VERSION_PATTERN.matcher(trimmed);
        if (releaseMatcher.find()) {
            DbVersion parsed = fromGroups(releaseMatcher);
            if (parsed != null) {
                return parsed;
            }
        }
        Matcher numericMatcher = NUMERIC_VERSION_PATTERN.matcher(trimmed);
        if (numericMatcher.find()) {
            return fromGroups(numericMatcher);
        }
        return null;
    }

    /**
     * Parses a manual user version input (such as {@code "8.0"}, {@code "5.7.22"}, {@code "16"},
     * {@code "19c"}, {@code "23ai"}). Rejects arbitrary text containing incidental digits.
     */
    public static @Nullable DbVersion parseUserInput(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = STRICT_USER_INPUT_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) {
            return null;
        }
        return fromGroups(matcher);
    }

    /**
     * Returns {@code true} when {@code raw} is blank (meaning unset) or a valid manual version input.
     */
    public static boolean isValidUserInput(@Nullable String raw) {
        return raw == null || raw.isBlank() || parseUserInput(raw) != null;
    }

    private static @Nullable DbVersion fromGroups(@NotNull Matcher matcher) {
        try {
            int major = Integer.parseInt(matcher.group(1));
            if (major <= 0) {
                return null;
            }
            int minor = matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : 0;
            int patch = matcher.group(3) != null ? Integer.parseInt(matcher.group(3)) : 0;
            return new DbVersion(major, minor, patch);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public int getMajor() {
        return major;
    }

    public int getMinor() {
        return minor;
    }

    public int getPatch() {
        return patch;
    }

    public boolean isAtLeast(@NotNull DbVersion minVersion) {
        return compareTo(minVersion) >= 0;
    }

    public @NotNull String toShortString() {
        return patch > 0 ? major + "." + minor + "." + patch : major + "." + minor;
    }

    @Override
    public int compareTo(@NotNull DbVersion other) {
        int cmp = Integer.compare(this.major, other.major);
        if (cmp != 0) {
            return cmp;
        }
        cmp = Integer.compare(this.minor, other.minor);
        if (cmp != 0) {
            return cmp;
        }
        return Integer.compare(this.patch, other.patch);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DbVersion that)) return false;
        return major == that.major && minor == that.minor && patch == that.patch;
    }

    @Override
    public int hashCode() {
        return Objects.hash(major, minor, patch);
    }

    @Override
    public String toString() {
        return toShortString();
    }
}
