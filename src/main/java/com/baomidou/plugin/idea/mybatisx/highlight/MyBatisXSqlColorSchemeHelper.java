package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.colors.impl.AbstractColorsScheme;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.options.Scheme;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Color;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared catalog and scheme persistence helper for customizing {@link MyBatisXSqlSyntaxHighlighter}
 * colors. Reads from and writes to IntelliJ's active {@link EditorColorsScheme} so changes stay
 * synchronized between {@code Settings -> Tools -> MybatisX -> SQL Highlighting & Validation} and
 * {@code Settings -> Editor -> Color Scheme -> MyBatisX SQL}.
 */
public final class MyBatisXSqlColorSchemeHelper {

    public record ColorItem(
        @NotNull TextAttributesKey key,
        @NotNull String labelMessageKey,
        @NotNull String sampleText
    ) {
        public @NotNull String displayName() {
            return MybatisXBundle.message(labelMessageKey);
        }
    }

    private static final List<ColorItem> COLOR_ITEMS = List.of(
        new ColorItem(MyBatisXSqlSyntaxHighlighter.KEYWORD, "colorSettings.mybatisxSql.keyword", "SELECT / FROM / WHERE"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.FUNCTION, "colorSettings.mybatisxSql.function", "JSON_QUOTE / JSON_ARRAY / COALESCE"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.DATA_TYPE, "colorSettings.mybatisxSql.dataType", "VARCHAR / JSON / BIGINT"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.IDENTIFIER, "colorSettings.mybatisxSql.identifier", "t_user / user_name"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.QUOTED_IDENTIFIER, "colorSettings.mybatisxSql.quotedIdentifier", "`user_name`"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.STRING, "colorSettings.mybatisxSql.string", "'guest'"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.NUMBER, "colorSettings.mybatisxSql.number", "100 / 3.14"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.OPERATOR, "colorSettings.mybatisxSql.operator", ">= / != / ->>"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.XML_ENTITY, "colorSettings.mybatisxSql.xmlEntity", "&lt;= / &gt;"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.HASH_PLACEHOLDER, "colorSettings.mybatisxSql.hashPlaceholder", "#{deptId}"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.DOLLAR_PLACEHOLDER, "colorSettings.mybatisxSql.dollarPlaceholder", "${orderByClause}"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.LINE_COMMENT, "colorSettings.mybatisxSql.lineComment", "-- SQL comment"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.BLOCK_COMMENT, "colorSettings.mybatisxSql.blockComment", "/* block comment */"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.COMMA, "colorSettings.mybatisxSql.comma", ","),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.DOT, "colorSettings.mybatisxSql.dot", "u.id"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.SEMICOLON, "colorSettings.mybatisxSql.semicolon", ";"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.PARENTHESES, "colorSettings.mybatisxSql.parentheses", "( ... )"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.BRACKETS, "colorSettings.mybatisxSql.brackets", "[0]"),
        new ColorItem(MyBatisXSqlSyntaxHighlighter.BAD_CHARACTER, "colorSettings.mybatisxSql.badCharacter", "?")
    );

    private MyBatisXSqlColorSchemeHelper() {
    }

    public static @NotNull List<ColorItem> getColorItems() {
        return COLOR_ITEMS;
    }

    public static @Nullable EditorColorsScheme getGlobalSchemeSafely() {
        if (ApplicationManager.getApplication() == null) {
            return null;
        }
        try {
            EditorColorsManager manager = EditorColorsManager.getInstance();
            return manager != null ? manager.getGlobalScheme() : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static @NotNull TextAttributes resolveEffectiveAttributes(@Nullable EditorColorsScheme scheme,
                                                                     @NotNull TextAttributesKey key) {
        TextAttributes attrs = scheme != null ? scheme.getAttributes(key) : key.getDefaultAttributes();
        if (attrs == null) {
            attrs = key.getDefaultAttributes();
        }
        return attrs != null ? attrs.clone() : new TextAttributes();
    }

    /**
     * Resolves the built-in default attributes for {@code key} in the active scheme's theme family
     * (falling back to {@link TextAttributesKey#getDefaultAttributes()}).
     */
    public static @NotNull TextAttributes resolveDefaultAttributes(@Nullable EditorColorsScheme scheme,
                                                                   @NotNull TextAttributesKey key) {
        EditorColorsScheme parent = findBaseDefaultScheme(scheme);
        if (parent != null) {
            TextAttributes attrs = parent.getAttributes(key);
            if (attrs != null) {
                return attrs.clone();
            }
        }
        TextAttributes fallback = key.getDefaultAttributes();
        return fallback != null ? fallback.clone() : new TextAttributes();
    }

    public static @Nullable EditorColorsScheme findBaseDefaultScheme(@Nullable EditorColorsScheme scheme) {
        if (scheme == null) {
            return null;
        }
        if (scheme instanceof AbstractColorsScheme abstractScheme) {
            EditorColorsScheme parent = abstractScheme.getParentScheme();
            if (parent != null) {
                return parent;
            }
        }
        if (ApplicationManager.getApplication() != null) {
            try {
                EditorColorsManager manager = EditorColorsManager.getInstance();
                if (manager != null) {
                    String baseName = Scheme.getBaseName(scheme.getName());
                    if (!Objects.equals(baseName, scheme.getName())) {
                        EditorColorsScheme base = manager.getScheme(baseName);
                        if (base != null) {
                            return base;
                        }
                    }
                    return manager.isDefaultScheme(scheme) ? scheme : null;
                }
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    /**
     * Creates a non-persistent preview copy of {@code baseScheme} with pending {@code overrides} applied.
     */
    public static @NotNull EditorColorsScheme createPreviewScheme(@NotNull EditorColorsScheme baseScheme,
                                                                  @Nullable Map<TextAttributesKey, TextAttributes> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            return baseScheme;
        }
        EditorColorsScheme copy = (EditorColorsScheme) baseScheme.clone();
        for (Map.Entry<TextAttributesKey, TextAttributes> entry : overrides.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                copy.setAttributes(entry.getKey(), entry.getValue().clone());
            }
        }
        return copy;
    }

    /**
     * Persists user color overrides into IntelliJ's active {@link EditorColorsScheme}.
     * If the current scheme is read-only, creates or reuses its editable copy first.
     *
     * @return {@code true} if at least one attribute was changed and persisted
     */
    public static boolean applyColorOverrides(@Nullable Map<TextAttributesKey, TextAttributes> overrides) {
        if (overrides == null || overrides.isEmpty() || ApplicationManager.getApplication() == null) {
            return false;
        }
        EditorColorsManager manager = EditorColorsManager.getInstance();
        if (manager == null) {
            return false;
        }
        EditorColorsScheme current = manager.getGlobalScheme();
        if (current == null) {
            return false;
        }

        Map<TextAttributesKey, TextAttributes> effectiveChanges = new LinkedHashMap<>();
        for (Map.Entry<TextAttributesKey, TextAttributes> entry : overrides.entrySet()) {
            TextAttributesKey key = entry.getKey();
            TextAttributes next = entry.getValue();
            if (key == null || next == null) {
                continue;
            }
            TextAttributes existing = resolveEffectiveAttributes(current, key);
            if (!attributesEqual(existing, next)) {
                effectiveChanges.put(key, next.clone());
            }
        }
        if (effectiveChanges.isEmpty()) {
            return false;
        }

        EditorColorsScheme target = ensureEditableScheme(manager, current);
        for (Map.Entry<TextAttributesKey, TextAttributes> entry : effectiveChanges.entrySet()) {
            target.setAttributes(entry.getKey(), entry.getValue());
        }
        if (target instanceof AbstractColorsScheme abstractScheme) {
            abstractScheme.setSaveNeeded(true);
        }
        manager.setGlobalScheme(target);
        if (target == current) {
            ApplicationManager.getApplication()
                .getMessageBus()
                .syncPublisher(EditorColorsManager.TOPIC)
                .globalSchemeChange(target);
            EditorFactory editorFactory = EditorFactory.getInstance();
            if (editorFactory != null) {
                editorFactory.refreshAllEditors();
            }
        }
        return true;
    }

    public static @NotNull EditorColorsScheme ensureEditableScheme(@NotNull EditorColorsManager manager,
                                                                   @NotNull EditorColorsScheme current) {
        if (!manager.isDefaultScheme(current)) {
            return current;
        }
        String baseName = Scheme.getBaseName(current.getName());
        String editableName = Scheme.EDITABLE_COPY_PREFIX + baseName;
        EditorColorsScheme existing = manager.getScheme(editableName);
        if (existing != null && !manager.isDefaultScheme(existing)) {
            return existing;
        }
        EditorColorsScheme copy = (EditorColorsScheme) current.clone();
        copy.setName(editableName);
        manager.addColorScheme(copy);
        return copy;
    }

    public static boolean attributesEqual(@Nullable TextAttributes a, @Nullable TextAttributes b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return Objects.equals(a.getForegroundColor(), b.getForegroundColor())
            && Objects.equals(a.getBackgroundColor(), b.getBackgroundColor())
            && a.getFontType() == b.getFontType()
            && Objects.equals(a.getEffectColor(), b.getEffectColor())
            && Objects.equals(a.getEffectType(), b.getEffectType());
    }

    public static @NotNull TextAttributes withStyle(@NotNull TextAttributes base,
                                                    @Nullable Color foreground,
                                                    boolean bold,
                                                    boolean italic) {
        TextAttributes copy = base.clone();
        copy.setForegroundColor(foreground);
        int fontType = Font.PLAIN;
        if (bold) {
            fontType |= Font.BOLD;
        }
        if (italic) {
            fontType |= Font.ITALIC;
        }
        copy.setFontType(fontType);
        return copy;
    }

    public static @NotNull String toHex(@Nullable Color color) {
        if (color == null) {
            return "";
        }
        return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }
}
