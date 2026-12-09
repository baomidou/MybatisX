package com.baomidou.plugin.idea.mybatisx.format.ide;

import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.formatting.ASTBlock;
import com.intellij.formatting.Alignment;
import com.intellij.formatting.Block;
import com.intellij.formatting.ChildAttributes;
import com.intellij.formatting.FormattingContext;
import com.intellij.formatting.FormattingDocumentModel;
import com.intellij.formatting.FormattingModel;
import com.intellij.formatting.FormattingModelBuilder;
import com.intellij.formatting.Indent;
import com.intellij.formatting.Spacing;
import com.intellij.formatting.Wrap;
import com.intellij.lang.ASTNode;
import com.intellij.lang.LanguageFormatting;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Wraps the platform XML {@link FormattingModelBuilder} for MyBatis Mapper XML files so that
 * statement tags ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>},
 * {@code <sql>}) are treated as atomic leaf blocks during platform XML formatting.
 * <p>
 * This prevents IntelliJ's XML formatter from altering statement tag attributes, inner dynamic
 * tags, or SQL indentation/line breaks before {@link MybatisSqlPostFormatProcessor} formats them
 * strictly according to {@code MybatisSqlFormatter} rules.
 */
public class MybatisMapperXmlFormattingModelBuilder implements FormattingModelBuilder {

    @Override
    public @NotNull FormattingModel createModel(@NotNull FormattingContext formattingContext) {
        PsiFile file = formattingContext.getContainingFile();
        FormattingModelBuilder delegate = findDelegate(file);
        if (delegate == null) {
            throw new IllegalStateException("No delegate XML FormattingModelBuilder found");
        }
        FormattingModel model = delegate.createModel(formattingContext);
        if (!MybatisXSettings.getInstance().isSqlFormatterEnabled()
            || !(file instanceof XmlFile)
            || !DomUtils.isMybatisFile(file)
            || !MybatisSqlPostFormatProcessor.isReformatCommandAllowed()) {
            return model;
        }
        Block wrappedRoot = new MapperBlockWrapper(model.getRootBlock(), false);
        return new DelegatingFormattingModel(model, wrappedRoot);
    }

    private static @Nullable FormattingModelBuilder findDelegate(@NotNull PsiFile file) {
        for (FormattingModelBuilder builder : LanguageFormatting.INSTANCE.allForLanguage(file.getLanguage())) {
            if (!(builder instanceof MybatisMapperXmlFormattingModelBuilder)) {
                return builder;
            }
        }
        for (FormattingModelBuilder builder : LanguageFormatting.INSTANCE.allForLanguage(XMLLanguage.INSTANCE)) {
            if (!(builder instanceof MybatisMapperXmlFormattingModelBuilder)) {
                return builder;
            }
        }
        return null;
    }

    private static boolean isStatementTagBlock(@NotNull Block block) {
        ASTNode node = ASTBlock.getNode(block);
        if (node == null || !(node.getPsi() instanceof XmlTag tag)) {
            return false;
        }
        XmlTag parent = tag.getParentTag();
        if (parent == null || !"mapper".equals(parent.getName())) {
            return false;
        }
        String name = tag.getName().toLowerCase(Locale.ROOT);
        return MybatisXmlScanner.STATEMENT_TAGS.contains(name);
    }

    private static final class DelegatingFormattingModel implements FormattingModel {
        private final FormattingModel delegate;
        private final Block rootBlock;

        DelegatingFormattingModel(FormattingModel delegate, Block rootBlock) {
            this.delegate = delegate;
            this.rootBlock = rootBlock;
        }

        @Override
        public @NotNull Block getRootBlock() {
            return rootBlock;
        }

        @Override
        public @NotNull FormattingDocumentModel getDocumentModel() {
            return delegate.getDocumentModel();
        }

        @Override
        public TextRange replaceWhiteSpace(TextRange textRange, String whiteSpace) {
            return delegate.replaceWhiteSpace(textRange, whiteSpace);
        }

        @Override
        public TextRange shiftIndentInsideRange(ASTNode node, TextRange range, int indent) {
            return delegate.shiftIndentInsideRange(node, range, indent);
        }

        @Override
        public void commitChanges() {
            delegate.commitChanges();
        }
    }

    private static final class MapperBlockWrapper implements ASTBlock {
        private final Block delegate;
        private final boolean atomic;
        private List<Block> subBlocks;

        MapperBlockWrapper(Block delegate, boolean atomic) {
            this.delegate = delegate;
            this.atomic = atomic;
        }

        @Override
        public @Nullable ASTNode getNode() {
            return ASTBlock.getNode(delegate);
        }

        @Override
        public @NotNull TextRange getTextRange() {
            return delegate.getTextRange();
        }

        @Override
        public @NotNull List<Block> getSubBlocks() {
            if (atomic) {
                return Collections.emptyList();
            }
            if (subBlocks == null) {
                List<Block> original = delegate.getSubBlocks();
                if (original.isEmpty()) {
                    subBlocks = Collections.emptyList();
                } else {
                    List<Block> wrapped = new ArrayList<>(original.size());
                    for (Block child : original) {
                        wrapped.add(new MapperBlockWrapper(child, isStatementTagBlock(child)));
                    }
                    subBlocks = wrapped;
                }
            }
            return subBlocks;
        }

        @Override
        public @Nullable Wrap getWrap() {
            return delegate.getWrap();
        }

        @Override
        public @Nullable Indent getIndent() {
            return delegate.getIndent();
        }

        @Override
        public @Nullable Alignment getAlignment() {
            return delegate.getAlignment();
        }

        @Override
        public @Nullable Spacing getSpacing(@Nullable Block child1, @NotNull Block child2) {
            if (atomic) {
                return null;
            }
            Block raw1 = child1 instanceof MapperBlockWrapper w1 ? w1.delegate : child1;
            Block raw2 = child2 instanceof MapperBlockWrapper w2 ? w2.delegate : child2;
            return delegate.getSpacing(raw1, raw2);
        }

        @Override
        public @NotNull ChildAttributes getChildAttributes(int newChildIndex) {
            if (atomic) {
                return new ChildAttributes(null, null);
            }
            return delegate.getChildAttributes(newChildIndex);
        }

        @Override
        public boolean isIncomplete() {
            return delegate.isIncomplete();
        }

        @Override
        public boolean isLeaf() {
            return atomic || delegate.isLeaf();
        }
    }
}
