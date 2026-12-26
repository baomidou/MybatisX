package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder.DataSourceNodeData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder.FolderNodeData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder.SchemaNodeData;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.ComboBoxAction;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.LightweightWindowEvent;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * IntelliJ-styled ComboBox dropdown selector that opens a hierarchical, searchable tree popup
 * mirroring IntelliJ's Database tool window (Groups/Folders -> DataSources -> Schemas).
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class DataSourceTreeSelector extends JPanel {

    private final BiConsumer<DataSourceDescriptor, @Nullable String> onSelectionChanged;
    private final Presentation presentation;
    private final ComboBoxAction.ComboBoxButton comboButton;

    private List<DataSourceDescriptor> dataSources = List.of();
    private @Nullable DataSourceDescriptor selectedDataSource;
    private @Nullable String selectedSchemaKey;
    private @Nullable String unselectedPlaceholderText;
    private @Nullable Runnable clearHandler;
    private boolean externalEnabled = true;

    public DataSourceTreeSelector(@NotNull BiConsumer<DataSourceDescriptor, @Nullable String> onSelectionChanged) {
        super(new BorderLayout());
        setOpaque(false);
        this.onSelectionChanged = onSelectionChanged;
        this.presentation = new Presentation();
        TreeComboAction action = new TreeComboAction();
        this.comboButton = action.createButton(presentation);
        add(comboButton, BorderLayout.CENTER);
        updateButtonPresentation();
    }

    public void setMinimumAndPreferredWidth(int width) {
        Dimension pref = comboButton.getPreferredSize();
        Dimension min = comboButton.getMinimumSize();
        Dimension targetPref = new Dimension(width, pref.height);
        Dimension targetMin = new Dimension(width, min.height);
        comboButton.setPreferredSize(targetPref);
        comboButton.setMinimumSize(targetMin);
        setPreferredSize(targetPref);
        setMinimumSize(targetMin);
    }

    public void matchHeightOf(@NotNull JComponent reference) {
        int refHeight = reference.getPreferredSize().height;
        if (refHeight > 0) {
            Dimension pref = comboButton.getPreferredSize();
            Dimension target = new Dimension(pref.width, refHeight);
            comboButton.setPreferredSize(target);
            setPreferredSize(target);
        }
    }

    public void setDataSources(@NotNull List<DataSourceDescriptor> dataSources,
                               @Nullable DataSourceDescriptor selected,
                               @Nullable String schemaKey) {
        this.dataSources = List.copyOf(dataSources);
        this.selectedDataSource = selected;
        this.selectedSchemaKey = (schemaKey == null || schemaKey.isBlank()) ? null : schemaKey;
        updateButtonPresentation();
    }

    public void setSelectedSchemaKey(@Nullable String schemaKey) {
        this.selectedSchemaKey = (schemaKey == null || schemaKey.isBlank()) ? null : schemaKey;
        updateButtonPresentation();
    }

    public void setPlaceholderText(@Nullable String placeholderText) {
        this.unselectedPlaceholderText = (placeholderText == null || placeholderText.isBlank()) ? null : placeholderText;
        updateButtonPresentation();
    }

    public void setClearHandler(@Nullable Runnable clearHandler) {
        this.clearHandler = clearHandler;
    }

    public @Nullable DataSourceDescriptor getSelectedDataSource() {
        return selectedDataSource;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        this.externalEnabled = enabled;
        updateEnabledState();
    }

    private void updateEnabledState() {
        boolean effective = externalEnabled && !dataSources.isEmpty();
        presentation.setEnabled(effective);
        comboButton.setEnabled(effective);
    }

    private void updateButtonPresentation() {
        if (selectedDataSource == null) {
            String noneText = (unselectedPlaceholderText != null && !dataSources.isEmpty())
                ? unselectedPlaceholderText
                : MybatisXBundle.message("sqlConvert.dataSource.none");
            presentation.setText(noneText, false);
            presentation.setIcon(null);
            presentation.setDescription((String) null);
            comboButton.setText(noneText);
            comboButton.setIcon(null);
            comboButton.setToolTipText(null);
        } else {
            String label = DataSourceTreeModelBuilder.formatButtonText(selectedDataSource, dataSources);
            String tooltip = buildTooltip(selectedDataSource, selectedSchemaKey);
            presentation.setText(label, false);
            presentation.setIcon(selectedDataSource.icon());
            presentation.setDescription(tooltip);
            comboButton.setText(label);
            comboButton.setIcon(selectedDataSource.icon());
            comboButton.setToolTipText(tooltip);
        }
        updateEnabledState();
    }

    private static @NotNull String buildTooltip(@NotNull DataSourceDescriptor ds, @Nullable String schemaKey) {
        List<String> lines = new ArrayList<>();
        if (ds.groupPath() != null && !ds.groupPath().isBlank()) {
            lines.add(MybatisXBundle.message("sqlConvert.dataSource.tooltipGroup", ds.groupPath()));
        }
        StringBuilder nameLine = new StringBuilder(ds.name());
        if (!ds.dbmsName().isBlank()) {
            nameLine.append(" [").append(ds.dbmsName()).append(']');
        }
        if (ds.readOnly()) {
            nameLine.append(" (RO)");
        }
        lines.add(nameLine.toString());
        if (schemaKey != null && !schemaKey.isBlank()) {
            lines.add(MybatisXBundle.message("sqlConvert.dataSource.tooltipSchema", schemaKey));
        }
        if (ds.url() != null && !ds.url().isBlank()) {
            lines.add(ds.url());
        }
        return "<html>" + String.join("<br/>", lines) + "</html>";
    }

    private @NotNull JBPopup createTreePopup(@Nullable Runnable disposeCallback) {
        DefaultMutableTreeNode initialRoot = DataSourceTreeModelBuilder.buildRoot(dataSources, null);
        DefaultTreeModel treeModel = new DefaultTreeModel(initialRoot);

        Tree tree = new Tree(treeModel);
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setToggleClickCount(0);
        tree.setRowHeight(JBUI.scale(24));
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setBorder(JBUI.Borders.empty(4, 2));
        tree.getEmptyText().setText(MybatisXBundle.message("sqlConvert.dataSource.searchEmpty"));
        tree.setCellRenderer(new DataSourceTreeCellRenderer());

        restoreInitialExpansion(tree, initialRoot);

        SearchTextField searchField = new SearchTextField(false);
        searchField.getTextEditor().getEmptyText().setText(
            MybatisXBundle.message("sqlConvert.dataSource.searchPlaceholder")
        );

        JPanel searchWrapper = new JPanel(new BorderLayout());
        searchWrapper.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(5, 6)
        ));
        searchWrapper.add(searchField, BorderLayout.CENTER);

        JBScrollPane scrollPane = new JBScrollPane(tree);
        scrollPane.setBorder(JBUI.Borders.empty());

        JPanel popupPanel = new JPanel(new BorderLayout());
        popupPanel.add(searchWrapper, BorderLayout.NORTH);
        popupPanel.add(scrollPane, BorderLayout.CENTER);

        int desiredWidth = Math.max(comboButton.getWidth(), JBUI.scale(340));
        int estimatedRows = Math.max(tree.getRowCount(), 6);
        int desiredHeight = Math.max(JBUI.scale(240), Math.min(JBUI.scale(420), estimatedRows * JBUI.scale(24) + JBUI.scale(56)));
        popupPanel.setPreferredSize(new Dimension(desiredWidth, desiredHeight));

        JBPopup popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(popupPanel, searchField.getTextEditor())
            .setRequestFocus(true)
            .setFocusable(true)
            .setResizable(true)
            .setMovable(false)
            .setCancelOnClickOutside(true)
            .setCancelOnOtherWindowOpen(true)
            .setCancelKeyEnabled(true)
            .setMinSize(new Dimension(JBUI.scale(280), JBUI.scale(200)))
            .addListener(new JBPopupListener() {
                @Override
                public void onClosed(@NotNull LightweightWindowEvent event) {
                    if (disposeCallback != null) {
                        disposeCallback.run();
                    }
                }
            })
            .createPopup();

        if (clearHandler != null && selectedDataSource != null) {
            JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), JBUI.scale(3)));
            footer.setBorder(JBUI.Borders.customLineTop(JBColor.border()));
            ActionLink clearLink = new ActionLink(
                MybatisXBundle.message("xmlDataSource.action.clearSelection"),
                (ActionListener) e -> {
                    this.selectedDataSource = null;
                    this.selectedSchemaKey = null;
                    updateButtonPresentation();
                    popup.closeOk(null);
                    clearHandler.run();
                }
            );
            clearLink.setFont(JBUI.Fonts.smallFont());
            footer.add(clearLink);
            popupPanel.add(footer, BorderLayout.SOUTH);
        }

        Runnable activateSelectedNode = () -> {
            TreePath path = tree.getSelectionPath();
            if (path == null) {
                return;
            }
            Object userObj = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
            if (userObj instanceof FolderNodeData) {
                toggleExpand(tree, path);
            } else if (userObj instanceof DataSourceNodeData dsNode) {
                commitSelection(dsNode.descriptor(), null, popup);
            } else if (userObj instanceof SchemaNodeData schemaNode) {
                commitSelection(schemaNode.dataSource(), schemaNode.schema().key(), popup);
            }
        };

        searchField.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                String query = searchField.getText();
                DefaultMutableTreeNode filteredRoot = DataSourceTreeModelBuilder.buildRoot(dataSources, query);
                treeModel.setRoot(filteredRoot);
                if (query != null && !query.isBlank()) {
                    expandAllRows(tree);
                    TreePath firstSelectable = DataSourceTreeModelBuilder.findFirstSelectablePath(filteredRoot);
                    if (firstSelectable != null) {
                        tree.setSelectionPath(firstSelectable);
                        tree.scrollPathToVisible(firstSelectable);
                    }
                } else {
                    restoreInitialExpansion(tree, filteredRoot);
                }
            }
        });

        searchField.getTextEditor().addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_DOWN) {
                    moveTreeSelection(tree, 1);
                    e.consume();
                } else if (code == KeyEvent.VK_UP) {
                    moveTreeSelection(tree, -1);
                    e.consume();
                } else if (code == KeyEvent.VK_RIGHT && searchField.getText().isEmpty()) {
                    TreePath sel = tree.getSelectionPath();
                    if (sel != null) {
                        if (!tree.isExpanded(sel) && !tree.getModel().isLeaf(sel.getLastPathComponent())) {
                            tree.expandPath(sel);
                        } else {
                            moveTreeSelection(tree, 1);
                        }
                        e.consume();
                    }
                } else if (code == KeyEvent.VK_LEFT && searchField.getText().isEmpty()) {
                    TreePath sel = tree.getSelectionPath();
                    if (sel != null) {
                        if (tree.isExpanded(sel)) {
                            tree.collapsePath(sel);
                        } else if (sel.getPathCount() > 2) {
                            TreePath parent = sel.getParentPath();
                            tree.setSelectionPath(parent);
                            tree.scrollPathToVisible(parent);
                        }
                        e.consume();
                    }
                } else if (code == KeyEvent.VK_ENTER) {
                    activateSelectedNode.run();
                    e.consume();
                } else if (code == KeyEvent.VK_ESCAPE && !searchField.getText().isEmpty()) {
                    searchField.setText("");
                    e.consume();
                }
            }
        });

        tree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) {
                    activateSelectedNode.run();
                    e.consume();
                }
            }
        });

        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1) {
                    return;
                }
                int row = tree.getClosestRowForLocation(e.getX(), e.getY());
                if (row < 0) {
                    return;
                }
                Rectangle bounds = tree.getRowBounds(row);
                if (bounds == null || e.getY() < bounds.y || e.getY() >= bounds.y + bounds.height) {
                    return;
                }
                // Clicks to the left of row bounds hit the expand/collapse toggle arrow: let JTree handle them.
                if (e.getX() < bounds.x) {
                    return;
                }
                TreePath path = tree.getPathForRow(row);
                if (path == null) {
                    return;
                }
                tree.setSelectionPath(path);
                Object userObj = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
                if (userObj instanceof FolderNodeData) {
                    toggleExpand(tree, path);
                } else if (userObj instanceof DataSourceNodeData dsNode) {
                    commitSelection(dsNode.descriptor(), null, popup);
                } else if (userObj instanceof SchemaNodeData schemaNode) {
                    commitSelection(schemaNode.dataSource(), schemaNode.schema().key(), popup);
                }
            }
        });

        return popup;
    }

    private void commitSelection(@NotNull DataSourceDescriptor ds,
                                 @Nullable String explicitSchemaKey,
                                 @NotNull JBPopup popup) {
        this.selectedDataSource = ds;
        if (explicitSchemaKey != null) {
            this.selectedSchemaKey = explicitSchemaKey.isBlank() ? null : explicitSchemaKey;
        }
        updateButtonPresentation();
        popup.closeOk(null);
        onSelectionChanged.accept(ds, explicitSchemaKey);
    }

    private void restoreInitialExpansion(@NotNull Tree tree, @NotNull DefaultMutableTreeNode root) {
        String dsId = selectedDataSource != null ? selectedDataSource.id() : null;
        TreePath targetPath = DataSourceTreeModelBuilder.findTargetPath(root, dsId, selectedSchemaKey);
        if (targetPath != null) {
            TreePath parent = targetPath.getParentPath();
            if (parent != null) {
                tree.expandPath(parent);
            }
            tree.setSelectionPath(targetPath);
            tree.scrollPathToVisible(targetPath);
        } else if (tree.getRowCount() > 0) {
            tree.setSelectionRow(0);
        }
    }

    private static void expandAllRows(@NotNull Tree tree) {
        for (int row = 0; row < tree.getRowCount(); row++) {
            tree.expandRow(row);
        }
    }

    private static void toggleExpand(@NotNull Tree tree, @NotNull TreePath path) {
        if (tree.isExpanded(path)) {
            tree.collapsePath(path);
        } else {
            tree.expandPath(path);
        }
    }

    private static void moveTreeSelection(@NotNull Tree tree, int delta) {
        int count = tree.getRowCount();
        if (count == 0) {
            return;
        }
        int current = tree.getLeadSelectionRow();
        int next;
        if (current < 0) {
            next = delta > 0 ? 0 : count - 1;
        } else {
            next = Math.max(0, Math.min(count - 1, current + delta));
        }
        tree.setSelectionRow(next);
        tree.scrollRowToVisible(next);
    }

    private final class TreeComboAction extends ComboBoxAction {
        private @NotNull ComboBoxButton createButton(@NotNull Presentation presentation) {
            return createComboBoxButton(presentation);
        }

        @Override
        protected @NotNull DefaultActionGroup createPopupActionGroup(@NotNull JComponent button, @NotNull DataContext dataContext) {
            return new DefaultActionGroup();
        }

        @Override
        protected @NotNull JBPopup createActionPopup(@NotNull DataContext context,
                                                     @NotNull JComponent component,
                                                     @Nullable Runnable disposeCallback) {
            return createTreePopup(disposeCallback);
        }

        @Override
        public boolean isSmallVariant() {
            return false;
        }
    }

    private final class DataSourceTreeCellRenderer extends ColoredTreeCellRenderer {
        @Override
        public void customizeCellRenderer(@NotNull JTree tree,
                                          Object value,
                                          boolean selected,
                                          boolean expanded,
                                          boolean leaf,
                                          int row,
                                          boolean hasFocus) {
            if (!(value instanceof DefaultMutableTreeNode node)) {
                return;
            }
            Object userObj = node.getUserObject();
            if (userObj instanceof FolderNodeData folder) {
                setIcon(AllIcons.Nodes.Folder);
                append(folder.name(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
                append("  (" + folder.dataSourceCount() + ")", SimpleTextAttributes.GRAYED_ATTRIBUTES);
            } else if (userObj instanceof DataSourceNodeData dsNode) {
                DataSourceDescriptor ds = dsNode.descriptor();
                Icon icon = ds.icon() != null ? ds.icon() : AllIcons.Nodes.DataTables;
                setIcon(icon);
                boolean isCurrent = selectedDataSource != null && Objects.equals(selectedDataSource.id(), ds.id());
                append(
                    ds.name(),
                    isCurrent ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES
                );
                if (!ds.dbmsName().isBlank()) {
                    append(" [" + ds.dbmsName() + "]", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
                if (ds.readOnly()) {
                    append(" (RO)", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
                if (!ds.schemas().isEmpty()) {
                    append("  (" + ds.schemas().size() + ")", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
            } else if (userObj instanceof SchemaNodeData schemaNode) {
                SchemaDescriptor schema = schemaNode.schema();
                Icon icon = schema.icon() != null ? schema.icon() : AllIcons.Nodes.DataSchema;
                setIcon(icon);
                boolean isCurrent = selectedDataSource != null
                    && Objects.equals(selectedDataSource.id(), schemaNode.dataSource().id())
                    && Objects.equals(selectedSchemaKey, schema.key());
                append(
                    schema.displayName(),
                    isCurrent ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES
                );
            }
        }
    }
}
