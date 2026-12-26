package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utility for masking and stripping passwords, passphrases, and secret tokens in JDBC URLs,
 * URL parameter displays, exception messages, and logs so credentials never leak in plaintext.
 */
public final class SecretMasker {

    public static final String MASK = "******";

    private static final Pattern AUTHORITY_USERINFO = Pattern.compile(
        "(://)([^/@:?#\\s]+):([^/@?#\\s]+)@"
    );

    private static final Pattern PARAM_KV = Pattern.compile(
        "([?&;:])([a-zA-Z0-9_.-]+)=([^&;?#\\s]*)"
    );

    private static final Pattern EMBEDDED_JDBC_URL = Pattern.compile(
        "jdbc:[a-zA-Z0-9_+.-]+:[^\\s'\"<>]+"
    );

    private static final Pattern GENERIC_SECRET_KV = Pattern.compile(
        "(?i)\\b(password|passwd|pwd|passphrase|secret|access_?token|api_?key)\\s*([=:])\\s*([^\\s,;\"'&)]+)"
    );

    private SecretMasker() {
    }

    public record SanitizedUrlResult(@NotNull String sanitizedUrl,
                                     @Nullable String extractedUsername,
                                     @Nullable String extractedPassword,
                                     boolean hadSecrets) {
    }

    /**
     * Returns {@code true} if the given JDBC / URL / connection property key carries a secret value.
     */
    public static boolean isSensitiveParamKey(@Nullable String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String lower = key.trim().toLowerCase(Locale.ROOT);
        return lower.equals("pwd")
            || lower.contains("password")
            || lower.contains("passwd")
            || lower.contains("passphrase")
            || lower.contains("secret")
            || lower.contains("privatekey")
            || lower.contains("private_key")
            || lower.contains("apikey")
            || lower.contains("api_key")
            || lower.contains("accesskey")
            || lower.contains("access_key")
            || lower.contains("credential")
            || lower.endsWith("token")
            || lower.contains("auth_token");
    }

    /**
     * Masks embedded credentials inside a JDBC URL for safe display in tooltips, previews, and logs.
     */
    public static @NotNull String maskJdbcUrl(@Nullable String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) {
            return "";
        }
        String masked = AUTHORITY_USERINFO.matcher(rawUrl).replaceAll("$1$2:" + MASK + "@");
        Matcher m = PARAM_KV.matcher(masked);
        StringBuilder sb = new StringBuilder(masked.length());
        while (m.find()) {
            String sep = m.group(1);
            String key = m.group(2);
            String val = m.group(3);
            if (isSensitiveParamKey(key) && !val.isEmpty()) {
                m.appendReplacement(sb, Matcher.quoteReplacement(sep + key + "=" + MASK));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Extracts inline {@code user:password@} or {@code password=...} / {@code pwd=...} secrets from
     * a pasted JDBC URL and returns a cleaned URL safe for XML persistence.
     */
    public static @NotNull SanitizedUrlResult extractAndStripUrlSecrets(@Nullable String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return new SanitizedUrlResult("", null, null, false);
        }
        String working = rawUrl.trim();
        String extractedUser = null;
        String extractedPass = null;
        boolean hadSecrets = false;

        Matcher authMatcher = AUTHORITY_USERINFO.matcher(working);
        if (authMatcher.find()) {
            extractedUser = urlDecodeSafe(authMatcher.group(2));
            String rawPass = urlDecodeSafe(authMatcher.group(3));
            if (!MASK.equals(rawPass)) {
                extractedPass = rawPass;
            }
            hadSecrets = true;
            working = authMatcher.replaceFirst("$1");
        }

        // Strip password/pwd params cleanly while preserving delimiter structure
        int qIdx = working.indexOf('?');
        int semiIdx = working.indexOf(';');
        int paramStart = -1;
        char firstDelim = '?';
        char joinDelim = '&';
        boolean trailingSemi = false;
        if (qIdx >= 0) {
            paramStart = qIdx;
            firstDelim = '?';
            joinDelim = '&';
        } else if (semiIdx >= 0) {
            paramStart = semiIdx;
            firstDelim = ';';
            joinDelim = ';';
            trailingSemi = working.endsWith(";");
        }

        if (paramStart >= 0) {
            String base = working.substring(0, paramStart);
            String paramPart = working.substring(paramStart + 1);
            String splitRegex = firstDelim == '?' ? "&" : ";";
            String[] segments = paramPart.split(splitRegex);
            List<String> kept = new ArrayList<>(segments.length);
            for (String seg : segments) {
                if (seg.isEmpty()) {
                    continue;
                }
                int eq = seg.indexOf('=');
                if (eq > 0) {
                    String k = seg.substring(0, eq).trim();
                    String v = seg.substring(eq + 1);
                    String lowerK = k.toLowerCase(Locale.ROOT);
                    if (lowerK.equals("password") || lowerK.equals("passwd") || lowerK.equals("pwd")) {
                        String decoded = urlDecodeSafe(v);
                        if (extractedPass == null && !decoded.isEmpty() && !MASK.equals(decoded)) {
                            extractedPass = decoded;
                        }
                        hadSecrets = true;
                        continue;
                    }
                    if ((lowerK.equals("user") || lowerK.equals("username")) && extractedUser == null) {
                        String decoded = urlDecodeSafe(v);
                        if (!decoded.isEmpty()) {
                            extractedUser = decoded;
                        }
                    }
                }
                kept.add(seg);
            }
            if (hadSecrets) {
                if (kept.isEmpty()) {
                    working = base;
                } else {
                    String joined = String.join(String.valueOf(joinDelim), kept);
                    working = base + firstDelim + joined + (trailingSemi ? ";" : "");
                }
            }
        }

        return new SanitizedUrlResult(working, extractedUser, extractedPass, hadSecrets);
    }

    /**
     * Redacts any JDBC URL passwords, key=value secret tokens, and known runtime secrets
     * from an error/status message before displaying it to the user or logging it.
     */
    public static @NotNull String maskExceptionMessage(@Nullable String message,
                                                       @Nullable Collection<String> knownSecrets) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        String result = message;

        // 1. Mask embedded JDBC URLs
        Matcher urlMatcher = EMBEDDED_JDBC_URL.matcher(result);
        StringBuilder sb = new StringBuilder(result.length());
        while (urlMatcher.find()) {
            urlMatcher.appendReplacement(sb, Matcher.quoteReplacement(maskJdbcUrl(urlMatcher.group(0))));
        }
        urlMatcher.appendTail(sb);
        result = sb.toString();

        // 2. Mask generic secret key=value snippets
        result = GENERIC_SECRET_KV.matcher(result).replaceAll("$1$2" + MASK);

        // 3. Redact any known runtime secrets (longest first to prevent partial unmasking)
        if (knownSecrets != null && !knownSecrets.isEmpty()) {
            List<String> sorted = new ArrayList<>();
            for (String s : knownSecrets) {
                if (s != null && s.length() >= 3) {
                    sorted.add(s);
                }
            }
            sorted.sort(Comparator.comparingInt(String::length).reversed());
            for (String secret : sorted) {
                if (result.contains(secret)) {
                    result = result.replace(secret, MASK);
                }
            }
        }
        return result;
    }

    public static @NotNull String maskDisplayValue(@Nullable String value) {
        return (value == null || value.isEmpty()) ? "" : MASK;
    }

    private static @NotNull String urlDecodeSafe(@NotNull String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return value;
        }
    }
}
