package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedBinding;
import com.intellij.database.model.ObjectKind;
import com.intellij.database.util.ObjectPath;
import com.intellij.database.util.SearchPath;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.LightVirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DatabasePluginSqlResolutionSyncTest {

    @Test
    public void testIsSameSearchPathDetectsEmptyAndMismatchedSchemas() {
        ObjectPath targetSchema = ObjectPath.create("test_f1_ftw", ObjectKind.SCHEMA);
        SearchPath target = SearchPath.of(targetSchema);

        assertFalse("Empty console <schema> must be treated as out of sync",
            DatabasePluginSqlExecutionBridge.isSameSearchPath(null, target));

        assertTrue("Exact schema match should be synced",
            DatabasePluginSqlExecutionBridge.isSameSearchPath(
                SearchPath.of(ObjectPath.create("test_f1_ftw", ObjectKind.SCHEMA)), target));

        assertTrue("Case-insensitive schema match should be synced",
            DatabasePluginSqlExecutionBridge.isSameSearchPath(
                SearchPath.of(ObjectPath.create("TEST_F1_FTW", ObjectKind.SCHEMA)), target));

        assertFalse("Different schema must be out of sync",
            DatabasePluginSqlExecutionBridge.isSameSearchPath(
                SearchPath.of(ObjectPath.create("other_db", ObjectKind.SCHEMA)), target));

        ObjectPath catalogA = ObjectPath.create("prod_cat", ObjectKind.DATABASE);
        ObjectPath catalogB = ObjectPath.create("dev_cat", ObjectKind.DATABASE);
        SearchPath pgTarget = SearchPath.of(catalogA.append("public", ObjectKind.SCHEMA));
        SearchPath pgSame = SearchPath.of(ObjectPath.create("PROD_CAT", ObjectKind.DATABASE).append("PUBLIC", ObjectKind.SCHEMA));
        SearchPath pgDiffCatalog = SearchPath.of(catalogB.append("public", ObjectKind.SCHEMA));

        assertTrue(DatabasePluginSqlExecutionBridge.isSameSearchPath(pgSame, pgTarget));
        assertFalse(DatabasePluginSqlExecutionBridge.isSameSearchPath(pgDiffCatalog, pgTarget));
    }

    @Test
    public void testProjectScopeDedupKeyDistinguishesDistinctFiles() {
        VirtualFile fileA = new LightVirtualFile("TagManageMapper.xml", "");
        VirtualFile fileB = new LightVirtualFile("OrderMapper.xml", "");
        ResolvedBinding binding = new ResolvedBinding(DataSourceBindingScope.PROJECT, "ds-f1", "test_f1_ftw");

        String keyA = ProjectMapperDataSourceService.buildIdeaScopeSyncDedupKey(null, fileA, binding);
        String keyB = ProjectMapperDataSourceService.buildIdeaScopeSyncDedupKey(null, fileB, binding);
        String keyFileScopeA = ProjectMapperDataSourceService.buildIdeaScopeSyncDedupKey(fileA, fileA, binding);

        assertNotEquals("Different XML files in project scope must not collide in sync dedup cache", keyA, keyB);
        assertNotEquals("Project scope and file scope keys must be distinct", keyA, keyFileScopeA);
    }

    @Test
    public void testLegacyThreeArgBridgeMethodsForwardToFourArgOverloads() {
        AtomicReference<VirtualFile> capturedScopeTarget = new AtomicReference<>();
        AtomicReference<VirtualFile> capturedContext = new AtomicReference<>();
        SqlExecutionBridge stub = new SqlExecutionBridge() {
            @Override
            public boolean isDatabasePluginAvailable() {
                return true;
            }

            @Override
            public @NotNull List<DataSourceDescriptor> listDataSources() {
                return List.of();
            }

            @Override
            public @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId) {
                return List.of();
            }

            @Override
            public @Nullable String suggestFormatterDialect(@NotNull String dataSourceId) {
                return "mysql";
            }

            @Override
            public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                           @Nullable Consumer<Runnable> cancelHookRegistrar) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean openInConsole(@NotNull String dataSourceId, @Nullable String schemaKey, @NotNull String sql) {
                return false;
            }

            @Override
            public @NotNull SqlResolutionSyncState getSqlResolutionScopeState(@Nullable VirtualFile scopeTargetFile,
                                                                              @Nullable VirtualFile contextFile,
                                                                              @Nullable String dataSourceId,
                                                                              @Nullable String schemaKey) {
                capturedScopeTarget.set(scopeTargetFile);
                capturedContext.set(contextFile);
                return SqlResolutionSyncState.OUT_OF_SYNC;
            }

            @Override
            public boolean syncSqlResolutionScope(@Nullable VirtualFile scopeTargetFile,
                                                  @Nullable VirtualFile contextFile,
                                                  @Nullable String dataSourceId,
                                                  @Nullable String schemaKey) {
                capturedScopeTarget.set(scopeTargetFile);
                capturedContext.set(contextFile);
                return true;
            }
        };

        VirtualFile vf = new LightVirtualFile("TagManageMapper.xml", "");
        assertEquals(SqlExecutionBridge.SqlResolutionSyncState.OUT_OF_SYNC, stub.getSqlResolutionScopeState(vf, "ds-1", "test_f1_ftw"));
        assertSame(vf, capturedScopeTarget.get());
        assertSame(vf, capturedContext.get());

        capturedScopeTarget.set(null);
        capturedContext.set(null);
        assertTrue(stub.syncSqlResolutionScope(vf, "ds-1", "test_f1_ftw"));
        assertSame(vf, capturedScopeTarget.get());
        assertSame(vf, capturedContext.get());
    }
}
