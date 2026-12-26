package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure Java, quote-aware character-level scanner that locates unescaped XML special symbols
 * ({@code <}, {@code >}, {@code &}, and compound SQL operators such as {@code <=}, {@code >=},
 * {@code <>}, {@code <=>}, {@code ->}, {@code ->>}, {@code <<}, {@code >>}, {@code &&})
 * outside CDATA sections and XML comments inside MyBatis Mapper XML SQL statements.
 * <p>
 * Operating directly on source text ensures bare {@code <} characters are still reported accurately
 * even when they break IntelliJ's XML PSI tree into {@code PsiErrorElement} fragments.
 */
public final class MapperXmlUnescapedSymbolScanner {

    private static final Set<String> KNOWN_INNER_TAGS = buildKnownInnerTags();
    private static final int MAX_ENTITY_LENGTH = 32;

    private MapperXmlUnescapedSymbolScanner() {
    }

    private static Set<String> buildKnownInnerTags() {
        Set<String> tags = new HashSet<>(MybatisXmlScanner.DYNAMIC_TAGS);
        tags.add("property");
        tags.add("script");
        return Set.copyOf(tags);
    }

    /**
     * Represents a single unescaped symbol or compound SQL operator found outside CDATA.
     */
    public record UnescapedSymbol(
        int startOffset,
        int endOffset,
        @NotNull String symbol,
        @NotNull String entityReplacement,
        @NotNull String cdataReplacement
    ) {
    }

    /**
     * Scans a full MyBatis Mapper XML document and returns unescaped symbols inside statement tags
     * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>}).
     */
    public static @NotNull List<UnescapedSymbol> scanMapperXml(@Nullable String xml) {
        if (xml == null || xml.isEmpty()) {
            return List.of();
        }
        List<UnescapedSymbol> results = new ArrayList<>();
        int len = xml.length();
        int pos = 0;

        while (pos < len) {
            int lt = xml.indexOf('<', pos);
            if (lt < 0) {
                break;
            }
            if (xml.startsWith("<!--", lt)) {
                int end = xml.indexOf("-->", lt + 4);
                pos = end < 0 ? len : end + 3;
                continue;
            }
            if (xml.startsWith("<![CDATA[", lt)) {
                int end = xml.indexOf("]]>", lt + 9);
                pos = end < 0 ? len : end + 3;
                continue;
            }
            if (xml.startsWith("<?", lt)) {
                int end = xml.indexOf("?>", lt + 2);
                pos = end < 0 ? len : end + 2;
                continue;
            }
            if (xml.startsWith("<!", lt)) {
                int gt = findDeclarationEnd(xml, lt);
                pos = gt < 0 ? len : gt + 1;
                continue;
            }

            String tagName = readTagName(xml, lt + 1);
            if (tagName != null && MybatisXmlScanner.STATEMENT_TAGS.contains(tagName.toLowerCase(Locale.ROOT))) {
                int nameEnd = lt + 1 + tagName.length();
                if (isTagNameBoundary(xml, nameEnd)) {
                    int gt = findTagEnd(xml, lt);
                    if (gt < 0) {
                        break;
                    }
                    if (isSelfClosingTag(xml, lt, gt)) {
                        pos = gt + 1;
                        continue;
                    }
                    String lowerTag = tagName.toLowerCase(Locale.ROOT);
                    int bodyStart = gt + 1;
                    int[] bodyEndAndNext = findStatementClose(xml, bodyStart, lowerTag);
                    int bodyEnd = bodyEndAndNext[0];
                    scanRange(xml, bodyStart, bodyEnd, results);
                    pos = bodyEndAndNext[1];
                    continue;
                }
            }
            int gt = findTagEnd(xml, lt);
            pos = gt < 0 ? lt + 1 : gt + 1;
        }
        return results;
    }

    /**
     * Scans a standalone MyBatis SQL statement body (without outer {@code <select>...</select>} tags).
     */
    public static @NotNull List<UnescapedSymbol> scanStatementBody(@Nullable String body) {
        if (body == null || body.isEmpty()) {
            return List.of();
        }
        List<UnescapedSymbol> results = new ArrayList<>();
        scanRange(body, 0, body.length(), results);
        return results;
    }

    private static void scanRange(@NotNull String src,
                                  int start,
                                  int end,
                                  @NotNull List<UnescapedSymbol> out) {
        int pos = start;
        while (pos < end) {
            char c = src.charAt(pos);
            if (c == '<') {
                if (src.startsWith("<!--", pos)) {
                    int close = src.indexOf("-->", pos + 4);
                    pos = (close < 0 || close + 3 > end) ? end : close + 3;
                    continue;
                }
                if (src.startsWith("<![CDATA[", pos)) {
                    int close = src.indexOf("]]>", pos + 9);
                    pos = (close < 0 || close + 3 > end) ? end : close + 3;
                    continue;
                }
                if (src.startsWith("<?", pos)) {
                    int close = src.indexOf("?>", pos + 2);
                    pos = (close < 0 || close + 2 > end) ? end : close + 2;
                    continue;
                }
                if (pos + 1 < end && src.charAt(pos + 1) == '/') {
                    int tagEnd = matchKnownClosingTag(src, pos, end);
                    if (tagEnd >= 0) {
                        pos = tagEnd;
                        continue;
                    }
                } else {
                    int tagEnd = matchKnownOpeningTag(src, pos, end);
                    if (tagEnd >= 0) {
                        pos = tagEnd;
                        continue;
                    }
                }
                pos = emitLtOperator(src, pos, end, out);
                continue;
            }
            if (c == '-' && pos + 1 < end && src.charAt(pos + 1) == '>') {
                if (pos + 2 < end && src.charAt(pos + 2) == '>') {
                    out.add(new UnescapedSymbol(pos, pos + 3, "->>", "-&gt;&gt;", "<![CDATA[->>]]>"));
                    pos += 3;
                } else {
                    out.add(new UnescapedSymbol(pos, pos + 2, "->", "-&gt;", "<![CDATA[->]]>"));
                    pos += 2;
                }
                continue;
            }
            if (c == '>') {
                if (pos + 1 < end && src.charAt(pos + 1) == '>') {
                    out.add(new UnescapedSymbol(pos, pos + 2, ">>", "&gt;&gt;", "<![CDATA[>>]]>"));
                    pos += 2;
                } else if (pos + 1 < end && src.charAt(pos + 1) == '=') {
                    out.add(new UnescapedSymbol(pos, pos + 2, ">=", "&gt;=", "<![CDATA[>=]]>"));
                    pos += 2;
                } else {
                    out.add(new UnescapedSymbol(pos, pos + 1, ">", "&gt;", "<![CDATA[>]]>"));
                    pos += 1;
                }
                continue;
            }
            if (c == '&') {
                int entityEnd = matchXmlEntityRef(src, pos, end);
                if (entityEnd >= 0) {
                    pos = entityEnd;
                    continue;
                }
                if (pos + 1 < end && src.charAt(pos + 1) == '&') {
                    out.add(new UnescapedSymbol(pos, pos + 2, "&&", "&amp;&amp;", "<![CDATA[&&]]>"));
                    pos += 2;
                } else {
                    out.add(new UnescapedSymbol(pos, pos + 1, "&", "&amp;", "<![CDATA[&]]>"));
                    pos += 1;
                }
                continue;
            }
            pos++;
        }
    }

    private static int emitLtOperator(@NotNull String src,
                                      int pos,
                                      int end,
                                      @NotNull List<UnescapedSymbol> out) {
        if (pos + 2 < end && src.charAt(pos + 1) == '=' && src.charAt(pos + 2) == '>') {
            out.add(new UnescapedSymbol(pos, pos + 3, "<=>", "&lt;=&gt;", "<![CDATA[<=>]]>"));
            return pos + 3;
        }
        if (pos + 1 < end) {
            char next = src.charAt(pos + 1);
            if (next == '<') {
                out.add(new UnescapedSymbol(pos, pos + 2, "<<", "&lt;&lt;", "<![CDATA[<<]]>"));
                return pos + 2;
            }
            if (next == '>') {
                out.add(new UnescapedSymbol(pos, pos + 2, "<>", "&lt;&gt;", "<![CDATA[<>]]>"));
                return pos + 2;
            }
            if (next == '=') {
                out.add(new UnescapedSymbol(pos, pos + 2, "<=", "&lt;=", "<![CDATA[<=]]>"));
                return pos + 2;
            }
        }
        out.add(new UnescapedSymbol(pos, pos + 1, "<", "&lt;", "<![CDATA[<]]>"));
        return pos + 1;
    }

    private static int matchKnownOpeningTag(@NotNull String src, int lt, int end) {
        String tagName = readTagName(src, lt + 1, end);
        if (tagName == null) {
            return -1;
        }
        String lower = tagName.toLowerCase(Locale.ROOT);
        if (!KNOWN_INNER_TAGS.contains(lower)) {
            return -1;
        }
        int nameEnd = lt + 1 + tagName.length();
        if (nameEnd >= end || !isTagNameBoundaryChar(src.charAt(nameEnd))) {
            return -1;
        }
        int gt = findTagEnd(src, lt, end);
        return gt < 0 ? -1 : gt + 1;
    }

    private static int matchKnownClosingTag(@NotNull String src, int lt, int end) {
        String tagName = readTagName(src, lt + 2, end);
        if (tagName == null) {
            return -1;
        }
        String lower = tagName.toLowerCase(Locale.ROOT);
        if (!KNOWN_INNER_TAGS.contains(lower)) {
            return -1;
        }
        int p = lt + 2 + tagName.length();
        while (p < end && Character.isWhitespace(src.charAt(p))) {
            p++;
        }
        if (p < end && src.charAt(p) == '>') {
            return p + 1;
        }
        return -1;
    }

    /**
     * Matches valid XML entity references ({@code &lt;}, {@code &amp;}, {@code &#60;}, {@code &#x3C;},
     * or named entities matching {@code &[A-Za-z_][A-Za-z0-9_.-]*;}). Returns end offset (exclusive), or -1.
     */
    private static int matchXmlEntityRef(@NotNull String src, int amp, int end) {
        int limit = Math.min(end, amp + MAX_ENTITY_LENGTH + 2);
        int p = amp + 1;
        if (p >= limit) {
            return -1;
        }
        if (src.charAt(p) == '#') {
            p++;
            if (p >= limit) {
                return -1;
            }
            boolean hex = src.charAt(p) == 'x' || src.charAt(p) == 'X';
            if (hex) {
                p++;
            }
            int digitsStart = p;
            while (p < limit && src.charAt(p) != ';') {
                char ch = src.charAt(p);
                boolean validDigit = hex
                    ? ((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F'))
                    : (ch >= '0' && ch <= '9');
                if (!validDigit) {
                    return -1;
                }
                p++;
            }
            return (p > digitsStart && p < limit && src.charAt(p) == ';') ? p + 1 : -1;
        }
        char first = src.charAt(p);
        if (!isXmlNameStart(first)) {
            return -1;
        }
        p++;
        while (p < limit && src.charAt(p) != ';') {
            if (!isXmlNameChar(src.charAt(p))) {
                return -1;
            }
            p++;
        }
        return (p < limit && src.charAt(p) == ';') ? p + 1 : -1;
    }

    private static int[] findStatementClose(@NotNull String src, int bodyStart, @NotNull String lowerTag) {
        int len = src.length();
        int pos = bodyStart;
        while (pos < len) {
            int lt = src.indexOf('<', pos);
            if (lt < 0) {
                break;
            }
            if (src.startsWith("<!--", lt)) {
                int close = src.indexOf("-->", lt + 4);
                pos = close < 0 ? len : close + 3;
                continue;
            }
            if (src.startsWith("<![CDATA[", lt)) {
                int close = src.indexOf("]]>", lt + 9);
                pos = close < 0 ? len : close + 3;
                continue;
            }
            if (src.startsWith("<?", lt)) {
                int close = src.indexOf("?>", lt + 2);
                pos = close < 0 ? len : close + 2;
                continue;
            }
            if (lt + 1 < len && src.charAt(lt + 1) == '/') {
                String closeName = readTagName(src, lt + 2, len);
                if (closeName != null && closeName.toLowerCase(Locale.ROOT).equals(lowerTag)) {
                    int p = lt + 2 + closeName.length();
                    while (p < len && Character.isWhitespace(src.charAt(p))) {
                        p++;
                    }
                    if (p < len && src.charAt(p) == '>') {
                        return new int[]{lt, p + 1};
                    }
                }
            }
            pos = lt + 1;
        }
        return new int[]{len, len};
    }

    private static int findDeclarationEnd(@NotNull String src, int start) {
        int len = src.length();
        char quote = 0;
        int bracketDepth = 0;
        for (int i = start + 2; i < len; i++) {
            char c = src.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '[') {
                bracketDepth++;
            } else if (c == ']' && bracketDepth > 0) {
                bracketDepth--;
            } else if (c == '>' && bracketDepth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static int findTagEnd(@NotNull String src, int start) {
        return findTagEnd(src, start, src.length());
    }

    private static int findTagEnd(@NotNull String src, int start, int end) {
        char quote = 0;
        for (int i = start + 1; i < end; i++) {
            char c = src.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else {
                if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '>') {
                    return i;
                }
            }
        }
        return -1;
    }

    private static @Nullable String readTagName(@NotNull String src, int nameStart) {
        return readTagName(src, nameStart, src.length());
    }

    private static @Nullable String readTagName(@NotNull String src, int nameStart, int end) {
        if (nameStart >= end || !isXmlNameStart(src.charAt(nameStart))) {
            return null;
        }
        int p = nameStart + 1;
        while (p < end && isXmlNameChar(src.charAt(p))) {
            p++;
        }
        return src.substring(nameStart, p);
    }

    private static boolean isTagNameBoundary(@NotNull String src, int index) {
        return index < src.length() && isTagNameBoundaryChar(src.charAt(index));
    }

    private static boolean isTagNameBoundaryChar(char c) {
        return c == '>' || c == '/' || Character.isWhitespace(c);
    }

    private static boolean isSelfClosingTag(@NotNull String src, int lt, int gt) {
        for (int i = gt - 1; i > lt; i--) {
            char c = src.charAt(i);
            if (!Character.isWhitespace(c)) {
                return c == '/';
            }
        }
        return false;
    }

    private static boolean isXmlNameStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isXmlNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ':' || c == '.';
    }
}
