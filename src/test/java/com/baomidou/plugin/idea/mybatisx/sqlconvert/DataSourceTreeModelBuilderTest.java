package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder.DataSourceNodeData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder.FolderNodeData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder.SchemaNodeData;
import org.junit.Test;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class DataSourceTreeModelBuilderTest {

    private static List<DataSourceDescriptor> sampleDataSources() {
        return List.of(
            new DataSourceDescriptor("ds-ungrouped", "0@localhost", "Redis", null, false, null, null, List.of()),
            new DataSourceDescriptor("ds-pxw", "dev", "MySQL", null, false, null, "PXW",
                List.of(new SchemaDescriptor("pxw_dev", "pxw_dev"))),
            new DataSourceDescriptor("ds-f1-redis", "F1 2.0", "Redis", null, false, null, "F1", List.of()),
            new DataSourceDescriptor("ds-f1-mysql", "F1", "MySQL", null, false, null, "F1",
                List.of(
                    new SchemaDescriptor("test_f1_ftw", "test_f1_ftw"),
                    new SchemaDescriptor("test_f1_core", "test_f1_core")
                )),
            new DataSourceDescriptor("ds-f1-local", "本地-F1", "MySQL", null, false, null, "F1", List.of()),
            new DataSourceDescriptor("ds-nested", "dev", "PostgreSQL", null, true, null, "HOP / 生产",
                List.of(new SchemaDescriptor("hop.public", "hop.public")))
        );
    }

    @Test
    public void testBuildsHierarchicalTreeWithFoldersFirstAndPreservedOrder() {
        DefaultMutableTreeNode root = DataSourceTreeModelBuilder.buildRoot(sampleDataSources(), null);

        // Folders first (PXW, F1, HOP) in encounter order, then ungrouped root datasource (0@localhost)
        assertEquals(4, root.getChildCount());

        DefaultMutableTreeNode pxw = (DefaultMutableTreeNode) root.getChildAt(0);
        FolderNodeData pxwData = (FolderNodeData) pxw.getUserObject();
        assertEquals("PXW", pxwData.name());
        assertEquals(1, pxwData.dataSourceCount());

        DefaultMutableTreeNode f1 = (DefaultMutableTreeNode) root.getChildAt(1);
        FolderNodeData f1Data = (FolderNodeData) f1.getUserObject();
        assertEquals("F1", f1Data.name());
        assertEquals(3, f1Data.dataSourceCount());
        assertEquals(3, f1.getChildCount());
        assertEquals("F1 2.0", ((DataSourceNodeData) ((DefaultMutableTreeNode) f1.getChildAt(0)).getUserObject()).descriptor().name());

        DefaultMutableTreeNode f1Mysql = (DefaultMutableTreeNode) f1.getChildAt(1);
        assertEquals("F1", ((DataSourceNodeData) f1Mysql.getUserObject()).descriptor().name());
        assertEquals(2, f1Mysql.getChildCount());
        assertEquals("test_f1_ftw", ((SchemaNodeData) ((DefaultMutableTreeNode) f1Mysql.getChildAt(0)).getUserObject()).schema().displayName());

        assertEquals("本地-F1", ((DataSourceNodeData) ((DefaultMutableTreeNode) f1.getChildAt(2)).getUserObject()).descriptor().name());

        // Nested folder: HOP -> 生产 -> dev
        DefaultMutableTreeNode hop = (DefaultMutableTreeNode) root.getChildAt(2);
        FolderNodeData hopData = (FolderNodeData) hop.getUserObject();
        assertEquals("HOP", hopData.name());
        assertEquals(1, hopData.dataSourceCount());
        DefaultMutableTreeNode prod = (DefaultMutableTreeNode) hop.getChildAt(0);
        FolderNodeData prodData = (FolderNodeData) prod.getUserObject();
        assertEquals("生产", prodData.name());
        assertEquals("HOP/生产", prodData.fullPath());
        assertEquals(1, prod.getChildCount());

        // Ungrouped at the end of root
        DefaultMutableTreeNode ungrouped = (DefaultMutableTreeNode) root.getChildAt(3);
        assertEquals("0@localhost", ((DataSourceNodeData) ungrouped.getUserObject()).descriptor().name());
    }

    @Test
    public void testFilterMatchesSchemaAndPrunesNonMatchingSiblings() {
        DefaultMutableTreeNode root = DataSourceTreeModelBuilder.buildRoot(sampleDataSources(), "ftw");
        assertEquals(1, root.getChildCount());

        DefaultMutableTreeNode f1 = (DefaultMutableTreeNode) root.getChildAt(0);
        FolderNodeData f1Data = (FolderNodeData) f1.getUserObject();
        assertEquals("F1", f1Data.name());
        assertEquals(1, f1Data.dataSourceCount());

        DefaultMutableTreeNode f1Mysql = (DefaultMutableTreeNode) f1.getChildAt(0);
        assertEquals(1, f1Mysql.getChildCount());
        SchemaNodeData schemaData = (SchemaNodeData) ((DefaultMutableTreeNode) f1Mysql.getChildAt(0)).getUserObject();
        assertEquals("test_f1_ftw", schemaData.schema().key());
    }

    @Test
    public void testFilterMatchesFolderNameAndKeepsSubtree() {
        DefaultMutableTreeNode root = DataSourceTreeModelBuilder.buildRoot(sampleDataSources(), "pxw");
        assertEquals(1, root.getChildCount());
        DefaultMutableTreeNode pxw = (DefaultMutableTreeNode) root.getChildAt(0);
        assertEquals(1, pxw.getChildCount());
        DefaultMutableTreeNode dev = (DefaultMutableTreeNode) pxw.getChildAt(0);
        assertEquals("dev", ((DataSourceNodeData) dev.getUserObject()).descriptor().name());
        assertEquals(1, dev.getChildCount());
    }

    @Test
    public void testFindTargetPathResolvesSchemaOrFallsBackToDataSource() {
        DefaultMutableTreeNode root = DataSourceTreeModelBuilder.buildRoot(sampleDataSources(), null);

        TreePath schemaPath = DataSourceTreeModelBuilder.findTargetPath(root, "ds-f1-mysql", "test_f1_ftw");
        assertNotNull(schemaPath);
        Object schemaLast = ((DefaultMutableTreeNode) schemaPath.getLastPathComponent()).getUserObject();
        assertTrue(schemaLast instanceof SchemaNodeData);
        assertEquals("test_f1_ftw", ((SchemaNodeData) schemaLast).schema().key());

        TreePath dsPath = DataSourceTreeModelBuilder.findTargetPath(root, "ds-f1-mysql", "nonexistent");
        assertNotNull(dsPath);
        Object dsLast = ((DefaultMutableTreeNode) dsPath.getLastPathComponent()).getUserObject();
        assertTrue(dsLast instanceof DataSourceNodeData);
        assertEquals("ds-f1-mysql", ((DataSourceNodeData) dsLast).descriptor().id());
    }

    @Test
    public void testFormatButtonTextDisambiguatesDuplicateNames() {
        List<DataSourceDescriptor> all = sampleDataSources();
        // Unique name -> compact format without repeating folder
        assertEquals("F1 [MySQL]", DataSourceTreeModelBuilder.formatButtonText(all.get(3), all));
        // Duplicate name "dev" across PXW and HOP / 生产 -> prefixed with groupPath
        assertEquals("PXW / dev [MySQL]", DataSourceTreeModelBuilder.formatButtonText(all.get(1), all));
        assertEquals("HOP / 生产 / dev [PostgreSQL] (RO)", DataSourceTreeModelBuilder.formatButtonText(all.get(5), all));
    }
}
