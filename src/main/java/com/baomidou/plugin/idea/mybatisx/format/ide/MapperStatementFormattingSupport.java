package com.baomidou.plugin.idea.mybatisx.format.ide;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver.ResolveResult;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.notification.NotificationGroup;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Shared helpers for locating and formatting MyBatis Mapper XML statement tags
 * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>})
 * from editor selections or caret positions.
 */
public final class MapperStatementFormattingSupport {

    private MapperStatementFormattingSupport() {
    }

    public static @NotNull List<XmlTag> collectStatementTags(@NotNull XmlFile xmlFile) {
        XmlTag root = xmlFile.getRootTag();
        if (root == null) {
            return List.of();
        }
        List<XmlTag> tags = new ArrayList<>();
        for (XmlTag tag : root.getSubTags()) {
            String name = tag.getName().toLowerCase(Locale.ROOT);
            if (MybatisXmlScanner.STATEMENT_TAGS.contains(name)) {
                tags.add(tag);
            }
        }
        return tags;
    }

    public static @NotNull List<XmlTag> findOverlappingStatementTags(@NotNull XmlFile xmlFile,
                                                                     int selStart,
                                                                     int selEnd) {
        List<XmlTag> statementTags = collectStatementTags(xmlFile);
        if (statementTags.isEmpty()) {
            return List.of();
        }
        List<XmlTag> targetTags = new ArrayList<>();
        for (XmlTag tag : statementTags) {
            TextRange tagRange = tag.getTextRange();
            boolean overlaps = selStart < selEnd
                ? (Math.max(selStart, tagRange.getStartOffset()) < Math.min(selEnd, tagRange.getEndOffset()))
                : tagRange.containsOffset(selStart);
            if (overlaps) {
                targetTags.add(tag);
            }
        }
        return targetTags;
    }

    /**
     * Returns the distinct Mapper statement tags containing the editor's carets when no text is
     * selected. If any caret is outside all statement tags, returns an empty list so callers can
     * fall back to whole-file formatting.
     */
    public static @NotNull List<XmlTag> findStatementTagsAtCarets(@NotNull XmlFile xmlFile,
                                                                  @NotNull Editor editor) {
        List<XmlTag> statementTags = collectStatementTags(xmlFile);
        if (statementTags.isEmpty()) {
            return List.of();
        }
        Set<XmlTag> matched = new LinkedHashSet<>();
        for (Caret caret : editor.getCaretModel().getAllCarets()) {
            XmlTag tag = findStatementTagAtOffset(statementTags, caret.getOffset());
            if (tag == null) {
                return List.of();
            }
            matched.add(tag);
        }
        return new ArrayList<>(matched);
    }

    private static @Nullable XmlTag findStatementTagAtOffset(@NotNull List<XmlTag> statementTags, int offset) {
        for (XmlTag tag : statementTags) {
            TextRange range = tag.getTextRange();
            if (range.getStartOffset() < offset && offset < range.getEndOffset()) {
                return tag;
            }
        }
        return null;
    }

    public static void formatStatementTags(@NotNull Project project,
                                           @NotNull Editor editor,
                                           @NotNull Document document,
                                           @Nullable VirtualFile file,
                                           @NotNull List<XmlTag> targetTags,
                                           @NotNull String commandName,
                                           boolean shouldNotifyWarnings) {
        if (targetTags.isEmpty()) {
            return;
        }
        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        SqlFormatterFacade facade = resolved.getFacade();
        Integer adaptiveInsertWidth = EditorViewportWidthResolver.resolveColumns(editor);

        List<String> allWarnings = new ArrayList<>(resolved.getWarnings());
        List<TextReplacement> replacements = new ArrayList<>();
        for (XmlTag tag : targetTags) {
            TextRange tagRange = tag.getTextRange();
            String original = tag.getText();
            String leadingIndent = MybatisSqlPostFormatProcessor.lineIndentAt(document, tagRange.getStartOffset());
            FormatResult formatted = facade.formatMapperStatement(original, leadingIndent, adaptiveInsertWidth);
            allWarnings.addAll(formatted.getWarnings());
            if (!formatted.isSkipped() && !original.equals(formatted.getFormattedText())) {
                replacements.add(minimalReplacement(tagRange.getStartOffset(), original, formatted.getFormattedText()));
            }
        }
        if (shouldNotifyWarnings && !allWarnings.isEmpty()) {
            notifyWarnings(project, allWarnings);
        }
        if (replacements.isEmpty()) {
            return;
        }
        replacements.sort(Comparator.comparingInt(TextReplacement::start).reversed());
        WriteCommandAction.runWriteCommandAction(
            project,
            commandName,
            null,
            () -> {
                for (TextReplacement r : replacements) {
                    document.replaceString(r.start(), r.end(), r.text());
                }
            }
        );
    }

    /**
     * Trims identical prefix/suffix characters so carets placed on unchanged regions (such as
     * {@code <select id="...">}) stay in place when only the inner SQL body changes.
     */
    private static TextReplacement minimalReplacement(int tagStart, String original, String formatted) {
        int minLen = Math.min(original.length(), formatted.length());
        int prefix = 0;
        while (prefix < minLen && original.charAt(prefix) == formatted.charAt(prefix)) {
            prefix++;
        }
        int suffix = 0;
        int maxSuffix = minLen - prefix;
        while (suffix < maxSuffix
            && original.charAt(original.length() - 1 - suffix) == formatted.charAt(formatted.length() - 1 - suffix)) {
            suffix++;
        }
        return new TextReplacement(
            tagStart + prefix,
            tagStart + original.length() - suffix,
            formatted.substring(prefix, formatted.length() - suffix)
        );
    }

    public static void notifyWarnings(@NotNull Project project, @NotNull List<String> warnings) {
        NotificationGroup group = NotificationGroupManager.getInstance().getNotificationGroup("MybatisX Notification");
        if (group != null && !warnings.isEmpty()) {
            group.createNotification(
                MybatisXBundle.message("action.mybatisx.formatSql.notificationTitle"),
                String.join("\n", warnings),
                NotificationType.WARNING
            ).notify(project);
        }
    }

    private record TextReplacement(int start, int end, String text) {
    }
}
