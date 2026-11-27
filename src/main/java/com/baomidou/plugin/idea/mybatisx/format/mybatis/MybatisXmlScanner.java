package com.baomidou.plugin.idea.mybatisx.format.mybatis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lossless, quote-aware character-level scanner for MyBatis Mapper XML files and standalone dynamic SQL fragments.
 * <p>
 * Never invokes external DTD resolution or mutates non-SQL elements such as {@code <resultMap>}.
 */
public final class MybatisXmlScanner {
    public static final Set<String> STATEMENT_TAGS = Set.of(
        "select", "insert", "update", "delete", "sql"
    );

    public static final Set<String> DYNAMIC_TAGS = Set.of(
        "where", "set", "if", "choose", "when", "otherwise",
        "foreach", "trim", "include", "bind", "selectkey"
    );

    public static final class ScanResult {
        private final boolean mapperDocument;
        private final boolean valid;
        private final String error;
        private final List<MybatisXmlNode> nodes;

        public ScanResult(boolean mapperDocument, boolean valid, String error, List<MybatisXmlNode> nodes) {
            this.mapperDocument = mapperDocument;
            this.valid = valid;
            this.error = error;
            this.nodes = nodes;
        }

        public boolean isMapperDocument() {
            return mapperDocument;
        }

        public boolean isValid() {
            return valid;
        }

        public String getError() {
            return error;
        }

        public List<MybatisXmlNode> getNodes() {
            return nodes;
        }
    }

    public ScanResult scanMapperXml(String xml) {
        if (xml == null || xml.isEmpty()) {
            return new ScanResult(false, true, null, List.of());
        }
        String lower = xml.toLowerCase(Locale.ROOT);
        boolean looksLikeMapper = lower.contains("<mapper");
        if (!looksLikeMapper) {
            return new ScanResult(false, true, null, List.of(MybatisXmlNode.rawOutside(xml)));
        }
        ScannerImpl scanner = new ScannerImpl(xml);
        return scanner.parseMapperDocument();
    }

    public ScanResult scanSqlFragment(String fragment) {
        if (fragment == null || fragment.isEmpty()) {
            return new ScanResult(false, true, null, List.of());
        }
        ScannerImpl scanner = new ScannerImpl(fragment);
        return scanner.parseDynamicFragment();
    }

    private static final class ScannerImpl {
        private final String src;
        private final int len;
        private int pos;
        private String error;

        ScannerImpl(String src) {
            this.src = src;
            this.len = src.length();
        }

        ScanResult parseMapperDocument() {
            List<MybatisXmlNode> topNodes = new ArrayList<>();
            int rawStart = 0;

            while (pos < len) {
                int lt = src.indexOf('<', pos);
                if (lt < 0) {
                    pos = len;
                    break;
                }
                if (src.startsWith("<!--", lt)) {
                    int end = src.indexOf("-->", lt + 4);
                    pos = end < 0 ? len : end + 3;
                    continue;
                }
                if (src.startsWith("<![CDATA[", lt)) {
                    int end = src.indexOf("]]>", lt + 9);
                    pos = end < 0 ? len : end + 3;
                    continue;
                }
                if (src.startsWith("<?", lt) || src.startsWith("<!", lt)) {
                    int gt = findTagEnd(lt);
                    pos = gt < 0 ? len : gt + 1;
                    continue;
                }
                String tagName = readTagName(lt + 1);
                if (tagName != null && STATEMENT_TAGS.contains(tagName.toLowerCase(Locale.ROOT))) {
                    if (lt > rawStart) {
                        topNodes.add(MybatisXmlNode.rawOutside(src.substring(rawStart, lt)));
                    }
                    pos = lt;
                    MybatisXmlNode stmtNode = parseElement(MybatisXmlNode.Kind.STATEMENT_ELEMENT);
                    if (stmtNode == null || error != null) {
                        return new ScanResult(true, false, error != null ? error : "Malformed statement element", List.of());
                    }
                    topNodes.add(stmtNode);
                    rawStart = pos;
                } else {
                    int gt = findTagEnd(lt);
                    pos = gt < 0 ? len : gt + 1;
                }
            }

            if (rawStart < len) {
                topNodes.add(MybatisXmlNode.rawOutside(src.substring(rawStart)));
            }
            return new ScanResult(true, true, null, topNodes);
        }

        ScanResult parseDynamicFragment() {
            List<MybatisXmlNode> nodes = parseChildren(null);
            if (error != null) {
                return new ScanResult(false, false, error, List.of());
            }
            return new ScanResult(false, true, null, nodes);
        }

        private List<MybatisXmlNode> parseChildren(String closingTagNameLower) {
            List<MybatisXmlNode> children = new ArrayList<>();
            int textStart = pos;

            while (pos < len) {
                int lt = src.indexOf('<', pos);
                if (lt < 0) {
                    pos = len;
                    break;
                }
                if (src.startsWith("<![CDATA[", lt)) {
                    if (lt > textStart) {
                        children.add(MybatisXmlNode.text(src.substring(textStart, lt)));
                    }
                    int end = src.indexOf("]]>", lt + 9);
                    if (end < 0) {
                        error = "Unterminated CDATA section at index " + lt;
                        return List.of();
                    }
                    children.add(MybatisXmlNode.cdata(src.substring(lt, end + 3)));
                    pos = end + 3;
                    textStart = pos;
                    continue;
                }
                if (src.startsWith("<!--", lt)) {
                    if (lt > textStart) {
                        children.add(MybatisXmlNode.text(src.substring(textStart, lt)));
                    }
                    int end = src.indexOf("-->", lt + 4);
                    if (end < 0) {
                        error = "Unterminated XML comment at index " + lt;
                        return List.of();
                    }
                    children.add(MybatisXmlNode.comment(src.substring(lt, end + 3)));
                    pos = end + 3;
                    textStart = pos;
                    continue;
                }
                if (lt + 1 < len && src.charAt(lt + 1) == '/') {
                    String endName = readTagName(lt + 2);
                    int gt = findTagEnd(lt);
                    if (endName == null || gt < 0) {
                        error = "Malformed closing tag at index " + lt;
                        return List.of();
                    }
                    if (closingTagNameLower != null && endName.toLowerCase(Locale.ROOT).equals(closingTagNameLower)) {
                        if (lt > textStart) {
                            children.add(MybatisXmlNode.text(src.substring(textStart, lt)));
                        }
                        pos = lt;
                        return children;
                    }
                    // Stray closing tag inside fragment: keep scanning or fail cleanly
                    error = "Unexpected closing tag </" + endName + "> at index " + lt;
                    return List.of();
                }

                String childTag = readTagName(lt + 1);
                if (childTag == null) {
                    // Bare '<' inside SQL text (e.g. a < b), treat as plain text
                    pos = lt + 1;
                    continue;
                }
                String childLower = childTag.toLowerCase(Locale.ROOT);
                if (DYNAMIC_TAGS.contains(childLower) || STATEMENT_TAGS.contains(childLower)) {
                    if (lt > textStart) {
                        children.add(MybatisXmlNode.text(src.substring(textStart, lt)));
                    }
                    pos = lt;
                    MybatisXmlNode childNode = parseElement(MybatisXmlNode.Kind.DYNAMIC_ELEMENT);
                    if (childNode == null || error != null) {
                        return List.of();
                    }
                    children.add(childNode);
                    textStart = pos;
                } else {
                    // Unknown angle construct inside SQL, skip without breaking
                    pos = lt + 1;
                }
            }

            if (closingTagNameLower != null) {
                error = "Unclosed XML tag <" + closingTagNameLower + ">";
                return List.of();
            }
            if (textStart < len) {
                children.add(MybatisXmlNode.text(src.substring(textStart)));
            }
            return children;
        }

        private MybatisXmlNode parseElement(MybatisXmlNode.Kind kind) {
            int start = pos;
            String tagName = readTagName(start + 1);
            if (tagName == null) {
                error = "Expected XML tag name at index " + start;
                return null;
            }
            int gt = findTagEnd(start);
            if (gt < 0) {
                error = "Unclosed opening tag <" + tagName + "> at index " + start;
                return null;
            }
            String openTag = src.substring(start, gt + 1);
            boolean selfClosing = isSelfClosingTag(openTag);
            pos = gt + 1;
            if (selfClosing) {
                return MybatisXmlNode.element(kind, tagName, openTag, "", true, List.of());
            }

            String lowerName = tagName.toLowerCase(Locale.ROOT);
            List<MybatisXmlNode> children = parseChildren(lowerName);
            if (error != null) {
                return null;
            }
            int closeStart = pos;
            int closeGt = findTagEnd(closeStart);
            if (closeGt < 0) {
                error = "Unclosed closing tag </" + tagName + ">";
                return null;
            }
            String closeTag = src.substring(closeStart, closeGt + 1);
            pos = closeGt + 1;
            return MybatisXmlNode.element(kind, tagName, openTag, closeTag, false, children);
        }

        private String readTagName(int nameStart) {
            if (nameStart >= len) {
                return null;
            }
            char first = src.charAt(nameStart);
            if (!Character.isLetter(first) && first != '_') {
                return null;
            }
            int end = nameStart + 1;
            while (end < len) {
                char c = src.charAt(end);
                if (Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == ':') {
                    end++;
                } else {
                    break;
                }
            }
            return src.substring(nameStart, end);
        }

        private int findTagEnd(int tagStart) {
            char quote = 0;
            for (int i = tagStart + 1; i < len; i++) {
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

        private static boolean isSelfClosingTag(String openTag) {
            for (int i = openTag.length() - 2; i >= 0; i--) {
                char c = openTag.charAt(i);
                if (!Character.isWhitespace(c)) {
                    return c == '/';
                }
            }
            return false;
        }
    }
}
