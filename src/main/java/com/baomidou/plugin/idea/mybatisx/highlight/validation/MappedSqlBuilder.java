package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import java.util.Arrays;
import java.util.Locale;

/**
 * Builds normalized SQL while keeping a per-character offset map back to the original source text
 * so parser diagnostics can be underlined accurately in XML, Java, or Kotlin editors.
 */
public final class MappedSqlBuilder {

    private final StringBuilder sql = new StringBuilder();
    private int[] origStarts = new int[64];
    private int[] origEnds = new int[64];
    private final int sourceLength;
    private int fixedAnchorStart = -1;
    private int fixedAnchorEnd = -1;

    public MappedSqlBuilder(int sourceLength) {
        this.sourceLength = Math.max(0, sourceLength);
    }

    public int getFixedAnchorStart() {
        return fixedAnchorStart;
    }

    public int getFixedAnchorEnd() {
        return fixedAnchorEnd;
    }

    public void setFixedAnchor(int start, int end) {
        if (start < 0) {
            this.fixedAnchorStart = -1;
            this.fixedAnchorEnd = -1;
        } else {
            this.fixedAnchorStart = clamp(start);
            this.fixedAnchorEnd = Math.max(this.fixedAnchorStart, clamp(end));
        }
    }

    public int length() {
        return sql.length();
    }

    public char charAt(int index) {
        return sql.charAt(index);
    }

    public String build() {
        return sql.toString();
    }

    public boolean isBlankFrom(int start) {
        for (int i = Math.max(0, start); i < sql.length(); i++) {
            if (!Character.isWhitespace(sql.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public void appendChar(char ch, int origStart, int origEnd) {
        int idx = sql.length();
        ensureCapacity(idx + 1);
        sql.append(ch);
        if (fixedAnchorStart >= 0) {
            origStarts[idx] = fixedAnchorStart;
            origEnds[idx] = fixedAnchorEnd;
        } else {
            origStarts[idx] = clamp(origStart);
            origEnds[idx] = Math.max(origStarts[idx], clamp(origEnd));
        }
    }

    public void appendSlice(String src, int start, int end, int baseOffset) {
        int s = Math.max(0, start);
        int e = Math.min(src.length(), end);
        if (s >= e) {
            return;
        }
        ensureCapacity(sql.length() + (e - s));
        for (int i = s; i < e; i++) {
            int idx = sql.length();
            sql.append(src.charAt(i));
            if (fixedAnchorStart >= 0) {
                origStarts[idx] = fixedAnchorStart;
                origEnds[idx] = fixedAnchorEnd;
            } else {
                origStarts[idx] = clamp(baseOffset + i);
                origEnds[idx] = clamp(baseOffset + i + 1);
            }
        }
    }

    public void appendSynthetic(String text, int anchorStart, int anchorEnd) {
        if (text == null || text.isEmpty()) {
            return;
        }
        int s = fixedAnchorStart >= 0 ? fixedAnchorStart : clamp(anchorStart);
        int e = fixedAnchorStart >= 0 ? fixedAnchorEnd : Math.max(s, clamp(anchorEnd));
        ensureCapacity(sql.length() + text.length());
        for (int i = 0; i < text.length(); i++) {
            int idx = sql.length();
            sql.append(text.charAt(i));
            origStarts[idx] = s;
            origEnds[idx] = e;
        }
    }

    public void ensureWhitespaceSeparator(int origPos) {
        int len = sql.length();
        if (len > 0 && !Character.isWhitespace(sql.charAt(len - 1))) {
            appendChar(' ', origPos, origPos);
        }
    }

    /**
     * Strips leading {@code AND} / {@code OR} (or custom pipe-separated prefixOverrides) starting at {@code fromIndex}.
     */
    public void stripLeadingOverrides(int fromIndex, String[] overrides) {
        int pos = Math.max(0, fromIndex);
        while (pos < sql.length() && Character.isWhitespace(sql.charAt(pos))) {
            pos++;
        }
        if (pos >= sql.length()) {
            return;
        }
        String tailUpper = sql.substring(pos).toUpperCase(Locale.ROOT);
        for (String raw : overrides) {
            String token = raw.trim();
            if (token.isEmpty()) {
                continue;
            }
            String tokenUpper = token.toUpperCase(Locale.ROOT);
            if (!tailUpper.startsWith(tokenUpper)) {
                continue;
            }
            int end = pos + tokenUpper.length();
            boolean endsWithAlphaNum = Character.isLetterOrDigit(tokenUpper.charAt(tokenUpper.length() - 1));
            if (endsWithAlphaNum && end < sql.length() && isWordChar(sql.charAt(end))) {
                continue;
            }
            deleteRange(pos, end);
            return;
        }
    }

    /**
     * Strips trailing comma (or custom pipe-separated suffixOverrides) ending before current buffer length.
     */
    public void stripTrailingOverrides(int minIndex, String[] overrides) {
        int end = sql.length();
        while (end > minIndex && Character.isWhitespace(sql.charAt(end - 1))) {
            end--;
        }
        if (end <= minIndex) {
            return;
        }
        String windowUpper = sql.substring(minIndex, end).toUpperCase(Locale.ROOT);
        for (String raw : overrides) {
            String token = raw.trim();
            if (token.isEmpty()) {
                continue;
            }
            String tokenUpper = token.toUpperCase(Locale.ROOT);
            if (!windowUpper.endsWith(tokenUpper)) {
                continue;
            }
            int start = end - tokenUpper.length();
            boolean startsWithAlphaNum = Character.isLetterOrDigit(tokenUpper.charAt(0));
            if (startsWithAlphaNum && start > minIndex && isWordChar(sql.charAt(start - 1))) {
                continue;
            }
            deleteRange(start, end);
            return;
        }
    }

    public String lastWordUpper() {
        int end = sql.length();
        while (end > 0 && Character.isWhitespace(sql.charAt(end - 1))) {
            end--;
        }
        int start = end;
        while (start > 0 && isWordChar(sql.charAt(start - 1))) {
            start--;
        }
        if (start == end) {
            return "";
        }
        return sql.substring(start, end).toUpperCase(Locale.ROOT);
    }

    /**
     * Converts a 1-based (line, column) from Druid into a 0-based offset inside the normalized SQL string.
     */
    public int lineColToOffset(int line, int column) {
        int targetLine = Math.max(1, line);
        int targetCol = Math.max(1, column);
        int curLine = 1;
        int i = 0;
        int len = sql.length();
        while (i < len && curLine < targetLine) {
            char c = sql.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && sql.charAt(i + 1) == '\n') {
                    i++;
                }
                curLine++;
            } else if (c == '\n') {
                curLine++;
            }
            i++;
        }
        int lineStart = i;
        int lineEnd = lineStart;
        while (lineEnd < len && sql.charAt(lineEnd) != '\n' && sql.charAt(lineEnd) != '\r') {
            lineEnd++;
        }
        int offset = lineStart + (targetCol - 1);
        return Math.max(lineStart, Math.min(offset, lineEnd));
    }

    /**
     * Maps a normalized offset range {@code [normStart, normEnd)} back to the original source range.
     */
    public int[] toOriginalRange(int normStart, int normEnd) {
        int len = sql.length();
        if (len == 0 || sourceLength == 0) {
            return new int[]{0, 0};
        }
        int s = Math.max(0, Math.min(normStart, len - 1));
        int e = Math.max(s + 1, Math.min(normEnd, len));
        int minOrig = Integer.MAX_VALUE;
        int maxOrig = -1;
        for (int i = s; i < e; i++) {
            if (origStarts[i] < minOrig) {
                minOrig = origStarts[i];
            }
            if (origEnds[i] > maxOrig) {
                maxOrig = origEnds[i];
            }
        }
        if (minOrig == Integer.MAX_VALUE || maxOrig < 0) {
            return new int[]{0, Math.min(1, sourceLength)};
        }
        minOrig = clamp(minOrig);
        maxOrig = clamp(maxOrig);
        if (maxOrig <= minOrig) {
            if (minOrig < sourceLength) {
                maxOrig = minOrig + 1;
            } else if (minOrig > 0) {
                minOrig = sourceLength - 1;
                maxOrig = sourceLength;
            }
        }
        return new int[]{minOrig, maxOrig};
    }

    /**
     * Expands a single normalized position into a sensible token span for highlighting.
     */
    public int[] expandTokenSpan(int normPos) {
        int len = sql.length();
        if (len == 0) {
            return new int[]{0, 0};
        }
        int p = Math.max(0, Math.min(normPos, len - 1));
        if (isWordChar(sql.charAt(p))) {
            int start = p;
            int end = p + 1;
            while (start > 0 && isWordChar(sql.charAt(start - 1))) {
                start--;
            }
            while (end < len && isWordChar(sql.charAt(end))) {
                end++;
            }
            return new int[]{start, end};
        }
        // If pointing at whitespace/newline, backtrack to the previous non-whitespace char and expand its token
        // (Druid's error `pos` often points right after the offending token).
        if (Character.isWhitespace(sql.charAt(p))) {
            int prev = p - 1;
            while (prev >= 0 && Character.isWhitespace(sql.charAt(prev))) {
                prev--;
            }
            if (prev >= 0) {
                if (isWordChar(sql.charAt(prev))) {
                    int start = prev;
                    int end = prev + 1;
                    while (start > 0 && isWordChar(sql.charAt(start - 1))) {
                        start--;
                    }
                    while (end < len && isWordChar(sql.charAt(end))) {
                        end++;
                    }
                    return new int[]{start, end};
                }
                return new int[]{prev, prev + 1};
            }
        }
        return new int[]{p, Math.min(p + 1, len)};
    }

    /**
     * Replaces {@code [start, end)} inside the normalized buffer with {@code replacement}, mapping
     * every replacement character back to the original source span covered by the replaced slice.
     */
    public void replaceRange(int start, int end, String replacement) {
        int s = Math.max(0, Math.min(start, sql.length()));
        int e = Math.max(s, Math.min(end, sql.length()));
        int minOrig = Integer.MAX_VALUE;
        int maxOrig = -1;
        for (int i = s; i < e; i++) {
            if (origStarts[i] < minOrig) {
                minOrig = origStarts[i];
            }
            if (origEnds[i] > maxOrig) {
                maxOrig = origEnds[i];
            }
        }
        int anchorStart = minOrig == Integer.MAX_VALUE ? 0 : clamp(minOrig);
        int anchorEnd = maxOrig < 0 ? anchorStart : Math.max(anchorStart, clamp(maxOrig));
        String rep = replacement == null ? "" : replacement;
        int oldLen = sql.length();
        int removed = e - s;
        int added = rep.length();
        int newLen = oldLen - removed + added;
        ensureCapacity(newLen);
        sql.replace(s, e, rep);
        if (oldLen - e > 0 && added != removed) {
            System.arraycopy(origStarts, e, origStarts, s + added, oldLen - e);
            System.arraycopy(origEnds, e, origEnds, s + added, oldLen - e);
        }
        for (int i = 0; i < added; i++) {
            origStarts[s + i] = anchorStart;
            origEnds[s + i] = anchorEnd;
        }
    }

    private void deleteRange(int start, int end) {
        int count = end - start;
        if (count <= 0) {
            return;
        }
        int len = sql.length();
        sql.delete(start, end);
        System.arraycopy(origStarts, end, origStarts, start, len - end);
        System.arraycopy(origEnds, end, origEnds, start, len - end);
    }

    private void ensureCapacity(int minCapacity) {
        if (minCapacity <= origStarts.length) {
            return;
        }
        int newCapacity = Math.max(minCapacity, origStarts.length * 2);
        origStarts = Arrays.copyOf(origStarts, newCapacity);
        origEnds = Arrays.copyOf(origEnds, newCapacity);
    }

    private int clamp(int offset) {
        if (offset < 0) {
            return 0;
        }
        return Math.min(offset, sourceLength);
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }
}
