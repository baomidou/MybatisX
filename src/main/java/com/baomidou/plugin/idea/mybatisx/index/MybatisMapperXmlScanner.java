package com.baomidou.plugin.idea.mybatisx.index;

import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 面向 MyBatis Mapper XML 与 Java/Kotlin Mapper 源码的零 PSI/零 DOM 轻量字符流扫描器。
 * <p>
 * 1. 供 {@link MybatisMapperXmlIndex} 在建索引期间直接从文本提取 namespace 与直接子语句 id；
 * 2. 供 Dumb Mode 降级跳转期间核验目标文件并定位精确字符偏移，避免任何索引或 AST 依赖。
 */
public final class MybatisMapperXmlScanner {

    private MybatisMapperXmlScanner() {
    }

    public static final class ScanResult {
        @NotNull
        private final String canonicalNamespace;
        @NotNull
        private final Set<String> statementIds;
        private final int mapperTagOffset;

        public ScanResult(@NotNull String canonicalNamespace,
                          @NotNull Set<String> statementIds,
                          int mapperTagOffset) {
            this.canonicalNamespace = canonicalNamespace;
            this.statementIds = statementIds.isEmpty()
                ? Collections.emptySet()
                : Collections.unmodifiableSet(statementIds);
            this.mapperTagOffset = mapperTagOffset;
        }

        @NotNull
        public String getCanonicalNamespace() {
            return canonicalNamespace;
        }

        @NotNull
        public Set<String> getStatementIds() {
            return statementIds;
        }

        public int getMapperTagOffset() {
            return mapperTagOffset;
        }
    }

    /**
     * 扫描 Mapper XML 文本；非 {@code <mapper>} 根标签或缺少有效 namespace 时立即返回 {@code null}。
     */
    @Nullable
    public static ScanResult scan(@NotNull CharSequence content) {
        return scanInternal(content, null, null);
    }

    /**
     * 查找 {@code <mapper>} 根标签的字符偏移，未找到返回 -1。
     */
    public static int findMapperTagOffset(@NotNull CharSequence content) {
        ScanResult result = scanInternal(content, null, null);
        return result != null ? result.getMapperTagOffset() : -1;
    }

    /**
     * 查找根标签直接子语句 {@code <select|insert|update|delete id="targetId">} 的字符偏移，未找到返回 -1。
     */
    public static int findStatementTagOffset(@NotNull CharSequence content, @NotNull String targetId) {
        if (targetId.isEmpty()) {
            return -1;
        }
        int[] holder = new int[]{-1};
        scanInternal(content, targetId, holder);
        return holder[0];
    }

    @Nullable
    private static ScanResult scanInternal(@NotNull CharSequence content,
                                           @Nullable String targetStatementId,
                                           int @Nullable [] targetOffsetHolder) {
        int len = content.length();
        int pos = 0;
        if (pos < len && content.charAt(pos) == '\uFEFF') {
            pos++;
        }

        // 跳过 XML 声明、注释、DOCTYPE，定位第一个根开始标签
        int rootTagStart = -1;
        while (pos < len) {
            pos = skipWhitespace(content, pos, len);
            if (pos >= len) {
                return null;
            }
            if (content.charAt(pos) != '<') {
                int nextLt = indexOfChar(content, '<', pos, len);
                if (nextLt < 0) {
                    return null;
                }
                pos = nextLt;
            }
            if (startsWith(content, pos, len, "<?")) {
                pos = skipUntil(content, pos + 2, len, "?>");
            } else if (startsWith(content, pos, len, "<!--")) {
                pos = skipUntil(content, pos + 4, len, "-->");
            } else if (startsWithIgnoreCase(content, pos, len, "<!DOCTYPE")) {
                pos = skipDoctype(content, pos + 9, len);
            } else if (startsWith(content, pos, len, "<!")) {
                pos = skipDeclaration(content, pos + 2, len);
            } else if (pos + 1 < len && content.charAt(pos + 1) == '/') {
                return null;
            } else {
                rootTagStart = pos;
                break;
            }
        }

        if (rootTagStart < 0) {
            return null;
        }

        int nameStart = rootTagStart + 1;
        int nameEnd = readTagNameEnd(content, nameStart, len);
        if (nameEnd <= nameStart || !regionEquals(content, nameStart, nameEnd, "mapper")) {
            return null;
        }

        TagHeader rootHeader = parseTagHeader(content, nameEnd, len, "namespace");
        if (rootHeader == null) {
            return null;
        }
        String canonicalNs = MapperNamespace.of(rootHeader.attrValue).getCanonicalName();
        if (canonicalNs.isEmpty()) {
            return null;
        }

        if (rootHeader.selfClosing) {
            return new ScanResult(canonicalNs, Collections.emptySet(), nameStart);
        }

        Set<String> statementIds = targetStatementId == null ? new LinkedHashSet<>() : Collections.emptySet();
        int depth = 1;
        pos = rootHeader.nextPos;

        while (pos < len && depth > 0) {
            int lt = indexOfChar(content, '<', pos, len);
            if (lt < 0 || lt + 1 >= len) {
                break;
            }
            char next = content.charAt(lt + 1);
            if (next == '!') {
                if (startsWith(content, lt, len, "<!--")) {
                    pos = skipUntil(content, lt + 4, len, "-->");
                } else if (startsWith(content, lt, len, "<![CDATA[")) {
                    pos = skipUntil(content, lt + 9, len, "]]>");
                } else {
                    pos = skipDeclaration(content, lt + 2, len);
                }
                continue;
            }
            if (next == '?') {
                pos = skipUntil(content, lt + 2, len, "?>");
                continue;
            }
            if (next == '/') {
                int gt = indexOfChar(content, '>', lt + 2, len);
                if (gt < 0) {
                    break;
                }
                depth--;
                pos = gt + 1;
                continue;
            }

            int childNameStart = lt + 1;
            int childNameEnd = readTagNameEnd(content, childNameStart, len);
            if (childNameEnd <= childNameStart) {
                pos = lt + 1;
                continue;
            }

            boolean isDirectStatement = depth == 1 && isStatementTagName(content, childNameStart, childNameEnd);
            TagHeader header = parseTagHeader(content, childNameEnd, len, isDirectStatement ? "id" : null);
            if (header == null) {
                break;
            }
            if (isDirectStatement && header.attrValue != null) {
                String trimmedId = header.attrValue.trim();
                if (!trimmedId.isEmpty()) {
                    if (targetStatementId != null) {
                        if (targetStatementId.equals(trimmedId)) {
                            if (targetOffsetHolder != null) {
                                targetOffsetHolder[0] = childNameStart;
                            }
                            return new ScanResult(canonicalNs, Collections.emptySet(), nameStart);
                        }
                    } else {
                        statementIds.add(trimmedId);
                    }
                }
            }
            if (!header.selfClosing) {
                depth++;
            }
            pos = header.nextPos;
        }

        return new ScanResult(canonicalNs, statementIds, nameStart);
    }

    /**
     * 在 Java/Kotlin 源码文本中查找接口/类声明标识符偏移（跳过注释与字符串字面量）。
     */
    public static int findJavaOrKotlinTypeOffset(@NotNull CharSequence content, @NotNull String simpleName) {
        if (simpleName.isEmpty()) {
            return -1;
        }
        int len = content.length();
        int i = 0;
        boolean expectTypeName = false;
        while (i < len) {
            int skipped = skipCodeCommentOrString(content, i, len);
            if (skipped > i) {
                i = skipped;
                continue;
            }
            char c = content.charAt(i);
            if (Character.isJavaIdentifierStart(c)) {
                int start = i;
                i++;
                while (i < len && Character.isJavaIdentifierPart(content.charAt(i))) {
                    i++;
                }
                if (expectTypeName) {
                    if (regionEquals(content, start, i, simpleName)) {
                        return start;
                    }
                    expectTypeName = false;
                } else if (regionEquals(content, start, i, "interface") || regionEquals(content, start, i, "class")) {
                    expectTypeName = true;
                }
                continue;
            }
            if (!Character.isWhitespace(c)) {
                expectTypeName = false;
            }
            i++;
        }
        return -1;
    }

    /**
     * 在 Java/Kotlin Mapper 源码文本中查找方法声明标识符偏移（跳过注释与字符串字面量）。
     */
    public static int findJavaOrKotlinMethodOffset(@NotNull CharSequence content, @NotNull String methodName) {
        if (methodName.isEmpty()) {
            return -1;
        }
        int len = content.length();
        int i = 0;
        char lastNonWsChar = 0;
        String lastWord = "";
        while (i < len) {
            int skipped = skipCodeCommentOrString(content, i, len);
            if (skipped > i) {
                i = skipped;
                continue;
            }
            char c = content.charAt(i);
            if (Character.isJavaIdentifierStart(c)) {
                int start = i;
                i++;
                while (i < len && Character.isJavaIdentifierPart(content.charAt(i))) {
                    i++;
                }
                if (regionEquals(content, start, i, methodName)
                    && lastNonWsChar != '.'
                    && !isNonMethodPrecedingKeyword(lastWord)) {
                    int afterWs = skipWhitespace(content, i, len);
                    if (afterWs < len && content.charAt(afterWs) == '(') {
                        return start;
                    }
                }
                lastWord = content.subSequence(start, i).toString();
                lastNonWsChar = content.charAt(i - 1);
                continue;
            }
            if (!Character.isWhitespace(c)) {
                lastNonWsChar = c;
                lastWord = "";
            }
            i++;
        }
        return -1;
    }

    private static boolean isNonMethodPrecedingKeyword(@NotNull String word) {
        return "new".equals(word)
            || "return".equals(word)
            || "throw".equals(word)
            || "if".equals(word)
            || "for".equals(word)
            || "while".equals(word)
            || "switch".equals(word)
            || "catch".equals(word)
            || "package".equals(word)
            || "import".equals(word);
    }

    private static int skipCodeCommentOrString(@NotNull CharSequence content, int pos, int len) {
        char c = content.charAt(pos);
        if (c == '/' && pos + 1 < len) {
            char next = content.charAt(pos + 1);
            if (next == '/') {
                int nl = indexOfChar(content, '\n', pos + 2, len);
                return nl < 0 ? len : nl + 1;
            }
            if (next == '*') {
                return skipUntil(content, pos + 2, len, "*/");
            }
        }
        if (c == '"') {
            if (startsWith(content, pos, len, "\"\"\"")) {
                return skipUntil(content, pos + 3, len, "\"\"\"");
            }
            int i = pos + 1;
            while (i < len) {
                char ch = content.charAt(i);
                if (ch == '\\') {
                    i += 2;
                    continue;
                }
                if (ch == '"' || ch == '\n') {
                    return i + 1;
                }
                i++;
            }
            return len;
        }
        if (c == '\'') {
            int i = pos + 1;
            while (i < len) {
                char ch = content.charAt(i);
                if (ch == '\\') {
                    i += 2;
                    continue;
                }
                if (ch == '\'' || ch == '\n') {
                    return i + 1;
                }
                i++;
            }
            return len;
        }
        return pos;
    }

    private static boolean isStatementTagName(@NotNull CharSequence content, int start, int end) {
        int length = end - start;
        if (length != 6) {
            return false;
        }
        return regionEquals(content, start, end, "select")
            || regionEquals(content, start, end, "insert")
            || regionEquals(content, start, end, "update")
            || regionEquals(content, start, end, "delete");
    }

    private static final class TagHeader {
        final int nextPos;
        final boolean selfClosing;
        @Nullable
        final String attrValue;

        TagHeader(int nextPos, boolean selfClosing, @Nullable String attrValue) {
            this.nextPos = nextPos;
            this.selfClosing = selfClosing;
            this.attrValue = attrValue;
        }
    }

    /**
     * 解析开始标签头部属性直到未加引号的 {@code >} 或 {@code />}。
     * 严格跳过单/双引号内部字符，确保 {@code <if test="a > 0">} 不会提前截断标签。
     */
    @Nullable
    private static TagHeader parseTagHeader(@NotNull CharSequence content,
                                            int pos,
                                            int len,
                                            @Nullable String wantedAttrName) {
        String foundValue = null;
        while (pos < len) {
            pos = skipWhitespace(content, pos, len);
            if (pos >= len) {
                return null;
            }
            char c = content.charAt(pos);
            if (c == '>') {
                return new TagHeader(pos + 1, false, foundValue);
            }
            if (c == '/' && pos + 1 < len && content.charAt(pos + 1) == '>') {
                return new TagHeader(pos + 2, true, foundValue);
            }
            if (c == '"' || c == '\'') {
                pos = skipQuoted(content, pos, len, c);
                continue;
            }

            int attrNameStart = pos;
            while (pos < len) {
                char ch = content.charAt(pos);
                if (Character.isWhitespace(ch) || ch == '=' || ch == '>' || ch == '/' || ch == '"' || ch == '\'') {
                    break;
                }
                pos++;
            }
            int attrNameEnd = pos;
            if (attrNameEnd == attrNameStart) {
                pos++;
                continue;
            }

            boolean matchAttr = wantedAttrName != null
                && foundValue == null
                && regionEquals(content, attrNameStart, attrNameEnd, wantedAttrName);

            pos = skipWhitespace(content, pos, len);
            if (pos < len && content.charAt(pos) == '=') {
                pos++;
                pos = skipWhitespace(content, pos, len);
                if (pos < len) {
                    char quote = content.charAt(pos);
                    if (quote == '"' || quote == '\'') {
                        int valStart = pos + 1;
                        int valEnd = indexOfChar(content, quote, valStart, len);
                        if (valEnd < 0) {
                            return null;
                        }
                        if (matchAttr) {
                            foundValue = content.subSequence(valStart, valEnd).toString();
                        }
                        pos = valEnd + 1;
                    } else {
                        int valStart = pos;
                        while (pos < len) {
                            char ch = content.charAt(pos);
                            if (Character.isWhitespace(ch) || ch == '>' || ch == '/') {
                                break;
                            }
                            pos++;
                        }
                        if (matchAttr) {
                            foundValue = content.subSequence(valStart, pos).toString();
                        }
                    }
                }
            }
        }
        return null;
    }

    private static int readTagNameEnd(@NotNull CharSequence content, int start, int len) {
        int pos = start;
        while (pos < len) {
            char c = content.charAt(pos);
            if (Character.isWhitespace(c) || c == '>' || c == '/' || c == '<') {
                break;
            }
            pos++;
        }
        return pos;
    }

    private static int skipDoctype(@NotNull CharSequence content, int pos, int len) {
        int bracketDepth = 0;
        while (pos < len) {
            char c = content.charAt(pos);
            if (c == '"' || c == '\'') {
                pos = skipQuoted(content, pos, len, c);
                continue;
            }
            if (c == '[') {
                bracketDepth++;
            } else if (c == ']' && bracketDepth > 0) {
                bracketDepth--;
            } else if (c == '>' && bracketDepth == 0) {
                return pos + 1;
            }
            pos++;
        }
        return len;
    }

    private static int skipDeclaration(@NotNull CharSequence content, int pos, int len) {
        while (pos < len) {
            char c = content.charAt(pos);
            if (c == '"' || c == '\'') {
                pos = skipQuoted(content, pos, len, c);
                continue;
            }
            if (c == '>') {
                return pos + 1;
            }
            pos++;
        }
        return len;
    }

    private static int skipQuoted(@NotNull CharSequence content, int quotePos, int len, char quote) {
        int end = indexOfChar(content, quote, quotePos + 1, len);
        return end < 0 ? len : end + 1;
    }

    private static int skipWhitespace(@NotNull CharSequence content, int pos, int len) {
        while (pos < len && Character.isWhitespace(content.charAt(pos))) {
            pos++;
        }
        return pos;
    }

    private static int indexOfChar(@NotNull CharSequence content, char target, int from, int len) {
        for (int i = from; i < len; i++) {
            if (content.charAt(i) == target) {
                return i;
            }
        }
        return -1;
    }

    private static int skipUntil(@NotNull CharSequence content, int from, int len, @NotNull String endMarker) {
        int markerLen = endMarker.length();
        char first = endMarker.charAt(0);
        int limit = len - markerLen;
        for (int i = from; i <= limit; i++) {
            if (content.charAt(i) == first && startsWith(content, i, len, endMarker)) {
                return i + markerLen;
            }
        }
        return len;
    }

    private static boolean startsWith(@NotNull CharSequence content, int pos, int len, @NotNull String prefix) {
        int pLen = prefix.length();
        if (pos + pLen > len) {
            return false;
        }
        for (int i = 0; i < pLen; i++) {
            if (content.charAt(pos + i) != prefix.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsWithIgnoreCase(@NotNull CharSequence content, int pos, int len, @NotNull String prefix) {
        int pLen = prefix.length();
        if (pos + pLen > len) {
            return false;
        }
        for (int i = 0; i < pLen; i++) {
            char a = content.charAt(pos + i);
            char b = prefix.charAt(i);
            if (a != b && Character.toUpperCase(a) != Character.toUpperCase(b)) {
                return false;
            }
        }
        return true;
    }

    private static boolean regionEquals(@NotNull CharSequence content, int start, int end, @NotNull String expected) {
        int length = end - start;
        if (length != expected.length()) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            if (content.charAt(start + i) != expected.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
