package com.baomidou.plugin.idea.mybatisx.tip.hashmark;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.template.Template;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.codeInsight.template.impl.ConstantNode;
import com.intellij.injected.editor.DocumentWindow;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

/**
 * Ensures MyBatis {@code #{...}} / {@code ${...}} placeholders are closed with {@code }}
 * after accepting a completion candidate, activating a one-shot Live Template so the caret stays
 * inside {@code #{var<caret>}} and pressing {@code Enter} or {@code Tab} jumps out past {@code }}
 * instead of splitting the closing brace onto a new line.
 */
public final class HashMarkClosingBraceInsertHandler implements InsertHandler<LookupElement> {

    public static final HashMarkClosingBraceInsertHandler INSTANCE = new HashMarkClosingBraceInsertHandler();

    private HashMarkClosingBraceInsertHandler() {
    }

    @Override
    public void handleInsert(@NotNull InsertionContext context, @NotNull LookupElement item) {
        Document document = context.getDocument();
        Editor editor = context.getEditor();
        int tailOffset = context.getTailOffset();
        CharSequence seq = document.getCharsSequence();
        if (tailOffset < 0 || tailOffset > seq.length()) {
            return;
        }

        char completionChar = context.getCompletionChar();
        boolean immediateCloseBrace = tailOffset < seq.length() && seq.charAt(tailOffset) == '}';
        boolean alreadyClosed = immediateCloseBrace || hasClosingBrace(seq, tailOffset);

        if (completionChar == '.' || completionChar == ',' || completionChar == '[') {
            context.setAddCompletionChar(false);
            if (!alreadyClosed) {
                document.insertString(tailOffset, completionChar + "}");
            } else if (tailOffset >= seq.length() || seq.charAt(tailOffset) != completionChar) {
                document.insertString(tailOffset, String.valueOf(completionChar));
            }
            int caretOffset = tailOffset + 1;
            context.setTailOffset(caretOffset);
            editor.getCaretModel().moveToOffset(caretOffset);
            if (completionChar == '.' || completionChar == ',') {
                Project project = context.getProject();
                if (!project.isDisposed() && !editor.isDisposed()) {
                    AutoPopupController.getInstance(project).scheduleAutoPopup(editor);
                }
            }
            return;
        }

        if (completionChar == '}') {
            context.setAddCompletionChar(false);
            if (!alreadyClosed) {
                document.insertString(tailOffset, "}");
                context.setTailOffset(tailOffset + 1);
                editor.getCaretModel().moveToOffset(tailOffset + 1);
            } else if (immediateCloseBrace) {
                context.setTailOffset(tailOffset + 1);
                editor.getCaretModel().moveToOffset(tailOffset + 1);
            }
            return;
        }

        if (isSelectChar(completionChar)) {
            if (!alreadyClosed || immediateCloseBrace) {
                startClosingBraceTemplate(context.getProject(), editor, tailOffset, immediateCloseBrace);
            }
            return;
        }

        // Other printable completion chars (e.g. ' ', ')', ';') close the placeholder first
        // so the typed delimiter lands outside '}'.
        if (!alreadyClosed) {
            document.insertString(tailOffset, "}");
            context.setTailOffset(tailOffset + 1);
            editor.getCaretModel().moveToOffset(tailOffset + 1);
        } else if (immediateCloseBrace) {
            context.setTailOffset(tailOffset + 1);
            editor.getCaretModel().moveToOffset(tailOffset + 1);
        }
    }

    private static void startClosingBraceTemplate(@NotNull Project project,
                                                  @NotNull Editor editor,
                                                  int tailOffset,
                                                  boolean replaceExistingBrace) {
        Editor hostEditor = editor;
        int hostTailOffset = tailOffset;
        while (hostEditor instanceof EditorWindow editorWindow) {
            DocumentWindow docWindow = editorWindow.getDocument();
            hostTailOffset = docWindow.injectedToHost(hostTailOffset);
            hostEditor = editorWindow.getDelegate();
        }
        Document hostDoc = hostEditor.getDocument();
        if (hostTailOffset < 0 || hostTailOffset > hostDoc.getTextLength()) {
            return;
        }
        TemplateManager templateManager = TemplateManager.getInstance(project);
        if (templateManager.getActiveTemplate(hostEditor) != null) {
            // An outer placeholder template is already active; ensure '}' exists without nesting templates.
            if (!replaceExistingBrace) {
                hostDoc.insertString(hostTailOffset, "}");
                hostEditor.getCaretModel().moveToOffset(hostTailOffset);
            }
            return;
        }
        if (replaceExistingBrace) {
            if (hostTailOffset < hostDoc.getTextLength() && hostDoc.getCharsSequence().charAt(hostTailOffset) == '}') {
                hostDoc.deleteString(hostTailOffset, hostTailOffset + 1);
            }
        }
        Template template = templateManager.createTemplate("", "");
        template.setToReformat(false);
        template.addVariable("SUFFIX", new ConstantNode(""), true);
        template.addTextSegment("}");
        template.addEndVariable();
        hostEditor.getCaretModel().moveToOffset(hostTailOffset);
        templateManager.startTemplate(hostEditor, template);
    }

    private static boolean isSelectChar(char c) {
        return c == Lookup.NORMAL_SELECT_CHAR
            || c == Lookup.REPLACE_SELECT_CHAR
            || c == Lookup.AUTO_INSERT_SELECT_CHAR
            || c == Lookup.COMPLETE_STATEMENT_SELECT_CHAR;
    }

    /**
     * Returns {@code true} when typing {@code }} at {@code caretOffset} should skip over an
     * already-present closing {@code }} of a MyBatis {@code #{...}} or {@code ${...}} placeholder
     * instead of inserting a duplicate brace.
     */
    public static boolean shouldOvertypeClosingBrace(@NotNull CharSequence text, int caretOffset) {
        if (caretOffset <= 1 || caretOffset >= text.length() || text.charAt(caretOffset) != '}') {
            return false;
        }
        int depth = 0;
        for (int i = caretOffset - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                return false;
            }
            if (c == '}') {
                depth++;
            } else if (c == '{') {
                if (depth > 0) {
                    depth--;
                } else {
                    return i > 0 && (text.charAt(i - 1) == '#' || text.charAt(i - 1) == '$');
                }
            }
        }
        return false;
    }

    /**
     * Checks whether the MyBatis placeholder open at {@code offset} already has a matching closing
     * {@code }} on the same line (immediately, after remaining property/index segments, or after
     * comma-separated MyBatis parameter options such as {@code , jdbcType=VARCHAR}).
     */
    public static boolean hasClosingBrace(@NotNull CharSequence text, int offset) {
        int len = text.length();
        int i = Math.max(0, offset);

        // Phase 1: optional trailing identifier / property / index suffix attached to the variable
        // (e.g. editing #{or<caret>d}, #{<caret>.name}, #{<caret>[0]}, #{<caret>['k']}).
        while (i < len) {
            char c = text.charAt(i);
            if (Character.isJavaIdentifierPart(c) || c == '.') {
                i++;
            } else if (c == '[') {
                int closeBracket = scanBracketExpression(text, i);
                if (closeBracket == -1) {
                    return false;
                }
                i = closeBracket + 1;
            } else {
                break;
            }
        }

        // Phase 2: optional horizontal whitespace before '}' or ','.
        i = skipHorizontalSpaces(text, i);
        if (i >= len) {
            return false;
        }

        char next = text.charAt(i);
        if (next == '}') {
            return true;
        }
        if (next != ',') {
            return false;
        }

        // Phase 3: comma-separated MyBatis parameter options (e.g. ", jdbcType=VARCHAR, mode=IN}")
        // must terminate with '}' on the same line without crossing '{', '#', quotes, or SQL delimiters.
        return hasClosingBraceAfterCommaOptions(text, i);
    }

    private static int scanBracketExpression(@NotNull CharSequence text, int openBracket) {
        int len = text.length();
        int depth = 0;
        char quote = 0;
        for (int i = openBracket; i < len; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                return -1;
            }
            if (quote != 0) {
                if (c == '\\' && i + 1 < len) {
                    i++;
                    continue;
                }
                if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '{' || c == '}') {
                return -1;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean hasClosingBraceAfterCommaOptions(@NotNull CharSequence text, int commaOffset) {
        int len = text.length();
        int i = commaOffset;
        while (i < len && text.charAt(i) == ',') {
            i++; // skip ','
            i = skipHorizontalSpaces(text, i);
            if (i >= len) {
                return false;
            }
            if (text.charAt(i) == '}') {
                return true;
            }
            int keyStart = i;
            while (i < len && isOptionTokenChar(text, i)) {
                i++;
            }
            if (i == keyStart) {
                return false;
            }
            i = skipHorizontalSpaces(text, i);
            if (i >= len) {
                return false;
            }
            if (text.charAt(i) == '=') {
                i++; // skip '='
                i = skipHorizontalSpaces(text, i);
                if (i >= len) {
                    return false;
                }
                while (i < len && isOptionTokenChar(text, i)) {
                    i++;
                }
                i = skipHorizontalSpaces(text, i);
                if (i >= len) {
                    return false;
                }
            }
            char c = text.charAt(i);
            if (c == '}') {
                return true;
            }
            if (c != ',') {
                return false;
            }
        }
        return false;
    }

    private static boolean isOptionTokenChar(@NotNull CharSequence text, int index) {
        char c = text.charAt(index);
        if (c == '$') {
            return index + 1 >= text.length() || text.charAt(index + 1) != '{';
        }
        return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-' || c == '[' || c == ']';
    }

    private static int skipHorizontalSpaces(@NotNull CharSequence text, int start) {
        int i = start;
        int len = text.length();
        while (i < len && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return i;
    }
}
