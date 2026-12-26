package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedBinding;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlPsiSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlPsiSqlSupport.StatementContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.CaretDbTarget;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.FakePsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;

/**
 * Enables Ctrl+Click / Ctrl+B navigation from SQL table and column identifiers inside
 * Mapper XML statements to the corresponding node in IntelliJ's Database tool window.
 * <p>
 * Strictly active ONLY in {@link DataSourceProviderMode#DATAGRIP} mode. In MyBatisX standalone
 * or NONE modes, table/column navigation is intentionally disabled.
 * Contains zero {@code com.intellij.database.*} dependencies.
 */
public final class MapperXmlTableColumnGotoDeclarationHandler implements GotoDeclarationHandler, DumbAware {

    @Override
    public PsiElement @Nullable [] getGotoDeclarationTargets(@Nullable PsiElement sourceElement,
                                                             int offset,
                                                             @Nullable Editor editor) {
        if (sourceElement == null) {
            return null;
        }
        Project project = sourceElement.getProject();
        if (project.isDisposed()) {
            return null;
        }
        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
        if (dsService == null || dsService.getActiveProviderMode() != DataSourceProviderMode.DATAGRIP) {
            return null;
        }
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null || !bridge.isDatabasePluginAvailable()) {
            return null;
        }

        StatementContext stmtCtx = MapperXmlPsiSqlSupport.resolveStatementContext(sourceElement, offset, editor);
        if (stmtCtx == null) {
            return null;
        }
        ResolvedBinding binding = dsService.resolveEffectiveBinding(stmtCtx.filePath(), stmtCtx.statementId());
        if (binding == null) {
            return null;
        }
        SqlDialect dialect = dsService.resolveEffectiveDialect(stmtCtx.filePath(), stmtCtx.statementId());
        CaretDbTarget target = MapperXmlSqlContextHelper.resolveTargetInXml(
            stmtCtx.xmlBody(),
            stmtCtx.bodyCaretOffset(),
            dialect,
            stmtCtx.includeResolver()
        );
        if (target == null) {
            return null;
        }

        String dsId = binding.dataSourceId();
        String schemaKey = binding.normalizedSchemaKey();

        ResolvedNode resolved = resolveDatabaseNode(bridge, dsId, schemaKey, target);
        if (resolved == null) {
            return null;
        }

        PsiFile containingFile = stmtCtx.xmlFile();
        return new PsiElement[]{new DatabaseToolWindowNodeElement(bridge, containingFile, resolved)};
    }

    private static @Nullable ResolvedNode resolveDatabaseNode(@NotNull SqlExecutionBridge bridge,
                                                              @NotNull String dsId,
                                                              @Nullable String schemaKey,
                                                              @NotNull CaretDbTarget target) {
        switch (target.kind()) {
            case TABLE -> {
                if (target.tableName() == null || target.tableName().isBlank()) {
                    return null;
                }
                if (bridge.canNavigateToDatabaseNode(dsId, schemaKey, target.explicitSchema(), target.tableName(), null)) {
                    return new ResolvedNode(dsId, schemaKey, target.explicitSchema(), target.tableName(), null);
                }
                return null;
            }
            case QUALIFIED_COLUMN -> {
                if (target.tableName() == null || target.columnName() == null) {
                    return null;
                }
                if (bridge.canNavigateToDatabaseNode(dsId, schemaKey, target.explicitSchema(), target.tableName(), target.columnName())) {
                    return new ResolvedNode(dsId, schemaKey, target.explicitSchema(), target.tableName(), target.columnName());
                }
                return null;
            }
            case UNQUALIFIED_COLUMN -> {
                if (target.columnName() == null) {
                    return null;
                }
                for (TableRef ref : target.candidateTables()) {
                    if (bridge.canNavigateToDatabaseNode(dsId, schemaKey, ref.schemaQualifier(), ref.tableName(), target.columnName())) {
                        return new ResolvedNode(dsId, schemaKey, ref.schemaQualifier(), ref.tableName(), target.columnName());
                    }
                }
                return null;
            }
        }
        return null;
    }

    private record ResolvedNode(
        @NotNull String dataSourceId,
        @Nullable String schemaKey,
        @Nullable String explicitSchema,
        @NotNull String tableName,
        @Nullable String columnName
    ) {
    }

    private static final class DatabaseToolWindowNodeElement extends FakePsiElement {
        private final SqlExecutionBridge bridge;
        private final PsiFile containingFile;
        private final ResolvedNode node;

        private DatabaseToolWindowNodeElement(@NotNull SqlExecutionBridge bridge,
                                              @NotNull PsiFile containingFile,
                                              @NotNull ResolvedNode node) {
            this.bridge = bridge;
            this.containingFile = containingFile;
            this.node = node;
        }

        @Override
        public @NotNull PsiElement getParent() {
            return containingFile;
        }

        @Override
        public @NotNull PsiFile getContainingFile() {
            return containingFile;
        }

        @Override
        public @NotNull String getName() {
            return node.columnName() != null ? node.columnName() : node.tableName();
        }

        @Override
        public @NotNull String getPresentableText() {
            return node.columnName() != null
                ? node.tableName() + "." + node.columnName()
                : node.tableName();
        }

        @Override
        public @NotNull Icon getIcon(boolean open) {
            return node.columnName() != null ? AllIcons.Nodes.DataColumn : AllIcons.Nodes.DataTables;
        }

        @Override
        public boolean canNavigate() {
            return true;
        }

        @Override
        public boolean canNavigateToSource() {
            return true;
        }

        @Override
        public void navigate(boolean requestFocus) {
            bridge.navigateToDatabaseNode(
                node.dataSourceId(),
                node.schemaKey(),
                node.explicitSchema(),
                node.tableName(),
                node.columnName()
            );
        }
    }
}
