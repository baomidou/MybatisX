package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Builds and filters the hierarchical tree of Database folders, DataSources, and Schemas
 * matching IntelliJ IDEA's Database tool window structure.
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class DataSourceTreeModelBuilder {

    private DataSourceTreeModelBuilder() {
    }

    public sealed interface TreeNodeData permits FolderNodeData, DataSourceNodeData, SchemaNodeData {
    }

    public record FolderNodeData(@NotNull String name,
                                 @NotNull String fullPath,
                                 int dataSourceCount) implements TreeNodeData {
    }

    public record DataSourceNodeData(@NotNull DataSourceDescriptor descriptor) implements TreeNodeData {
    }

    public record SchemaNodeData(@NotNull DataSourceDescriptor dataSource,
                                 @NotNull SchemaDescriptor schema) implements TreeNodeData {
    }

    /**
     * Splits a Database group path (e.g. {@code "F1"} or {@code "Env/Prod/MySQL"}) into clean path segments.
     */
    public static @NotNull List<String> splitGroupPath(@Nullable String groupPath) {
        if (groupPath == null || groupPath.isBlank()) {
            return List.of();
        }
        String[] raw = groupPath.split("/");
        List<String> segments = new ArrayList<>(raw.length);
        for (String part : raw) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                segments.add(trimmed);
            }
        }
        return segments;
    }

    /**
     * Builds the root Swing tree node (intended to be hidden via {@code setRootVisible(false)}).
     * Child folders are placed before direct data sources at each level while preserving encounter order.
     */
    public static @NotNull DefaultMutableTreeNode buildRoot(@NotNull List<DataSourceDescriptor> dataSources,
                                                            @Nullable String filterQuery) {
        FolderBucket rootBucket = new FolderBucket("", "");
        for (DataSourceDescriptor ds : dataSources) {
            FolderBucket target = rootBucket;
            List<String> segments = splitGroupPath(ds.groupPath());
            StringBuilder pathBuilder = new StringBuilder();
            for (String segment : segments) {
                if (!pathBuilder.isEmpty()) {
                    pathBuilder.append('/');
                }
                pathBuilder.append(segment);
                String currentPath = pathBuilder.toString();
                target = target.folders.computeIfAbsent(segment, name -> new FolderBucket(name, currentPath));
            }
            target.dataSources.add(ds);
        }

        String normalizedFilter = normalizeFilter(filterQuery);
        DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("root");
        appendFilteredChildren(rootNode, rootBucket, normalizedFilter, normalizedFilter.isEmpty());
        return rootNode;
    }

    /**
     * Finds the tree path for the currently selected DataSource (and optional Schema child).
     */
    public static @Nullable TreePath findTargetPath(@NotNull DefaultMutableTreeNode root,
                                                    @Nullable String dataSourceId,
                                                    @Nullable String schemaKey) {
        if (dataSourceId == null || dataSourceId.isBlank()) {
            return null;
        }
        TreePath dsPath = null;
        Enumeration<?> enumeration = root.preorderEnumeration();
        while (enumeration.hasMoreElements()) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) enumeration.nextElement();
            Object userObj = node.getUserObject();
            if (userObj instanceof SchemaNodeData schemaNode
                && schemaKey != null && !schemaKey.isBlank()
                && Objects.equals(dataSourceId, schemaNode.dataSource().id())
                && Objects.equals(schemaKey, schemaNode.schema().key())) {
                return new TreePath(node.getPath());
            }
            if (dsPath == null
                && userObj instanceof DataSourceNodeData dsNode
                && Objects.equals(dataSourceId, dsNode.descriptor().id())) {
                dsPath = new TreePath(node.getPath());
            }
        }
        return dsPath;
    }

    /**
     * Finds the first selectable (DataSource or Schema) node in preorder traversal.
     */
    public static @Nullable TreePath findFirstSelectablePath(@NotNull DefaultMutableTreeNode root) {
        Enumeration<?> enumeration = root.preorderEnumeration();
        while (enumeration.hasMoreElements()) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) enumeration.nextElement();
            Object userObj = node.getUserObject();
            if (userObj instanceof DataSourceNodeData || userObj instanceof SchemaNodeData) {
                return new TreePath(node.getPath());
            }
        }
        return null;
    }

    /**
     * Formats the compact toolbar button label for the selected DataSource,
     * prefixing the group path only when another DataSource shares the same name.
     */
    public static @NotNull String formatButtonText(@NotNull DataSourceDescriptor selected,
                                                   @NotNull List<DataSourceDescriptor> allDataSources) {
        boolean duplicateName = false;
        for (DataSourceDescriptor other : allDataSources) {
            if (!Objects.equals(other.id(), selected.id())
                && selected.name().equalsIgnoreCase(other.name())) {
                duplicateName = true;
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (duplicateName && selected.groupPath() != null && !selected.groupPath().isBlank()) {
            sb.append(selected.groupPath()).append(" / ");
        }
        sb.append(selected.name());
        if (!selected.dbmsName().isBlank()) {
            sb.append(" [").append(selected.dbmsName()).append(']');
        }
        if (selected.readOnly()) {
            sb.append(" (RO)");
        }
        return sb.toString();
    }

    private static int appendFilteredChildren(@NotNull DefaultMutableTreeNode parentNode,
                                              @NotNull FolderBucket bucket,
                                              @NotNull String filter,
                                              boolean ancestorMatched) {
        int totalDataSources = 0;

        for (FolderBucket childFolder : bucket.folders.values()) {
            boolean folderMatches = ancestorMatched || containsIgnoreCase(childFolder.name, filter);
            DefaultMutableTreeNode tempFolderNode = new DefaultMutableTreeNode();
            int count = appendFilteredChildren(tempFolderNode, childFolder, filter, folderMatches);
            if (count > 0) {
                tempFolderNode.setUserObject(new FolderNodeData(childFolder.name, childFolder.fullPath, count));
                parentNode.add(tempFolderNode);
                totalDataSources += count;
            }
        }

        for (DataSourceDescriptor ds : bucket.dataSources) {
            boolean dsMatches = ancestorMatched
                || containsIgnoreCase(ds.name(), filter)
                || containsIgnoreCase(ds.dbmsName(), filter)
                || containsIgnoreCase(ds.groupPath(), filter);

            List<SchemaDescriptor> includedSchemas;
            if (dsMatches) {
                includedSchemas = ds.schemas();
            } else {
                includedSchemas = new ArrayList<>();
                for (SchemaDescriptor schema : ds.schemas()) {
                    if (containsIgnoreCase(schema.displayName(), filter)) {
                        includedSchemas.add(schema);
                    }
                }
            }

            if (dsMatches || !includedSchemas.isEmpty()) {
                DefaultMutableTreeNode dsNode = new DefaultMutableTreeNode(new DataSourceNodeData(ds));
                for (SchemaDescriptor schema : includedSchemas) {
                    dsNode.add(new DefaultMutableTreeNode(new SchemaNodeData(ds, schema)));
                }
                parentNode.add(dsNode);
                totalDataSources++;
            }
        }

        return totalDataSources;
    }

    private static @NotNull String normalizeFilter(@Nullable String filterQuery) {
        if (filterQuery == null) {
            return "";
        }
        return filterQuery.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean containsIgnoreCase(@Nullable String text, @NotNull String lowerNeedle) {
        if (lowerNeedle.isEmpty()) {
            return true;
        }
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }

    private static final class FolderBucket {
        final String name;
        final String fullPath;
        final Map<String, FolderBucket> folders = new LinkedHashMap<>();
        final List<DataSourceDescriptor> dataSources = new ArrayList<>();

        FolderBucket(@NotNull String name, @NotNull String fullPath) {
            this.name = name;
            this.fullPath = fullPath;
        }
    }
}
