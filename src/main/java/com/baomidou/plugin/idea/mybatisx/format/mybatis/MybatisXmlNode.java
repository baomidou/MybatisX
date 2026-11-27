package com.baomidou.plugin.idea.mybatisx.format.mybatis;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lossless AST node emitted by {@link MybatisXmlScanner}.
 */
public final class MybatisXmlNode {
    public enum Kind {
        RAW_OUTSIDE,
        TEXT,
        CDATA_SECTION,
        XML_COMMENT,
        DYNAMIC_ELEMENT,
        STATEMENT_ELEMENT
    }

    private final Kind kind;
    private final String tagName;
    private final String openTag;
    private final String closeTag;
    private final boolean selfClosing;
    private final String rawText;
    private final List<MybatisXmlNode> children;

    private MybatisXmlNode(Kind kind,
                           String tagName,
                           String openTag,
                           String closeTag,
                           boolean selfClosing,
                           String rawText,
                           List<MybatisXmlNode> children) {
        this.kind = kind;
        this.tagName = tagName;
        this.openTag = openTag;
        this.closeTag = closeTag;
        this.selfClosing = selfClosing;
        this.rawText = rawText;
        this.children = children == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(children));
    }

    public static MybatisXmlNode rawOutside(String text) {
        return new MybatisXmlNode(Kind.RAW_OUTSIDE, null, null, null, false, text, null);
    }

    public static MybatisXmlNode text(String text) {
        return new MybatisXmlNode(Kind.TEXT, null, null, null, false, text, null);
    }

    public static MybatisXmlNode cdata(String rawSection) {
        return new MybatisXmlNode(Kind.CDATA_SECTION, null, null, null, false, rawSection, null);
    }

    public static MybatisXmlNode comment(String rawComment) {
        return new MybatisXmlNode(Kind.XML_COMMENT, null, null, null, false, rawComment, null);
    }

    public static MybatisXmlNode element(Kind kind,
                                         String tagName,
                                         String openTag,
                                         String closeTag,
                                         boolean selfClosing,
                                         List<MybatisXmlNode> children) {
        return new MybatisXmlNode(kind, tagName, openTag, closeTag, selfClosing, null, children);
    }

    public Kind getKind() {
        return kind;
    }

    public String getTagName() {
        return tagName;
    }

    public String getOpenTag() {
        return openTag;
    }

    public String getCloseTag() {
        return closeTag;
    }

    public boolean isSelfClosing() {
        return selfClosing;
    }

    public String getRawText() {
        return rawText;
    }

    public List<MybatisXmlNode> getChildren() {
        return children;
    }
}
