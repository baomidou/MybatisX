package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnCommentQueryHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.database.Dbms;
import com.intellij.database.console.JdbcConsole;
import com.intellij.database.console.JdbcConsoleProvider;
import com.intellij.database.console.client.DatabaseSessionClientWithFile;
import com.intellij.database.console.client.VisibleDatabaseSessionClient;
import com.intellij.database.console.session.DatabaseSession;
import com.intellij.database.console.session.DatabaseSessionManager;
import com.intellij.database.console.session.DatabaseSessionStateListener;
import com.intellij.database.dataSource.DatabaseConnection;
import com.intellij.database.dataSource.DatabaseConnectionManager;
import com.intellij.database.dataSource.LocalDataSource;
import com.intellij.database.model.DasColumn;
import com.intellij.database.model.DasDataSource;
import com.intellij.database.model.DasIndex;
import com.intellij.database.model.DasNamespace;
import com.intellij.database.model.DasObject;
import com.intellij.database.model.DasTable;
import com.intellij.database.model.DasTableKey;
import com.intellij.database.model.DasTypedObject;
import com.intellij.database.model.DataType;
import com.intellij.database.model.MultiRef;
import com.intellij.database.model.ObjectKind;
import com.intellij.database.model.ObjectName;
import com.intellij.database.psi.DbDataSource;
import com.intellij.database.psi.DbElement;
import com.intellij.database.psi.DbPsiFacade;
import com.intellij.database.remote.jdbc.RemoteConnection;
import com.intellij.database.remote.jdbc.RemoteDatabaseMetaData;
import com.intellij.database.remote.jdbc.RemoteResultSet;
import com.intellij.database.remote.jdbc.RemoteResultSetMetaData;
import com.intellij.database.remote.jdbc.RemoteStatement;
import com.intellij.database.util.DasUtil;
import com.intellij.database.util.DbImplUtil;
import com.intellij.database.util.DbImplUtilCore;
import com.intellij.database.util.DbUIUtil;
import com.intellij.database.util.GuardedRef;
import com.intellij.database.util.ObjectPath;
import com.intellij.database.util.ObjectPaths;
import com.intellij.database.util.SearchPath;
import com.intellij.database.util.TreePattern;
import com.intellij.database.util.TreePatternNode;
import com.intellij.database.util.TreePatternUtils;
import com.intellij.database.view.DatabaseView;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.sql.dialects.SqlImportUtil;
import com.intellij.sql.dialects.SqlResolveMappings;
import com.intellij.ui.EditorNotifications;
import com.intellij.util.containers.JBIterable;
import icons.DatabaseIcons;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.rmi.RemoteException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * IntelliJ IDEA Ultimate Database Tools implementation of {@link SqlExecutionBridge}.
 * Registered exclusively in {@code META-INF/database.xml}.
 */
public final class DatabasePluginSqlExecutionBridge implements IdeDatabaseSqlExecutionBridge, Disposable {

    private static final Logger LOG = Logger.getInstance(DatabasePluginSqlExecutionBridge.class);
    private static final int MAX_HEX_PREVIEW_BYTES = 32;
    private static final int MAX_COMPLETION_TABLES = 2000;
    private static final int MAX_COMPLETION_ROUTINES = 500;
    private static final int MAX_FALLBACK_NAMESPACES = 5;

    private final Project project;
    private final AtomicBoolean syncingAttachedConsole = new AtomicBoolean(false);
    private final Map<String, String> detectedVersions = new ConcurrentHashMap<>();

    public DatabasePluginSqlExecutionBridge(@NotNull Project project) {
        this.project = project;
        subscribeConsoleAttachEvents(project);
    }

    private void subscribeConsoleAttachEvents(@NotNull Project project) {
        try {
            project.getMessageBus().connect(this).subscribe(
                DatabaseSession.getTopic(),
                new DatabaseSessionStateListener() {
                    @Override
                    public void clientAttached(@NotNull VisibleDatabaseSessionClient client) {
                        notifyMapperXmlConsoleChanged(client);
                    }

                    @Override
                    public void clientReattached(@NotNull VisibleDatabaseSessionClient client,
                                                 @NotNull DatabaseSession oldSession,
                                                 @NotNull DatabaseSession newSession) {
                        notifyMapperXmlConsoleChanged(client);
                    }

                    @Override
                    public void clientDetached(@NotNull VisibleDatabaseSessionClient client) {
                        notifyMapperXmlConsoleChanged(client);
                    }

                    @Override
                    public void renamed(@NotNull DatabaseSession session) {
                    }

                    @Override
                    public void connected(@NotNull DatabaseSession session) {
                        if (!project.isDisposed()) {
                            scheduleVersionRefreshNotification();
                        }
                    }

                    @Override
                    public void disconnected(@NotNull DatabaseSession session) {
                    }

                    @Override
                    public void stateChanged(@NotNull ChangeEvent event) {
                    }
                }
            );
        } catch (Throwable ex) {
            LOG.debug("Unable to subscribe to DatabaseSessionStateListener for console schema sync", ex);
        }
    }

    private void notifyMapperXmlConsoleChanged(@Nullable VisibleDatabaseSessionClient client) {
        if (project.isDisposed() || syncingAttachedConsole.get() || !(client instanceof DatabaseSessionClientWithFile fileClient)) {
            return;
        }
        VirtualFile vf = fileClient.getVirtualFile();
        if (vf == null || !vf.isValid() || !"xml".equalsIgnoreCase(vf.getExtension())) {
            return;
        }
        Runnable task = () -> {
            if (!project.isDisposed() && vf.isValid()) {
                EditorNotifications.getInstance(project).updateNotifications(vf);
            }
        };
        if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
            task.run();
        } else {
            ApplicationManager.getApplication().invokeLater(task, ModalityState.nonModal());
        }
    }

    @Override
    public void dispose() {
    }

    @Override
    public boolean isDatabasePluginAvailable() {
        return true;
    }

    @Override
    public boolean supportsOpenInConsole(@NotNull String dataSourceId) {
        return true;
    }

    @Override
    public @NotNull List<DataSourceDescriptor> listDataSources() {
        List<DataSourceDescriptor> result = new ArrayList<>();
        DbPsiFacade facade = DbPsiFacade.getInstance(project);
        if (facade == null) {
            return result;
        }
        for (DbDataSource dbDs : facade.getDataSources()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            if (local == null) {
                continue;
            }
            String id = local.getUniqueId();
            if (id == null || id.isBlank()) {
                continue;
            }
            String name = local.getName() != null ? local.getName() : id;
            Dbms dbms = local.getDbms();
            String dbmsName = dbms != null ? dbms.getDisplayName() : "";
            String groupPath = normalizeGroupPath(local.getGroupName());
            List<SchemaDescriptor> schemas = collectSchemas(dbDs, local);
            result.add(new DataSourceDescriptor(
                id,
                name,
                dbmsName,
                local.getUrl(),
                local.isReadOnly(),
                local.getIcon(),
                groupPath,
                schemas
            ));
        }
        return result;
    }

    @Override
    public @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return List.of();
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        return collectSchemas(dbDs, local);
    }

    @Override
    public @NotNull List<TableDescriptor> listTables(@NotNull String dataSourceId, @Nullable String schemaKey) {
        return ReadAction.compute(() -> {
            DbDataSource dbDs = findDbDataSource(dataSourceId);
            if (dbDs == null) {
                return List.of();
            }
            List<DasNamespace> targetNamespaces = resolveTargetNamespaces(dbDs, schemaKey);
            if (targetNamespaces.isEmpty()) {
                return List.of();
            }
            List<TableDescriptor> out = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (DasNamespace ns : targetNamespaces) {
                String schemaDisplay = buildSchemaDisplayName(ns);
                collectTableChildren(ns, ObjectKind.TABLE, "TABLE", schemaDisplay, seen, out);
                if (out.size() >= MAX_COMPLETION_TABLES) {
                    break;
                }
                collectTableChildren(ns, ObjectKind.VIEW, "VIEW", schemaDisplay, seen, out);
                if (out.size() >= MAX_COMPLETION_TABLES) {
                    break;
                }
            }
            out.sort(Comparator.comparing(TableDescriptor::name, String.CASE_INSENSITIVE_ORDER));
            return out;
        });
    }

    @Override
    public @NotNull List<ColumnDescriptor> listColumns(@NotNull String dataSourceId,
                                                       @Nullable String schemaKey,
                                                       @NotNull String tableName) {
        if (tableName == null || tableName.isBlank()) {
            return List.of();
        }
        String cleanTable = tableName.trim();
        return ReadAction.compute(() -> {
            DbDataSource dbDs = findDbDataSource(dataSourceId);
            if (dbDs == null) {
                return List.of();
            }
            DasTable table = resolveTableObject(dbDs, schemaKey, cleanTable);
            if (table == null) {
                return List.of();
            }
            Set<String> pkCols = collectPrimaryKeyColumns(table);
            JBIterable<? extends DasColumn> cols = DasUtil.getColumns(table);
            if (cols == null) {
                return List.of();
            }
            String resolvedTableName = table.getName() != null ? table.getName() : cleanTable;
            List<ColumnDescriptor> out = new ArrayList<>();
            for (DasColumn col : cols) {
                if (col == null || col.getName() == null || col.getName().isBlank()) {
                    continue;
                }
                String colName = col.getName();
                String dataType = formatDasColumnType(col);
                boolean nullable = !col.isNotNull();
                boolean primaryKey = pkCols.contains(colName.toLowerCase(Locale.ROOT));
                boolean autoGenerated = false;
                try {
                    autoGenerated = DasUtil.isAutoGenerated(col);
                } catch (RuntimeException ignored) {
                }
                String comment = trimToNull(col.getComment());
                out.add(new ColumnDescriptor(colName, resolvedTableName, dataType, nullable, primaryKey, autoGenerated, comment));
            }
            return out;
        });
    }

    @Override
    public @NotNull List<RoutineDescriptor> listRoutines(@NotNull String dataSourceId, @Nullable String schemaKey) {
        return ReadAction.compute(() -> {
            DbDataSource dbDs = findDbDataSource(dataSourceId);
            if (dbDs == null) {
                return List.of();
            }
            List<DasNamespace> targetNamespaces = resolveTargetNamespaces(dbDs, schemaKey);
            if (targetNamespaces.isEmpty()) {
                return List.of();
            }
            List<RoutineDescriptor> out = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (DasNamespace ns : targetNamespaces) {
                String schemaDisplay = buildSchemaDisplayName(ns);
                try {
                    JBIterable<? extends DasObject> routines = ns.getDasChildren(ObjectKind.ROUTINE);
                    if (routines == null) {
                        continue;
                    }
                    for (DasObject obj : routines) {
                        if (obj == null || obj.getName() == null || obj.getName().isBlank()) {
                            continue;
                        }
                        String name = obj.getName();
                        String dedupKey = schemaDisplay.toLowerCase(Locale.ROOT) + "." + name.toLowerCase(Locale.ROOT);
                        if (seen.add(dedupKey)) {
                            out.add(new RoutineDescriptor(name, trimToNull(schemaDisplay), "ROUTINE", trimToNull(invokeStringGetter(obj, "getComment"))));
                            if (out.size() >= MAX_COMPLETION_ROUTINES) {
                                return out;
                            }
                        }
                    }
                } catch (RuntimeException ex) {
                    LOG.debug("Failed to enumerate routines in schema " + schemaDisplay, ex);
                }
            }
            out.sort(Comparator.comparing(RoutineDescriptor::name, String.CASE_INSENSITIVE_ORDER));
            return out;
        });
    }

    @Override
    public int getLoadedTableCount(@NotNull String dataSourceId, @Nullable String schemaKey) {
        return ReadAction.compute(() -> {
            DbDataSource dbDs = findDbDataSource(dataSourceId);
            if (dbDs == null) {
                return 0;
            }
            List<DasNamespace> namespaces = resolveTargetNamespaces(dbDs, schemaKey);
            int count = 0;
            for (DasNamespace ns : namespaces) {
                count += countTableChildren(ns, ObjectKind.TABLE);
                count += countTableChildren(ns, ObjectKind.VIEW);
            }
            return count;
        });
    }

    @Override
    public @NotNull SqlSchemaMetadata resolveSchemaMetadata(@NotNull String dataSourceId,
                                                            @Nullable String schemaKey) {
        return ReadAction.compute(() -> {
            DbDataSource dbDs = findDbDataSource(dataSourceId);
            if (dbDs == null) {
                return SqlSchemaMetadata.EMPTY;
            }
            List<DasNamespace> defaultNamespaces = resolveTargetNamespaces(dbDs, schemaKey);
            if (defaultNamespaces.isEmpty()) {
                return SqlSchemaMetadata.EMPTY;
            }
            boolean hasAnyTable = false;
            for (DasNamespace ns : defaultNamespaces) {
                if (hasAnyTableOrView(ns)) {
                    hasAnyTable = true;
                    break;
                }
            }
            if (!hasAnyTable) {
                return SqlSchemaMetadata.EMPTY;
            }

            return new SqlSchemaMetadata() {
                @Override
                public boolean hasLoadedTables() {
                    return true;
                }

                @Override
                public @NotNull TableLookup lookupTable(@Nullable String explicitSchema, @NotNull String tableName) {
                    return ReadAction.compute(() -> {
                        DbDataSource liveDs = findDbDataSource(dataSourceId);
                        if (liveDs == null) {
                            return TableLookup.UNKNOWN;
                        }
                        List<DasNamespace> targetNs;
                        if (explicitSchema != null && !explicitSchema.isBlank()) {
                            DasNamespace explicit = findNamespace(liveDs, explicitSchema);
                            if (explicit == null || !hasAnyTableOrView(explicit)) {
                                return TableLookup.UNKNOWN;
                            }
                            targetNs = List.of(explicit);
                        } else {
                            targetNs = resolveTargetNamespaces(liveDs, schemaKey);
                            boolean anyLoaded = false;
                            for (DasNamespace ns : targetNs) {
                                if (hasAnyTableOrView(ns)) {
                                    anyLoaded = true;
                                    break;
                                }
                            }
                            if (!anyLoaded) {
                                return TableLookup.UNKNOWN;
                            }
                        }
                        for (DasNamespace ns : targetNs) {
                            if (findTableInNamespace(ns, tableName) != null) {
                                return TableLookup.EXISTS;
                            }
                        }
                        return TableLookup.NOT_FOUND;
                    });
                }

                @Override
                public @Nullable Collection<String> getTableColumns(@Nullable String explicitSchema, @NotNull String tableName) {
                    return ReadAction.compute(() -> {
                        DbDataSource liveDs = findDbDataSource(dataSourceId);
                        if (liveDs == null) {
                            return null;
                        }
                        String effectiveSchema = (explicitSchema != null && !explicitSchema.isBlank())
                            ? explicitSchema
                            : schemaKey;
                        DasTable table = resolveTableObject(liveDs, effectiveSchema, tableName.trim());
                        if (table == null) {
                            return null;
                        }
                        JBIterable<? extends DasColumn> cols = DasUtil.getColumns(table);
                        if (cols == null) {
                            return null;
                        }
                        List<String> names = new ArrayList<>();
                        for (DasColumn col : cols) {
                            if (col != null && col.getName() != null && !col.getName().isBlank()) {
                                names.add(col.getName());
                            }
                        }
                        return names.isEmpty() ? null : names;
                    });
                }

                @Override
                public @NotNull Collection<String> getAvailableTableNames(@Nullable String explicitSchema) {
                    String effectiveSchema = (explicitSchema != null && !explicitSchema.isBlank())
                        ? explicitSchema
                        : schemaKey;
                    List<TableDescriptor> tables = listTables(dataSourceId, effectiveSchema);
                    List<String> names = new ArrayList<>(tables.size());
                    for (TableDescriptor td : tables) {
                        if (td != null && !td.name().isBlank()) {
                            names.add(td.name());
                        }
                    }
                    return names;
                }
            };
        });
    }

    private static boolean hasAnyTableOrView(@NotNull DasNamespace ns) {
        return hasAnyChild(ns, ObjectKind.TABLE) || hasAnyChild(ns, ObjectKind.VIEW);
    }

    private static boolean hasAnyChild(@NotNull DasNamespace ns, @NotNull ObjectKind kind) {
        try {
            JBIterable<? extends DasObject> children = ns.getDasChildren(kind);
            return children != null && children.iterator().hasNext();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static int countTableChildren(@NotNull DasNamespace ns, @NotNull ObjectKind kind) {
        try {
            JBIterable<? extends DasObject> children = ns.getDasChildren(kind);
            if (children == null) {
                return 0;
            }
            int count = 0;
            for (DasObject obj : children) {
                if (obj instanceof DasTable) {
                    count++;
                    if (count >= MAX_COMPLETION_TABLES) {
                        break;
                    }
                }
            }
            return count;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private @NotNull List<DasNamespace> resolveTargetNamespaces(@NotNull DbDataSource dbDs, @Nullable String schemaKey) {
        if (schemaKey != null && !schemaKey.isBlank()) {
            DasNamespace explicit = findNamespace(dbDs, schemaKey);
            return explicit != null ? List.of(explicit) : List.of();
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local != null && local.getUrl() != null) {
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(local.getUrl());
            if (parsed != null) {
                String urlDb = parsed.schema() != null && !parsed.schema().isBlank()
                    ? parsed.schema()
                    : parsed.database();
                if (urlDb != null && !urlDb.isBlank()) {
                    DasNamespace fromUrl = findNamespace(dbDs, urlDb);
                    if (fromUrl != null) {
                        return List.of(fromUrl);
                    }
                }
            }
        }
        List<DasNamespace> all = collectNamespaceObjects(dbDs, local);
        List<DasNamespace> nonSystem = new ArrayList<>();
        for (DasNamespace ns : all) {
            String display = buildSchemaDisplayName(ns);
            if (!display.isBlank() && !DataSourceRanker.isSystemSchema(display)) {
                nonSystem.add(ns);
                if (nonSystem.size() >= MAX_FALLBACK_NAMESPACES) {
                    break;
                }
            }
        }
        if (!nonSystem.isEmpty()) {
            return nonSystem;
        }
        return all.size() <= MAX_FALLBACK_NAMESPACES ? all : all.subList(0, MAX_FALLBACK_NAMESPACES);
    }

    private static void collectTableChildren(@NotNull DasNamespace ns,
                                             @NotNull ObjectKind kind,
                                             @NotNull String kindLabel,
                                             @NotNull String schemaDisplay,
                                             @NotNull Set<String> seen,
                                             @NotNull List<TableDescriptor> out) {
        try {
            JBIterable<? extends DasObject> children = ns.getDasChildren(kind);
            if (children == null) {
                return;
            }
            for (DasObject obj : children) {
                if (!(obj instanceof DasTable table)) {
                    continue;
                }
                String name = table.getName();
                if (name == null || name.isBlank()) {
                    continue;
                }
                String dedupKey = schemaDisplay.toLowerCase(Locale.ROOT) + "." + name.toLowerCase(Locale.ROOT);
                if (seen.add(dedupKey)) {
                    out.add(new TableDescriptor(name, trimToNull(schemaDisplay), kindLabel, trimToNull(table.getComment())));
                    if (out.size() >= MAX_COMPLETION_TABLES) {
                        return;
                    }
                }
            }
        } catch (RuntimeException ex) {
            LOG.debug("Failed to enumerate " + kindLabel + " objects in schema " + schemaDisplay, ex);
        }
    }

    private @Nullable DasTable resolveTableObject(@NotNull DbDataSource dbDs,
                                                  @Nullable String schemaKey,
                                                  @NotNull String tableName) {
        List<DasNamespace> namespaces = resolveTargetNamespaces(dbDs, schemaKey);
        for (DasNamespace ns : namespaces) {
            DasTable found = findTableInNamespace(ns, tableName);
            if (found != null) {
                return found;
            }
        }
        if (schemaKey == null || schemaKey.isBlank()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            for (DasNamespace ns : collectNamespaceObjects(dbDs, local)) {
                DasTable found = findTableInNamespace(ns, tableName);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static @Nullable DasTable findTableInNamespace(@NotNull DasNamespace ns, @NotNull String tableName) {
        DasTable table = findChildCaseInsensitive(ns, ObjectKind.TABLE, tableName);
        if (table != null) {
            return table;
        }
        return findChildCaseInsensitive(ns, ObjectKind.VIEW, tableName);
    }

    private static @Nullable DasTable findChildCaseInsensitive(@NotNull DasNamespace ns,
                                                               @NotNull ObjectKind kind,
                                                               @NotNull String tableName) {
        try {
            DasTable exact = DasUtil.findChild(ns, DasTable.class, kind, tableName);
            if (exact != null) {
                return exact;
            }
            String lower = tableName.toLowerCase(Locale.ROOT);
            if (!lower.equals(tableName)) {
                DasTable byLower = DasUtil.findChild(ns, DasTable.class, kind, lower);
                if (byLower != null) {
                    return byLower;
                }
            }
            String upper = tableName.toUpperCase(Locale.ROOT);
            if (!upper.equals(tableName)) {
                DasTable byUpper = DasUtil.findChild(ns, DasTable.class, kind, upper);
                if (byUpper != null) {
                    return byUpper;
                }
            }
            JBIterable<? extends DasObject> children = ns.getDasChildren(kind);
            if (children != null) {
                for (DasObject obj : children) {
                    if (obj instanceof DasTable t && t.getName() != null && tableName.equalsIgnoreCase(t.getName())) {
                        return t;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static @NotNull Set<String> collectPrimaryKeyColumns(@NotNull DasTable table) {
        Set<String> pkCols = new LinkedHashSet<>();
        try {
            DasTableKey pk = DasUtil.getPrimaryKey(table);
            if (pk == null) {
                return pkCols;
            }
            MultiRef<? extends DasTypedObject> ref = pk.getColumnsRef();
            if (ref == null) {
                return pkCols;
            }
            MultiRef.It<? extends DasTypedObject> it = ref.iterate();
            while (it != null && it.hasNext()) {
                String colName = it.next();
                if (colName != null && !colName.isBlank()) {
                    pkCols.add(colName.toLowerCase(Locale.ROOT));
                }
            }
        } catch (RuntimeException ignored) {
        }
        return pkCols;
    }

    private static @NotNull String formatDasColumnType(@NotNull DasColumn col) {
        try {
            if (col.getDasType() == null) {
                return "";
            }
            DataType dt = col.getDasType().toDataType();
            if (dt == null || dt.typeName == null || dt.typeName.isBlank()) {
                return "";
            }
            StringBuilder sb = new StringBuilder(dt.typeName);
            int len = dt.getLength();
            int scale = dt.getScale();
            if (len > 0) {
                sb.append('(').append(len);
                if (scale > 0) {
                    sb.append(',').append(scale);
                }
                sb.append(')');
            }
            return sb.toString();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static @Nullable String invokeStringGetter(@NotNull Object target, @NotNull String methodName) {
        try {
            Object res = target.getClass().getMethod(methodName).invoke(target);
            return res instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable String trimToNull(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public @NotNull Map<String, Map<String, Integer>> matchTablesByDataSource(@NotNull Collection<String> tableNames) {
        if (tableNames.isEmpty()) {
            return Map.of();
        }
        DbPsiFacade facade = DbPsiFacade.getInstance(project);
        if (facade == null) {
            return Map.of();
        }
        List<String> cleanTables = new ArrayList<>();
        Set<String> dedup = new LinkedHashSet<>();
        for (String t : tableNames) {
            if (t == null || t.isBlank()) {
                continue;
            }
            String trimmed = t.trim();
            if (dedup.add(trimmed.toLowerCase(Locale.ROOT))) {
                cleanTables.add(trimmed);
                if (cleanTables.size() >= 20) {
                    break;
                }
            }
        }
        if (cleanTables.isEmpty()) {
            return Map.of();
        }

        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (DbDataSource dbDs : facade.getDataSources()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            if (local == null) {
                continue;
            }
            String dsId = local.getUniqueId();
            if (dsId == null || dsId.isBlank()) {
                continue;
            }
            List<DasNamespace> namespaces = collectNamespaceObjects(dbDs, local);
            if (namespaces.isEmpty()) {
                continue;
            }
            Map<String, Integer> hitsBySchema = new LinkedHashMap<>();
            for (DasNamespace ns : namespaces) {
                String display = buildSchemaDisplayName(ns);
                if (display.isBlank() || hitsBySchema.containsKey(display)) {
                    continue;
                }
                int hits = 0;
                for (String tableName : cleanTables) {
                    if (hasTableInNamespace(ns, tableName)) {
                        hits++;
                    }
                }
                if (hits > 0) {
                    hitsBySchema.put(display, hits);
                }
            }
            if (!hitsBySchema.isEmpty()) {
                result.put(dsId, hitsBySchema);
            }
        }
        return result;
    }

    private static boolean hasTableInNamespace(@NotNull DasNamespace ns, @NotNull String tableName) {
        try {
            if (DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, tableName) != null) {
                return true;
            }
            String lower = tableName.toLowerCase(Locale.ROOT);
            if (!lower.equals(tableName)
                && DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, lower) != null) {
                return true;
            }
            String upper = tableName.toUpperCase(Locale.ROOT);
            if (!upper.equals(tableName)
                && DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, upper) != null) {
                return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private @NotNull List<DasNamespace> collectNamespaceObjects(@NotNull DbDataSource dbDs,
                                                                @Nullable LocalDataSource local) {
        List<DasNamespace> namespaces = new ArrayList<>();
        TreePattern scope = local != null ? local.getIntrospectionScope() : null;
        if (scope != null) {
            try {
                JBIterable<? extends DasNamespace> visible = DbImplUtilCore.getNamespaces(dbDs, scope);
                if (visible != null) {
                    for (DasNamespace ns : visible) {
                        if (ns != null && ns.getName() != null && !ns.getName().isBlank()) {
                            namespaces.add(ns);
                        }
                    }
                }
            } catch (RuntimeException ex) {
                LOG.debug("Failed to enumerate visible namespaces for datasource " + dbDs.getName(), ex);
            }
        }
        if (namespaces.isEmpty()) {
            try {
                JBIterable<? extends DasNamespace> iterable = DasUtil.getSchemas(dbDs);
                if (iterable != null) {
                    for (DasNamespace ns : iterable) {
                        if (ns != null && ns.getName() != null && !ns.getName().isBlank()) {
                            namespaces.add(ns);
                        }
                    }
                }
            } catch (RuntimeException ex) {
                LOG.debug("Failed to enumerate schemas for datasource " + dbDs.getName(), ex);
            }
        }
        return namespaces;
    }

    private @NotNull List<SchemaDescriptor> collectSchemas(@NotNull DbDataSource dbDs,
                                                           @Nullable LocalDataSource local) {
        Map<String, SchemaDescriptor> schemas = new LinkedHashMap<>();
        for (DasNamespace ns : collectNamespaceObjects(dbDs, local)) {
            addSchemaDescriptor(schemas, ns);
        }
        // Fallback: if the DataSource has not been introspected yet, surface the database/schema
        // declared directly in its JDBC URL so the Schema box is not blank on first open.
        if (schemas.isEmpty() && local != null && local.getUrl() != null) {
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(local.getUrl());
            if (parsed != null) {
                String urlDb = parsed.schema() != null && !parsed.schema().isBlank()
                    ? parsed.schema()
                    : parsed.database();
                if (urlDb != null && !urlDb.isBlank()) {
                    schemas.putIfAbsent(urlDb, new SchemaDescriptor(urlDb, urlDb, DatabaseIcons.Schema));
                }
            }
        }
        List<SchemaDescriptor> list = new ArrayList<>(schemas.values());
        list.sort(Comparator.comparing(SchemaDescriptor::displayName, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    private static void addSchemaDescriptor(@NotNull Map<String, SchemaDescriptor> target,
                                            @Nullable DasNamespace ns) {
        if (ns == null || ns.getName() == null || ns.getName().isBlank()) {
            return;
        }
        String display = buildSchemaDisplayName(ns);
        if (!display.isBlank()) {
            target.putIfAbsent(display, new SchemaDescriptor(display, display, DatabaseIcons.Schema));
        }
    }

    private static @Nullable String normalizeGroupPath(@Nullable String rawGroupName) {
        if (rawGroupName == null) {
            return null;
        }
        String trimmed = rawGroupName.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public @Nullable String suggestFormatterDialect(@NotNull String dataSourceId) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return null;
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return null;
        }
        return detectDialectKey(local);
    }

    @Override
    public @Nullable String getDatabaseVersion(@NotNull String dataSourceId) {
        if (dataSourceId.isBlank()) {
            return null;
        }
        String cached = detectedVersions.get(dataSourceId);
        if (cached != null) {
            return cached;
        }
        String detected = ReadAction.compute(() -> {
            DbDataSource dbDs = findDbDataSource(dataSourceId);
            if (dbDs == null) {
                return null;
            }
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            return probeInMemoryDatabaseVersion(dbDs, local);
        });
        if (detected != null) {
            detectedVersions.put(dataSourceId, detected);
        }
        return detected;
    }

    private static @Nullable String probeInMemoryDatabaseVersion(@NotNull DbDataSource dbDs,
                                                                 @Nullable LocalDataSource local) {
        String ver = extractValidVersionFromGetters(
            dbDs,
            "getDatabaseVersion", "getDbmsVersion", "getServerVersion", "getVersion"
        );
        if (ver != null) {
            return ver;
        }
        if (local != null) {
            ver = extractValidVersionFromGetters(
                local,
                "getDbmsVersion", "getDatabaseVersion", "getServerVersion", "getDatabaseProductVersion", "getVersion"
            );
            if (ver != null) {
                return ver;
            }
            Object dbmsInfo = invokeNoArgGetter(local, "getDbmsInfo");
            if (dbmsInfo != null) {
                ver = extractValidVersionFromGetters(dbmsInfo, "getVersion", "getDbmsVersion", "getServerVersion");
                if (ver != null) {
                    return ver;
                }
            }
        }
        Object model = invokeNoArgGetter(dbDs, "getModel");
        if (model != null) {
            ver = extractValidVersionFromGetters(model, "getDatabaseVersion", "getDbmsVersion", "getVersion");
            if (ver != null) {
                return ver;
            }
        }
        return null;
    }

    private static @Nullable String extractValidVersionFromGetters(@NotNull Object target,
                                                                   @NotNull String... methodNames) {
        for (String methodName : methodNames) {
            Object raw = invokeNoArgGetter(target, methodName);
            if (raw == null) {
                continue;
            }
            String text = raw.toString();
            if (text != null && DbVersion.parse(text) != null) {
                return text.trim();
            }
        }
        return null;
    }

    private static @Nullable Object invokeNoArgGetter(@NotNull Object target, @NotNull String methodName) {
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void captureLiveDatabaseVersion(@NotNull String dataSourceId, @Nullable RemoteConnection remoteConn) {
        if (remoteConn == null || dataSourceId.isBlank()) {
            return;
        }
        try {
            RemoteDatabaseMetaData dbMeta = remoteConn.getMetaData();
            if (dbMeta == null) {
                return;
            }
            String productVersion = extractValidVersionFromGetters(dbMeta, "getDatabaseProductVersion");
            if (productVersion == null) {
                Object majorObj = invokeNoArgGetter(dbMeta, "getDatabaseMajorVersion");
                Object minorObj = invokeNoArgGetter(dbMeta, "getDatabaseMinorVersion");
                int major = majorObj instanceof Number n ? n.intValue() : 0;
                int minor = minorObj instanceof Number n ? n.intValue() : 0;
                if (major > 0) {
                    productVersion = major + "." + Math.max(0, minor);
                } else {
                    return;
                }
            }
            String normalized = productVersion.trim();
            String prev = detectedVersions.put(dataSourceId, normalized);
            if (!Objects.equals(prev, normalized)) {
                scheduleVersionRefreshNotification();
            }
        } catch (Throwable ignored) {
        }
    }

    private void scheduleVersionRefreshNotification() {
        if (project.isDisposed()) {
            return;
        }
        Runnable task = () -> {
            if (!project.isDisposed()) {
                EditorNotifications.getInstance(project).updateAllNotifications();
                DaemonCodeAnalyzer.getInstance(project).restart();
            }
        };
        if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
            task.run();
        } else {
            ApplicationManager.getApplication().invokeLater(task, ModalityState.nonModal());
        }
    }

    private static @Nullable String detectDialectKey(@NotNull LocalDataSource local) {
        Dbms dbms = local.getDbms();
        if (dbms != null) {
            if (dbms.isMysql()) {
                return "mysql";
            }
            if (dbms.isPostgres()) {
                return "postgresql";
            }
            if (dbms.isOracle()) {
                return "oracle";
            }
            if (dbms.isSqlite()) {
                return "sqlite";
            }
            if (dbms.isH2()) {
                return "h2";
            }
            if (dbms.isDb2()) {
                return "db2";
            }
            if (dbms.isClickHouse()) {
                return "clickhouse";
            }
            String name = dbms.getName() == null ? "" : dbms.getName().toLowerCase(Locale.ROOT);
            if (name.contains("mssql") || name.contains("sqlserver")) {
                return "sqlserver";
            }
            if (name.contains("maria")) {
                return "mariadb";
            }
            if (name.contains("snowflake")) {
                return "snowflake";
            }
            if (name.contains("bigquery")) {
                return "bigquery";
            }
            if (name.contains("doris")) {
                return "doris";
            }
            if (name.contains("starrocks")) {
                return "starrocks";
            }
            if (name.contains("dameng") || name.equals("dm")) {
                return "dm";
            }
        }
        String url = local.getUrl();
        if (url != null) {
            String lower = url.toLowerCase(Locale.ROOT);
            if (lower.contains(":mysql") || lower.contains(":mariadb") || lower.contains(":oceanbase")) {
                return "mysql";
            }
            if (lower.contains(":postgresql") || lower.contains(":postgres") || lower.contains(":kingbase")) {
                return "postgresql";
            }
            if (lower.contains(":oracle")) {
                return "oracle";
            }
            if (lower.contains(":dm:")) {
                return "dm";
            }
            if (lower.contains(":sqlserver")) {
                return "sqlserver";
            }
            if (lower.contains(":sqlite")) {
                return "sqlite";
            }
            if (lower.contains(":h2:")) {
                return "h2";
            }
            if (lower.contains(":clickhouse")) {
                return "clickhouse";
            }
        }
        return null;
    }

    private record ExecutionTarget(@Nullable LocalDataSource local,
                                   @Nullable SearchPath searchPath,
                                   @Nullable ObjectPath destination,
                                   @Nullable String dialectKey,
                                   @Nullable String namespaceName,
                                   @Nullable String parentNamespaceName,
                                   @Nullable String errorMessage) {
    }

    private @NotNull ExecutionTarget resolveExecutionTarget(@NotNull String dataSourceId,
                                                            @Nullable String schemaKey) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return new ExecutionTarget(null, null, null, null, null, null, "Data source not found: " + dataSourceId);
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return new ExecutionTarget(null, null, null, null, null, null, "Selected data source is not a JDBC local data source.");
        }
        DasNamespace selectedNs = findNamespace(dbDs, schemaKey);
        SearchPath searchPath = selectedNs != null ? DbImplUtilCore.getSearchPath(dbDs, selectedNs) : null;
        ObjectPath destination = searchPath != null ? searchPath.getCurrent() : null;
        String namespaceName = selectedNs != null ? selectedNs.getName() : null;
        String parentNamespaceName = null;
        if (selectedNs != null) {
            DasObject parent = selectedNs.getDasParent();
            if (parent instanceof DasNamespace parentNs) {
                parentNamespaceName = parentNs.getName();
            }
        }
        return new ExecutionTarget(
            local,
            searchPath,
            destination,
            detectDialectKey(local),
            namespaceName,
            parentNamespaceName,
            null
        );
    }

    @Override
    public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                   @Nullable Consumer<Runnable> cancelHookRegistrar) {
        long startNs = System.nanoTime();
        ExecutionTarget target = ReadAction.compute(() -> resolveExecutionTarget(request.dataSourceId(), request.schemaKey()));
        if (target.errorMessage() != null || target.local() == null) {
            String err = target.errorMessage() != null ? target.errorMessage() : "Data source unavailable.";
            return SqlExecutionOutcome.failure(err, elapsedMs(startNs));
        }

        LocalDataSource local = target.local();
        SearchPath searchPath = target.searchPath();
        ObjectPath destination = target.destination();

        DatabaseConnectionManager.Builder builder = DatabaseConnectionManager.getInstance()
            .build(project, local)
            .setAskPassword(true);
        if (destination != null) {
            builder.setDestination(destination);
        }

        try (GuardedRef<DatabaseConnection> connRef = createConnectionBlocking(builder)) {
            DatabaseConnection dbConn = connRef.get();
            if (dbConn == null) {
                return SqlExecutionOutcome.failure("Failed to acquire database connection.", elapsedMs(startNs));
            }
            if (searchPath != null) {
                try {
                    DbImplUtil.switchSchemaThroughJdbc(searchPath, dbConn, local);
                } catch (SQLException | RuntimeException ex) {
                    LOG.debug("IDE JDBC schema switch skipped/failed for " + request.schemaKey(), ex);
                }
            }
            RemoteConnection remoteConn = dbConn.getRemoteConnection();
            if (remoteConn == null) {
                return SqlExecutionOutcome.failure("Remote JDBC connection is unavailable.", elapsedMs(startNs));
            }
            captureLiveDatabaseVersion(request.dataSourceId(), remoteConn);
            applyExplicitSchemaSwitch(remoteConn, target, request.schemaKey());
            RemoteStatement stmt = remoteConn.createStatement();
            if (cancelHookRegistrar != null) {
                cancelHookRegistrar.accept(() -> {
                    try {
                        stmt.cancel();
                    } catch (Exception ignored) {
                    }
                });
            }
            try {
                int maxRows = request.maxRows();
                if (maxRows > 0) {
                    try {
                        stmt.setMaxRows(maxRows + 1);
                    } catch (SQLException | RemoteException ignored) {
                        // Some drivers do not support setMaxRows; enforce limit while iterating below
                    }
                }
                boolean hasResultSet = stmt.execute(request.sql());
                if (hasResultSet) {
                    RemoteResultSet rs = stmt.getResultSet();
                    if (rs == null) {
                        return SqlExecutionOutcome.resultSet(List.of(), List.of(), List.of(), false, elapsedMs(startNs));
                    }
                    try {
                        String dialectId = suggestFormatterDialect(request.dataSourceId());
                        return readResultSet(rs, maxRows, startNs, request.dataSourceId(), request.schemaKey(), request.sql(), dialectId);
                    } finally {
                        try {
                            rs.close();
                        } catch (Exception ignored) {
                        }
                    }
                } else {
                    int updateCount = stmt.getUpdateCount();
                    return SqlExecutionOutcome.updateCount(Math.max(0, updateCount), elapsedMs(startNs));
                }
            } finally {
                try {
                    stmt.close();
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ex) {
            return SqlExecutionOutcome.failure(formatExecutionError(ex), elapsedMs(startNs));
        }
    }

    private static void applyExplicitSchemaSwitch(@NotNull RemoteConnection remoteConn,
                                                  @NotNull ExecutionTarget target,
                                                  @Nullable String schemaKey) {
        List<String> switchStatements = SqlSchemaSwitchPlanner.buildSwitchStatements(
            target.dialectKey(),
            schemaKey,
            target.namespaceName(),
            target.parentNamespaceName()
        );
        if (switchStatements.isEmpty()) {
            return;
        }
        for (String switchSql : switchStatements) {
            RemoteStatement switchStmt = null;
            try {
                switchStmt = remoteConn.createStatement();
                switchStmt.execute(switchSql);
            } catch (SQLException | RemoteException | RuntimeException ex) {
                LOG.warn("Failed to switch active schema/database using [" + switchSql + "]", ex);
            } finally {
                if (switchStmt != null) {
                    try {
                        switchStmt.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    @Override
    public boolean openInConsole(@NotNull String dataSourceId,
                                 @Nullable String schemaKey,
                                 @NotNull String sql) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return false;
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return false;
        }
        DasObject namespace = findNamespace(dbDs, schemaKey);
        return DbUIUtil.openInConsole(project, local, namespace, sql, false) != null;
    }

    private @NotNull SqlExecutionOutcome readResultSet(@NotNull RemoteResultSet rs,
                                                       int maxRows,
                                                       long startNs,
                                                       @NotNull String dataSourceId,
                                                       @Nullable String schemaKey,
                                                       @NotNull String executedSql,
                                                       @Nullable String dialectId) throws RemoteException, SQLException {
        RemoteResultSetMetaData meta = rs.getMetaData();
        int colCount = meta != null ? meta.getColumnCount() : 0;
        List<String> colNames = new ArrayList<>(colCount);
        List<String> colOriginNames = new ArrayList<>(colCount);
        List<String> colOriginSchemas = new ArrayList<>(colCount);
        List<String> colTypes = new ArrayList<>(colCount);
        List<Integer> colJdbcTypes = new ArrayList<>(colCount);
        List<String> colTableNames = new ArrayList<>(colCount);
        Set<String> distinctTables = new LinkedHashSet<>();
        String inferredSchema = null;

        for (int i = 1; i <= colCount; i++) {
            String label = meta.getColumnLabel(i);
            String rawColName = meta.getColumnName(i);
            String origColName = invokeMetaString(meta, "getOriginalName", i);
            if (label == null || label.isBlank()) {
                label = rawColName;
            }
            colNames.add(label != null ? label : ("col_" + i));
            String effectiveOrigCol = (origColName != null && !origColName.isBlank())
                ? origColName.trim()
                : (rawColName != null ? rawColName.trim() : "");
            colOriginNames.add(effectiveOrigCol);
            String typeName = meta.getColumnTypeName(i);
            colTypes.add(typeName != null ? typeName : "");
            colJdbcTypes.add(invokeMetaInt(meta, "getColumnType", i, java.sql.Types.OTHER));
            String origTableName = invokeMetaString(meta, "getOriginalTableName", i);
            String tableName = (origTableName != null && !origTableName.isBlank())
                ? origTableName
                : invokeMetaString(meta, "getTableName", i);
            String normalizedTable = tableName != null ? tableName.trim() : "";
            colTableNames.add(normalizedTable);
            if (!normalizedTable.isEmpty()) {
                distinctTables.add(normalizedTable);
            }
            String colSchema = invokeMetaString(meta, "getSchemaName", i);
            if (colSchema == null || colSchema.isBlank()) {
                colSchema = invokeMetaString(meta, "getCatalogName", i);
            }
            String normalizedColSchema = colSchema != null ? colSchema.trim() : "";
            colOriginSchemas.add(normalizedColSchema);
            if (inferredSchema == null && !normalizedColSchema.isEmpty()) {
                inferredSchema = normalizedColSchema;
            }
        }

        String inferredTable = null;
        if (distinctTables.size() == 1) {
            inferredTable = distinctTables.iterator().next();
        } else if (distinctTables.isEmpty()) {
            List<SqlTableReferenceExtractor.SqlTableRef> refs = SqlTableReferenceExtractor.extractFromRawText(executedSql);
            if (refs.size() == 1) {
                inferredTable = refs.get(0).tableName();
                if (inferredSchema == null && refs.get(0).schemaQualifier() != null && !refs.get(0).schemaQualifier().isBlank()) {
                    inferredSchema = refs.get(0).schemaQualifier();
                }
            }
        }
        if (inferredSchema == null && schemaKey != null && !schemaKey.isBlank()) {
            inferredSchema = schemaKey.trim();
        }

        List<Boolean> colComputed = new ArrayList<>(colCount);
        List<Boolean> colGenerated = new ArrayList<>(colCount);
        populateComputedAndGeneratedFlags(dataSourceId, inferredSchema, colNames, colTableNames, colComputed, colGenerated);
        List<TableKeyInfo> tableKeys = readTableKeys(dataSourceId, inferredSchema, inferredTable);

        List<List<String>> displayRows = new ArrayList<>();
        List<List<Object>> rawRows = new ArrayList<>();
        boolean truncated = false;
        while (rs.next()) {
            if (maxRows > 0 && displayRows.size() >= maxRows) {
                truncated = true;
                break;
            }
            List<String> displayRow = new ArrayList<>(colCount);
            List<Object> rawRow = new ArrayList<>(colCount);
            for (int i = 1; i <= colCount; i++) {
                Object safeRaw = readSafeRawValue(rs, i);
                rawRow.add(safeRaw);
                displayRow.add(formatRawCellValue(safeRaw));
            }
            displayRows.add(displayRow);
            rawRows.add(rawRow);
        }
        return SqlExecutionOutcome.resultSetRich(
            colNames, colTypes, displayRows, truncated, elapsedMs(startNs),
            colJdbcTypes, colTableNames, colComputed, colGenerated, rawRows,
            inferredTable, inferredSchema, dialectId, tableKeys, colOriginNames, colOriginSchemas
        );
    }

    @Override
    public @NotNull ColumnCommentLookupResult fetchColumnComments(@NotNull String dataSourceId,
                                                                  @Nullable String defaultSchemaKey,
                                                                  @NotNull Collection<TableColumnLookup> tables) {
        if (tables.isEmpty()) {
            return ColumnCommentLookupResult.empty();
        }
        Map<String, Map<String, String>> commentsByTable = new LinkedHashMap<>();
        boolean metadataAccessible = false;
        boolean permissionDenied = false;
        String failureReason = null;

        // Deduplicate requested tables preserving order
        List<TableColumnLookup> distinctTables = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();
        for (TableColumnLookup req : tables) {
            if (req == null || req.tableName().isBlank()) {
                continue;
            }
            String sch = trimToNull(req.schemaName() != null ? req.schemaName() : defaultSchemaKey);
            String tbl = req.tableName().trim();
            String key = (sch == null ? "" : sch.toLowerCase(Locale.ROOT)) + "|" + tbl.toLowerCase(Locale.ROOT);
            if (seenKeys.add(key)) {
                distinctTables.add(new TableColumnLookup(sch, tbl));
            }
        }
        if (distinctTables.isEmpty()) {
            return ColumnCommentLookupResult.empty();
        }

        // Strategy 1: IDE introspected DAS model (0 network I/O)
        for (TableColumnLookup req : distinctTables) {
            List<ColumnDescriptor> dasCols = listColumns(dataSourceId, req.schemaName(), req.tableName());
            if (!dasCols.isEmpty()) {
                metadataAccessible = true;
                for (ColumnDescriptor col : dasCols) {
                    SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), col.name(), col.comment());
                }
            }
        }

        List<TableColumnLookup> missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
        if (missingTables.isEmpty()) {
            return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, false, null);
        }

        // Strategies 2-5: Live JDBC catalog queries, SHOW FULL COLUMNS, SHOW CREATE TABLE / sqlite_master, DatabaseMetaData
        ExecutionTarget target = ReadAction.compute(() -> resolveExecutionTarget(dataSourceId, defaultSchemaKey));
        if (target.local() == null) {
            return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, permissionDenied, target.errorMessage());
        }
        String dialectId = target.dialectKey();
        SqlColumnCommentQueryHelper.DialectFamily family = SqlColumnCommentQueryHelper.classifyDialect(dialectId);

        DatabaseConnectionManager.Builder builder = DatabaseConnectionManager.getInstance()
            .build(project, target.local())
            .setAskPassword(true);
        if (target.destination() != null) {
            builder.setDestination(target.destination());
        }

        try (GuardedRef<DatabaseConnection> connRef = createConnectionBlocking(builder)) {
            DatabaseConnection dbConn = connRef.get();
            if (dbConn == null) {
                return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, permissionDenied, "Failed to acquire database connection.");
            }
            if (target.searchPath() != null) {
                try {
                    DbImplUtil.switchSchemaThroughJdbc(target.searchPath(), dbConn, target.local());
                } catch (Throwable ignored) {
                }
            }
            RemoteConnection remoteConn = dbConn.getRemoteConnection();
            if (remoteConn == null) {
                return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, permissionDenied, "Remote JDBC connection is unavailable.");
            }
            applyExplicitSchemaSwitch(remoteConn, target, defaultSchemaKey);

            // Strategy 2: Dialect system catalog queries grouped by schema
            Map<String, List<String>> bySchema = groupMissingBySchema(missingTables);
            for (Map.Entry<String, List<String>> entry : bySchema.entrySet()) {
                String sch = entry.getKey().isEmpty() ? null : entry.getKey();
                List<String> tblList = entry.getValue();
                for (String catalogSql : SqlColumnCommentQueryHelper.buildCatalogQueries(dialectId, sch, tblList)) {
                    RemoteStatement st = null;
                    RemoteResultSet rs = null;
                    try {
                        st = remoteConn.createStatement();
                        rs = st.executeQuery(catalogSql);
                        int rowHits = 0;
                        while (rs != null && rs.next()) {
                            rowHits++;
                            String tbl = rs.getString(1);
                            String col = rs.getString(2);
                            String comment = rs.getString(3);
                            SqlColumnCommentQueryHelper.putComment(commentsByTable, tbl, col, comment);
                        }
                        if (rowHits > 0) {
                            metadataAccessible = true;
                        }
                        if (allTablesHaveComments(tblList, commentsByTable)) {
                            break;
                        }
                    } catch (Throwable ex) {
                        if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                            permissionDenied = true;
                            failureReason = formatExecutionError(ex);
                        }
                        LOG.debug("Catalog comment query failed [" + catalogSql + "]: " + ex.getMessage());
                    } finally {
                        closeQuietly(rs);
                        closeQuietly(st);
                    }
                }
            }

            // Strategy 3: MySQL-like SHOW FULL COLUMNS
            missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
            if (!missingTables.isEmpty() && family == SqlColumnCommentQueryHelper.DialectFamily.MYSQL_LIKE) {
                for (TableColumnLookup req : missingTables) {
                    String sql = SqlColumnCommentQueryHelper.buildMySqlShowFullColumnsSql(req.schemaName(), req.tableName());
                    RemoteStatement st = null;
                    RemoteResultSet rs = null;
                    try {
                        st = remoteConn.createStatement();
                        rs = st.executeQuery(sql);
                        int rowHits = 0;
                        while (rs != null && rs.next()) {
                            rowHits++;
                            String col = safeRemoteString(rs, "Field", 1);
                            String comment = safeRemoteString(rs, "Comment", 9);
                            SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), col, comment);
                        }
                        if (rowHits > 0) {
                            metadataAccessible = true;
                        }
                    } catch (Throwable ex) {
                        if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                            permissionDenied = true;
                            failureReason = formatExecutionError(ex);
                        }
                        LOG.debug("SHOW FULL COLUMNS failed for " + req.tableName() + ": " + ex.getMessage());
                    } finally {
                        closeQuietly(rs);
                        closeQuietly(st);
                    }
                }
            }

            // Strategy 4: SHOW CREATE TABLE (MySQL-like) or sqlite_master DDL parsing (SQLite)
            missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
            if (!missingTables.isEmpty() && (family == SqlColumnCommentQueryHelper.DialectFamily.MYSQL_LIKE
                || family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE)) {
                for (TableColumnLookup req : missingTables) {
                    String ddlSql = family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE
                        ? SqlColumnCommentQueryHelper.buildSqliteMasterSql(req.tableName())
                        : SqlColumnCommentQueryHelper.buildMySqlShowCreateTableSql(req.schemaName(), req.tableName());
                    RemoteStatement st = null;
                    RemoteResultSet rs = null;
                    try {
                        st = remoteConn.createStatement();
                        rs = st.executeQuery(ddlSql);
                        if (rs != null && rs.next()) {
                            metadataAccessible = true;
                            String ddl = family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE
                                ? rs.getString(1)
                                : rs.getString(2);
                            Map<String, String> parsed = family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE
                                ? SqlColumnCommentQueryHelper.parseSqliteCreateTableComments(ddl)
                                : SqlColumnCommentQueryHelper.parseMySqlCreateTableComments(ddl);
                            for (Map.Entry<String, String> e : parsed.entrySet()) {
                                SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), e.getKey(), e.getValue());
                            }
                        }
                    } catch (Throwable ex) {
                        if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                            permissionDenied = true;
                            failureReason = formatExecutionError(ex);
                        }
                        LOG.debug("DDL comment lookup failed for " + req.tableName() + ": " + ex.getMessage());
                    } finally {
                        closeQuietly(rs);
                        closeQuietly(st);
                    }
                }
            }

            // Strategy 5: JDBC DatabaseMetaData.getColumns -> REMARKS
            missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
            if (!missingTables.isEmpty()) {
                try {
                    RemoteDatabaseMetaData dbMeta = remoteConn.getMetaData();
                    if (dbMeta != null) {
                        boolean useCatalog = family == SqlColumnCommentQueryHelper.DialectFamily.MYSQL_LIKE;
                        for (TableColumnLookup req : missingTables) {
                            String cat = useCatalog ? req.schemaName() : null;
                            String sch = useCatalog ? null : req.schemaName();
                            RemoteResultSet rs = null;
                            try {
                                rs = dbMeta.getColumns(cat, sch, req.tableName(), "%");
                                int rowHits = 0;
                                while (rs != null && rs.next()) {
                                    rowHits++;
                                    String col = safeRemoteString(rs, "COLUMN_NAME", 4);
                                    String remarks = safeRemoteString(rs, "REMARKS", 12);
                                    SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), col, remarks);
                                }
                                if (rowHits > 0) {
                                    metadataAccessible = true;
                                }
                            } catch (Throwable ex) {
                                if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                                    permissionDenied = true;
                                    failureReason = formatExecutionError(ex);
                                }
                            } finally {
                                closeQuietly(rs);
                            }
                        }
                    }
                } catch (Throwable ex) {
                    if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                        permissionDenied = true;
                        failureReason = formatExecutionError(ex);
                    }
                }
            }
        } catch (Throwable ex) {
            if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                permissionDenied = true;
            }
            failureReason = formatExecutionError(ex);
            LOG.debug("Live column comment lookup failed: " + ex.getMessage());
        }

        return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, permissionDenied, failureReason);
    }

    private static @NotNull List<TableColumnLookup> collectTablesWithoutComments(
        @NotNull List<TableColumnLookup> all,
        @NotNull Map<String, Map<String, String>> commentsByTable
    ) {
        List<TableColumnLookup> missing = new ArrayList<>();
        for (TableColumnLookup req : all) {
            Map<String, String> found = commentsByTable.get(req.tableName().toLowerCase(Locale.ROOT));
            if (found == null || found.isEmpty()) {
                missing.add(req);
            }
        }
        return missing;
    }

    private static boolean allTablesHaveComments(@NotNull List<String> tables,
                                                 @NotNull Map<String, Map<String, String>> commentsByTable) {
        for (String t : tables) {
            Map<String, String> found = commentsByTable.get(t.toLowerCase(Locale.ROOT));
            if (found == null || found.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static @NotNull Map<String, List<String>> groupMissingBySchema(@NotNull List<TableColumnLookup> missing) {
        Map<String, List<String>> grouped = new LinkedHashMap<>();
        for (TableColumnLookup req : missing) {
            String key = req.schemaName() != null ? req.schemaName() : "";
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(req.tableName());
        }
        return grouped;
    }

    private static @Nullable String safeRemoteString(@NotNull RemoteResultSet rs,
                                                     @NotNull String columnLabel,
                                                     int fallbackIndex) {
        try {
            return rs.getString(columnLabel);
        } catch (Throwable ignored) {
            try {
                return rs.getString(fallbackIndex);
            } catch (Throwable ignored2) {
                return null;
            }
        }
    }

    private static void closeQuietly(@Nullable RemoteResultSet rs) {
        if (rs != null) {
            try {
                rs.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void closeQuietly(@Nullable RemoteStatement st) {
        if (st != null) {
            try {
                st.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void populateComputedAndGeneratedFlags(@NotNull String dataSourceId,
                                                   @Nullable String schemaKey,
                                                   @NotNull List<String> colNames,
                                                   @NotNull List<String> colTableNames,
                                                   @NotNull List<Boolean> colComputed,
                                                   @NotNull List<Boolean> colGenerated) {
        int colCount = colNames.size();
        for (int i = 0; i < colCount; i++) {
            colComputed.add(false);
            colGenerated.add(false);
        }
        if (colCount == 0 || schemaKey == null || schemaKey.isBlank()) {
            return;
        }
        try {
            ReadAction.run(() -> {
                DbDataSource dbDs = findDbDataSource(dataSourceId);
                if (dbDs == null) {
                    return;
                }
                DasObject nsObj = findNamespace(dbDs, schemaKey);
                if (!(nsObj instanceof DasNamespace ns)) {
                    return;
                }
                Map<String, Map<String, boolean[]>> cache = new LinkedHashMap<>();
                for (int i = 0; i < colCount; i++) {
                    String tbl = colTableNames.get(i);
                    if (tbl == null || tbl.isBlank()) {
                        continue;
                    }
                    Map<String, boolean[]> flagsByCol = cache.computeIfAbsent(tbl, t -> readTableColumnFlags(ns, t));
                    boolean[] flags = flagsByCol.get(colNames.get(i).toLowerCase(Locale.ROOT));
                    if (flags != null) {
                        colComputed.set(i, flags[0]);
                        colGenerated.set(i, flags[1]);
                    }
                }
            });
        } catch (Throwable ignored) {
            // Optional metadata enrichment; never fail query execution
        }
    }

    private @NotNull List<TableKeyInfo> readTableKeys(@NotNull String dataSourceId,
                                                      @Nullable String schemaKey,
                                                      @Nullable String tableName) {
        if (tableName == null || tableName.isBlank()) {
            return List.of();
        }
        try {
            return ReadAction.compute(() -> {
                DbDataSource dbDs = findDbDataSource(dataSourceId);
                if (dbDs == null) {
                    return List.of();
                }
                DasTable table = resolveTableObject(dbDs, schemaKey, tableName.trim());
                if (table == null) {
                    return List.of();
                }
                List<TableKeyInfo> out = new ArrayList<>();
                Set<String> seenSignatures = new LinkedHashSet<>();

                DasTableKey pk = DasUtil.getPrimaryKey(table);
                if (pk != null) {
                    List<String> pkCols = readColumnRefNames(pk.getColumnsRef());
                    if (!pkCols.isEmpty()) {
                        String pkName = pk.getName() != null && !pk.getName().isBlank() ? pk.getName() : "PRIMARY";
                        TableKeyInfo info = new TableKeyInfo(pkName, true, pkCols);
                        if (seenSignatures.add(info.columnSignature())) {
                            out.add(info);
                        }
                    }
                }

                JBIterable<? extends DasIndex> indices = DasUtil.getIndices(table);
                if (indices != null) {
                    for (DasIndex idx : indices) {
                        if (idx == null || !idx.isUnique()) {
                            continue;
                        }
                        List<String> idxCols = readColumnRefNames(idx.getColumnsRef());
                        if (idxCols.isEmpty()) {
                            continue;
                        }
                        String idxName = idx.getName() != null && !idx.getName().isBlank()
                            ? idx.getName()
                            : "uk_" + String.join("_", idxCols);
                        TableKeyInfo info = new TableKeyInfo(idxName, false, idxCols);
                        if (seenSignatures.add(info.columnSignature())) {
                            out.add(info);
                        }
                    }
                }
                return out;
            });
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static @NotNull List<String> readColumnRefNames(@Nullable MultiRef<? extends DasTypedObject> ref) {
        if (ref == null) {
            return List.of();
        }
        List<String> cols = new ArrayList<>();
        MultiRef.It<? extends DasTypedObject> it = ref.iterate();
        while (it != null && it.hasNext()) {
            String colName = it.next();
            if (colName != null && !colName.isBlank()) {
                cols.add(colName.trim());
            }
        }
        return cols;
    }

    private static @NotNull Map<String, boolean[]> readTableColumnFlags(@NotNull DasNamespace ns, @NotNull String tableName) {
        Map<String, boolean[]> out = new LinkedHashMap<>();
        try {
            DasTable table = DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, tableName);
            if (table == null) {
                table = DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, tableName.toLowerCase(Locale.ROOT));
            }
            if (table == null) {
                return out;
            }
            JBIterable<?> cols = DasUtil.getColumns(table);
            if (cols == null) {
                return out;
            }
            for (Object colObj : cols) {
                if (!(colObj instanceof DasObject dasCol)) {
                    continue;
                }
                String name = dasCol.getName();
                if (name == null || name.isBlank()) {
                    continue;
                }
                boolean computed = invokeBooleanFlag(colObj, "isComputed");
                boolean generated = invokeBooleanFlag(colObj, "isGenerated")
                    || invokeBooleanFlag(colObj, "isAutoGenerated");
                out.put(name.toLowerCase(Locale.ROOT), new boolean[]{computed, generated});
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean invokeBooleanFlag(@NotNull Object target, @NotNull String methodName) {
        try {
            Object res = target.getClass().getMethod(methodName).invoke(target);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static @Nullable String invokeMetaString(@NotNull RemoteResultSetMetaData meta,
                                                     @NotNull String methodName,
                                                     int colIndex) {
        try {
            Object res = meta.getClass().getMethod(methodName, int.class).invoke(meta, colIndex);
            return res instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int invokeMetaInt(@NotNull RemoteResultSetMetaData meta,
                                     @NotNull String methodName,
                                     int colIndex,
                                     int fallback) {
        try {
            Object res = meta.getClass().getMethod(methodName, int.class).invoke(meta, colIndex);
            return res instanceof Number n ? n.intValue() : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static @Nullable Object readSafeRawValue(@NotNull RemoteResultSet rs, int colIndex) {
        try {
            Object val = rs.getObject(colIndex);
            if (val == null) {
                return null;
            }
            if (val instanceof Number
                || val instanceof Boolean
                || val instanceof String
                || val instanceof byte[]
                || val instanceof java.util.Date
                || val instanceof java.time.temporal.Temporal
                || val instanceof java.util.UUID) {
                return val;
            }
            return String.valueOf(val);
        } catch (Throwable ex) {
            try {
                return rs.getString(colIndex);
            } catch (Throwable ignored) {
                return "<error: " + ex.getMessage() + ">";
            }
        }
    }

    private static @Nullable String formatRawCellValue(@Nullable Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof byte[] bytes) {
            return formatBytesPreview(bytes);
        }
        if (val instanceof java.math.BigDecimal bd) {
            return bd.toPlainString();
        }
        return String.valueOf(val);
    }

    private static @NotNull String formatBytesPreview(byte[] bytes) {
        int limit = Math.min(bytes.length, MAX_HEX_PREVIEW_BYTES);
        StringBuilder sb = new StringBuilder(limit * 2 + 16);
        sb.append("0x");
        for (int i = 0; i < limit; i++) {
            sb.append(String.format("%02X", bytes[i]));
        }
        if (bytes.length > limit) {
            sb.append("... (").append(bytes.length).append(" bytes)");
        }
        return sb.toString();
    }

    private record ResolvedSqlScopeTarget(
        @NotNull LocalDataSource localDataSource,
        @NotNull TreePattern pattern,
        @Nullable SearchPath searchPath
    ) {
    }

    @Override
    public @NotNull SqlResolutionSyncState getSqlResolutionScopeState(@Nullable VirtualFile scopeTargetFile,
                                                                      @Nullable VirtualFile contextFile,
                                                                      @Nullable String dataSourceId,
                                                                      @Nullable String schemaKey) {
        if (project.isDisposed() || dataSourceId == null || dataSourceId.isBlank()) {
            return SqlResolutionSyncState.NOT_APPLICABLE;
        }
        try {
            return ReadAction.compute(() -> {
                if (project.isDisposed()) {
                    return SqlResolutionSyncState.UNAVAILABLE;
                }
                SqlResolveMappings mappings = SqlResolveMappings.getInstance(project);
                if (mappings == null) {
                    return SqlResolutionSyncState.UNAVAILABLE;
                }
                ResolvedSqlScopeTarget target = resolveSqlScopeTarget(dataSourceId, schemaKey);
                if (target == null) {
                    return SqlResolutionSyncState.UNAVAILABLE;
                }
                VirtualFile inspectedFile = contextFile != null ? contextFile : scopeTargetFile;
                // IntelliJ's SqlImportBuilder ignores SqlResolveMappings whenever a file has an attached
                // JdbcConsole, resolving exclusively via the console's DataSource and SearchPath (<schema>).
                if (inspectedFile != null && !isAttachedConsoleSynced(inspectedFile, dataSourceId, target.searchPath())) {
                    return SqlResolutionSyncState.OUT_OF_SYNC;
                }
                if (scopeTargetFile == null) {
                    TreePattern rootCurrent = mappings.getMappings().get(null);
                    if (!Objects.equals(rootCurrent, target.pattern())) {
                        return SqlResolutionSyncState.OUT_OF_SYNC;
                    }
                    if (inspectedFile != null && !Objects.equals(mappings.getMapping(inspectedFile), target.pattern())) {
                        return SqlResolutionSyncState.OUT_OF_SYNC;
                    }
                    return SqlResolutionSyncState.SYNCED;
                }
                TreePattern current = mappings.getMapping(scopeTargetFile);
                return Objects.equals(current, target.pattern())
                    ? SqlResolutionSyncState.SYNCED
                    : SqlResolutionSyncState.OUT_OF_SYNC;
            });
        } catch (Throwable ex) {
            LOG.debug("Failed to inspect IDEA SQL Resolution Scopes for " + dataSourceId, ex);
            return SqlResolutionSyncState.UNAVAILABLE;
        }
    }

    @Override
    public boolean syncSqlResolutionScope(@Nullable VirtualFile scopeTargetFile,
                                          @Nullable VirtualFile contextFile,
                                          @Nullable String dataSourceId,
                                          @Nullable String schemaKey) {
        if (project.isDisposed() || dataSourceId == null || dataSourceId.isBlank()) {
            return false;
        }
        try {
            ResolvedSqlScopeTarget target = ReadAction.compute(() ->
                project.isDisposed() ? null : resolveSqlScopeTarget(dataSourceId, schemaKey)
            );
            if (target == null) {
                return false;
            }
            Runnable applyTask = () -> {
                if (project.isDisposed()) {
                    return;
                }
                try {
                    SqlResolveMappings mappings = SqlResolveMappings.getInstance(project);
                    if (mappings != null) {
                        applySqlResolveMapping(mappings, scopeTargetFile, contextFile, target.pattern());
                    }
                    syncAttachedConsoles(scopeTargetFile, contextFile, dataSourceId, target);
                } catch (Throwable ex) {
                    LOG.warn("Failed to sync IDEA SQL Resolution Scope for " + dataSourceId + "/" + schemaKey, ex);
                }
            };
            if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
                applyTask.run();
            } else {
                ApplicationManager.getApplication().invokeLater(applyTask, ModalityState.nonModal());
            }
            return true;
        } catch (Throwable ex) {
            LOG.warn("Failed to build IDEA SQL Resolution Scope pattern for " + dataSourceId + "/" + schemaKey, ex);
            return false;
        }
    }

    private static void applySqlResolveMapping(@NotNull SqlResolveMappings mappings,
                                               @Nullable VirtualFile scopeTargetFile,
                                               @Nullable VirtualFile contextFile,
                                               @NotNull TreePattern target) {
        if (scopeTargetFile == null) {
            if (!Objects.equals(mappings.getMappings().get(null), target)) {
                mappings.setMapping(null, target);
            }
            if (contextFile != null && contextFile.isValid()) {
                if (mappings.getMappings().containsKey(contextFile)) {
                    mappings.setMapping(contextFile, null);
                }
                if (!Objects.equals(mappings.getMapping(contextFile), target)) {
                    mappings.setMapping(contextFile, target);
                }
            }
            return;
        }
        if (!Objects.equals(mappings.getMapping(scopeTargetFile), target)) {
            mappings.setMapping(scopeTargetFile, target);
        }
    }

    private void syncAttachedConsoles(@Nullable VirtualFile scopeTargetFile,
                                      @Nullable VirtualFile contextFile,
                                      @NotNull String dataSourceId,
                                      @NotNull ResolvedSqlScopeTarget target) {
        if (contextFile != null) {
            syncAttachedConsoleForFile(contextFile, dataSourceId, target);
        }
        if (scopeTargetFile != null && !Objects.equals(scopeTargetFile, contextFile)) {
            syncAttachedConsoleForFile(scopeTargetFile, dataSourceId, target);
        }
        if (scopeTargetFile == null && contextFile == null) {
            List<JdbcConsole> activeConsoles;
            try {
                activeConsoles = JdbcConsole.getActiveConsoles(project);
            } catch (Throwable ex) {
                LOG.debug("Failed to enumerate active JdbcConsoles for project-level sync", ex);
                return;
            }
            if (activeConsoles == null || activeConsoles.isEmpty()) {
                return;
            }
            for (JdbcConsole console : new ArrayList<>(activeConsoles)) {
                if (console == null) {
                    continue;
                }
                VirtualFile vf = console.getVirtualFile();
                if (vf == null || !vf.isValid() || !"xml".equalsIgnoreCase(vf.getExtension())) {
                    continue;
                }
                boolean isMapperXml = ReadAction.compute(() -> {
                    if (project.isDisposed() || !vf.isValid()) {
                        return false;
                    }
                    PsiFile psiFile = PsiManager.getInstance(project).findFile(vf);
                    return DomUtils.isMybatisFile(psiFile);
                });
                if (isMapperXml) {
                    syncAttachedConsole(console, vf, dataSourceId, target);
                }
            }
        }
    }

    private void syncAttachedConsoleForFile(@NotNull VirtualFile file,
                                            @NotNull String dataSourceId,
                                            @NotNull ResolvedSqlScopeTarget target) {
        if (!file.isValid()) {
            return;
        }
        JdbcConsole console = JdbcConsoleProvider.getValidConsole(project, file);
        if (console != null) {
            syncAttachedConsole(console, file, dataSourceId, target);
        }
    }

    private void syncAttachedConsole(@NotNull JdbcConsole console,
                                     @NotNull VirtualFile file,
                                     @NotNull String dataSourceId,
                                     @NotNull ResolvedSqlScopeTarget target) {
        try {
            LocalDataSource consoleLocal = console.getDataSource();
            boolean sameDataSource = consoleLocal != null && Objects.equals(dataSourceId, consoleLocal.getUniqueId());
            SearchPath targetSearchPath = target.searchPath();
            if (!sameDataSource) {
                if (targetSearchPath != null) {
                    trySetSelectedSearchPath(project, file, targetSearchPath);
                }
                DatabaseSession session = DatabaseSessionManager.getSession(project, target.localDataSource());
                if (session != null) {
                    syncingAttachedConsole.set(true);
                    try {
                        JdbcConsole reattached = JdbcConsoleProvider.reattachConsole(project, session, file);
                        if (reattached != null && targetSearchPath != null) {
                            reattached.setSearchPath(targetSearchPath);
                        }
                    } finally {
                        syncingAttachedConsole.set(false);
                    }
                }
                return;
            }
            if (targetSearchPath != null && !isSameSearchPath(console.getSearchPath(), targetSearchPath)) {
                DatabaseSession session = console.getSession();
                if (session != null && session.isConnected()) {
                    console.switchSchema(targetSearchPath, false);
                } else {
                    console.setSearchPath(targetSearchPath);
                }
            }
        } catch (Throwable ex) {
            LOG.warn("Failed to sync attached DataGrip console schema for " + file.getPath(), ex);
        }
    }

    private static volatile java.lang.reflect.Method cachedSetSelectedSearchPath;
    private static volatile boolean setSelectedSearchPathResolved;

    private static void trySetSelectedSearchPath(@NotNull Project project,
                                                 @NotNull VirtualFile file,
                                                 @NotNull SearchPath searchPath) {
        if (!setSelectedSearchPathResolved) {
            try {
                Class<?> actionClass = Class.forName("com.intellij.database.run.actions.ChooseSchemaAction");
                cachedSetSelectedSearchPath = actionClass.getMethod(
                    "setSelectedSearchPath",
                    Project.class,
                    VirtualFile.class,
                    SearchPath.class
                );
            } catch (Throwable ignored) {
                cachedSetSelectedSearchPath = null;
            } finally {
                setSelectedSearchPathResolved = true;
            }
        }
        java.lang.reflect.Method method = cachedSetSelectedSearchPath;
        if (method != null) {
            try {
                method.invoke(null, project, file, searchPath);
            } catch (Throwable ex) {
                LOG.debug("Failed to invoke ChooseSchemaAction.setSelectedSearchPath reflectively", ex);
            }
        }
    }

    private boolean isAttachedConsoleSynced(@NotNull VirtualFile file,
                                            @NotNull String dataSourceId,
                                            @Nullable SearchPath targetSearchPath) {
        if (!file.isValid()) {
            return true;
        }
        JdbcConsole console = JdbcConsoleProvider.getValidConsole(project, file);
        if (console == null) {
            return true;
        }
        LocalDataSource consoleLocal = console.getDataSource();
        if (consoleLocal == null || !Objects.equals(dataSourceId, consoleLocal.getUniqueId())) {
            return false;
        }
        if (targetSearchPath == null) {
            return true;
        }
        return isSameSearchPath(console.getSearchPath(), targetSearchPath);
    }

    static boolean isSameSearchPath(@Nullable SearchPath current, @NotNull SearchPath target) {
        if (current == null) {
            return false;
        }
        if (Objects.equals(current, target)) {
            return true;
        }
        List<ObjectPath> currentElements = SearchPath.getElements(current);
        List<ObjectPath> targetElements = SearchPath.getElements(target);
        if (currentElements.size() != targetElements.size() || currentElements.isEmpty()) {
            return false;
        }
        for (int i = 0; i < currentElements.size(); i++) {
            if (!isSameObjectPath(currentElements.get(i), targetElements.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSameObjectPath(@Nullable ObjectPath a, @Nullable ObjectPath b) {
        ObjectPath curA = a;
        ObjectPath curB = b;
        while (curA != null && curB != null) {
            if (!Objects.equals(curA.kind, curB.kind)) {
                return false;
            }
            String nameA = curA.getName();
            String nameB = curB.getName();
            if (nameA == null ? nameB != null : !nameA.equalsIgnoreCase(nameB)) {
                return false;
            }
            curA = curA.parent;
            curB = curB.parent;
        }
        return curA == null && curB == null;
    }

    private @Nullable ResolvedSqlScopeTarget resolveSqlScopeTarget(@NotNull String dataSourceId,
                                                                   @Nullable String schemaKey) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return null;
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return null;
        }
        TreePattern pattern = buildSqlResolvePattern(dbDs, schemaKey);
        if (pattern == null) {
            return null;
        }
        SearchPath searchPath = null;
        if (schemaKey != null && !schemaKey.isBlank()) {
            DasNamespace ns = findNamespace(dbDs, schemaKey);
            if (ns != null) {
                searchPath = ObjectPaths.searchPathOf(ns);
            }
        }
        return new ResolvedSqlScopeTarget(local, pattern, searchPath);
    }

    @Override
    public boolean clearSqlResolutionScope(@Nullable VirtualFile file) {
        if (project.isDisposed() || file == null) {
            return false;
        }
        try {
            Runnable clearTask = () -> {
                if (project.isDisposed()) {
                    return;
                }
                try {
                    SqlResolveMappings mappings = SqlResolveMappings.getInstance(project);
                    if (mappings != null && mappings.getMappings().containsKey(file)) {
                        mappings.setMapping(file, null);
                    }
                } catch (Throwable ex) {
                    LOG.warn("Failed to clear IDEA SQL Resolution Scope override for " + file.getPath(), ex);
                }
            };
            if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
                clearTask.run();
            } else {
                ApplicationManager.getApplication().invokeLater(clearTask, ModalityState.nonModal());
            }
            return true;
        } catch (Throwable ex) {
            LOG.warn("Failed to clear IDEA SQL Resolution Scope override for " + file.getPath(), ex);
            return false;
        }
    }

    private @Nullable TreePattern buildSqlResolvePattern(@NotNull DbDataSource dbDs, @Nullable String schemaKey) {
        ObjectName[] dsNames = SqlImportUtil.getRealDsNames(dbDs);
        if (dsNames == null || dsNames.length == 0) {
            return null;
        }
        if (schemaKey == null || schemaKey.isBlank()) {
            return new TreePattern(SqlImportUtil.createDataSources(dsNames));
        }
        DasNamespace ns = findNamespace(dbDs, schemaKey);
        if (ns == null) {
            return null;
        }
        List<DasObject> chain = new ArrayList<>();
        DasObject cur = ns;
        while (cur instanceof DasNamespace && !(cur instanceof DasDataSource)) {
            chain.add(cur);
            cur = cur.getDasParent();
        }
        TreePatternNode.Group childGroup = null;
        for (DasObject obj : chain) {
            ObjectName objName = TreePatternUtils.nameOf(obj);
            ObjectKind objKind = obj.getKind();
            if (objName == null || objKind == null) {
                continue;
            }
            childGroup = childGroup == null
                ? TreePatternUtils.create(objName, objKind)
                : TreePatternUtils.create(objName, objKind, childGroup);
        }
        TreePatternNode.Group dsGroup = childGroup == null
            ? SqlImportUtil.createDataSources(dsNames)
            : SqlImportUtil.createDataSources(dsNames, childGroup);
        return new TreePattern(dsGroup);
    }

    @Override
    public boolean canNavigateToDatabaseNode(@NotNull String dataSourceId,
                                             @Nullable String schemaKey,
                                             @Nullable String explicitSchema,
                                             @NotNull String tableName,
                                             @Nullable String columnName) {
        if (project.isDisposed() || dataSourceId.isBlank() || tableName.isBlank()) {
            return false;
        }
        return ReadAction.compute(() -> findDbNavigationElement(dataSourceId, schemaKey, explicitSchema, tableName, columnName) != null);
    }

    @Override
    public boolean navigateToDatabaseNode(@NotNull String dataSourceId,
                                          @Nullable String schemaKey,
                                          @Nullable String explicitSchema,
                                          @NotNull String tableName,
                                          @Nullable String columnName) {
        if (project.isDisposed() || dataSourceId.isBlank() || tableName.isBlank()) {
            return false;
        }
        DbElement target = ReadAction.compute(() ->
            findDbNavigationElement(dataSourceId, schemaKey, explicitSchema, tableName, columnName)
        );
        if (target == null) {
            return false;
        }
        Runnable selectTask = () -> {
            if (project.isDisposed()) {
                return;
            }
            try {
                DatabaseView.select(project, List.of(target), true, true);
            } catch (Throwable ex) {
                LOG.warn("Failed to select node in Database tool window: " + tableName + (columnName != null ? "." + columnName : ""), ex);
            }
        };
        if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
            selectTask.run();
        } else {
            ApplicationManager.getApplication().invokeLater(selectTask, ModalityState.nonModal());
        }
        return true;
    }

    private @Nullable DbElement findDbNavigationElement(@NotNull String dataSourceId,
                                                        @Nullable String schemaKey,
                                                        @Nullable String explicitSchema,
                                                        @NotNull String tableName,
                                                        @Nullable String columnName) {
        if (project.isDisposed()) {
            return null;
        }
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return null;
        }
        String effectiveSchema = (explicitSchema != null && !explicitSchema.isBlank()) ? explicitSchema : schemaKey;
        DasTable table = resolveTableObject(dbDs, effectiveSchema, tableName.trim());
        if (table == null) {
            return null;
        }
        DasObject targetObj = table;
        if (columnName != null && !columnName.isBlank()) {
            DasColumn matchedCol = findColumnCaseInsensitive(table, columnName.trim());
            if (matchedCol == null) {
                return null;
            }
            targetObj = matchedCol;
        }
        return DbImplUtil.findElement(dbDs, targetObj);
    }

    private static @Nullable DasColumn findColumnCaseInsensitive(@NotNull DasTable table, @NotNull String columnName) {
        JBIterable<? extends DasColumn> cols = DasUtil.getColumns(table);
        if (cols == null) {
            return null;
        }
        for (DasColumn col : cols) {
            if (col != null && col.getName() != null && col.getName().equalsIgnoreCase(columnName)) {
                return col;
            }
        }
        return null;
    }

    private @Nullable DbDataSource findDbDataSource(@NotNull String dataSourceId) {
        DbPsiFacade facade = DbPsiFacade.getInstance(project);
        if (facade == null) {
            return null;
        }
        for (DbDataSource dbDs : facade.getDataSources()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            if (local != null && Objects.equals(dataSourceId, local.getUniqueId())) {
                return dbDs;
            }
        }
        return null;
    }

    private @Nullable DasNamespace findNamespace(@NotNull DbDataSource dbDs, @Nullable String schemaKey) {
        if (schemaKey == null || schemaKey.isBlank()) {
            return null;
        }
        String targetKey = schemaKey.trim();
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        List<DasNamespace> candidates = new ArrayList<>();
        candidates.addAll(collectNamespaceObjects(dbDs, local));
        try {
            JBIterable<? extends DasNamespace> allSchemas = DasUtil.getSchemas(dbDs);
            if (allSchemas != null) {
                for (DasNamespace ns : allSchemas) {
                    if (ns != null && ns.getName() != null && !ns.getName().isBlank()) {
                        candidates.add(ns);
                    }
                }
            }
        } catch (RuntimeException ex) {
            LOG.debug("Failed to enumerate all schemas for datasource " + dbDs.getName(), ex);
        }

        DasNamespace caseInsensitiveMatch = null;
        DasNamespace leafNameMatch = null;
        for (DasNamespace ns : candidates) {
            String display = buildSchemaDisplayName(ns);
            if (targetKey.equals(display)) {
                return ns;
            }
            if (caseInsensitiveMatch == null && targetKey.equalsIgnoreCase(display)) {
                caseInsensitiveMatch = ns;
            }
            if (leafNameMatch == null && ns.getName() != null && targetKey.equalsIgnoreCase(ns.getName())) {
                leafNameMatch = ns;
            }
        }
        return caseInsensitiveMatch != null ? caseInsensitiveMatch : leafNameMatch;
    }

    private static @NotNull String buildSchemaDisplayName(@NotNull DasNamespace ns) {
        String name = ns.getName() == null ? "" : ns.getName();
        DasObject parent = ns.getDasParent();
        if (parent instanceof DasNamespace parentNs && parentNs.getName() != null && !parentNs.getName().isBlank()) {
            return parentNs.getName() + "." + name;
        }
        return name;
    }

    private static @NotNull String formatExecutionError(@NotNull Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            if (root instanceof SQLException) {
                break;
            }
            root = root.getCause();
        }
        if (root instanceof SQLException sqlEx) {
            StringBuilder sb = new StringBuilder();
            if (sqlEx.getSQLState() != null && !sqlEx.getSQLState().isBlank()) {
                sb.append('[').append(sqlEx.getSQLState()).append("] ");
            }
            if (sqlEx.getErrorCode() != 0) {
                sb.append("(Code ").append(sqlEx.getErrorCode()).append(") ");
            }
            sb.append(sqlEx.getMessage() != null ? sqlEx.getMessage() : sqlEx.toString());
            return sb.toString();
        }
        String msg = root.getMessage();
        return (msg == null || msg.isBlank()) ? root.getClass().getSimpleName() : msg;
    }

    private static GuardedRef<DatabaseConnection> createConnectionBlocking(
        @NotNull DatabaseConnectionManager.Builder builder) throws SQLException {
        if (ProgressManager.getInstance().getProgressIndicator() != null) {
            return builder.createBlocking();
        }
        AtomicReference<GuardedRef<DatabaseConnection>> connRef = new AtomicReference<>();
        AtomicReference<SQLException> sqlEx = new AtomicReference<>();
        ProgressManager.getInstance().runProcess(() -> {
            try {
                connRef.set(builder.createBlocking());
            } catch (SQLException ex) {
                sqlEx.set(ex);
            }
        }, new EmptyProgressIndicator());
        if (sqlEx.get() != null) {
            throw sqlEx.get();
        }
        return connRef.get();
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
