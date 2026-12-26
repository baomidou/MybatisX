package com.baomidou.plugin.idea.mybatisx.util;

import com.intellij.openapi.util.IconLoader;

import javax.swing.*;

/**
 * The interface Icons.
 *
 * @author yanglin
 */
public interface Icons {

    String JAVAEE_PERSISTENCE_ID_PNG = "/javaee/persistenceId.png";

    /**
     * The constant PARAM_COMPLETION_ICON.
     */
    String IMAGES_MAPPER_METHOD_SVG = "/images/mapper_method.svg";
    /**
     * mapper.xml文件中的方法左边的提示图标
     */
    String IMAGES_STATEMENT_SVG = "/images/statement.svg";

    /**
     * 静态缓存的图标实例，避免在 LineMarker / IconProvider 高频渲染路径中重复查找加载
     */
    Icon PERSISTENCE_ID_ICON = IconLoader.getIcon(JAVAEE_PERSISTENCE_ID_PNG, Icons.class);
    Icon MAPPER_LINE_MARKER_ICON = IconLoader.getIcon(IMAGES_MAPPER_METHOD_SVG, Icons.class);
    Icon STATEMENT_LINE_MARKER_ICON = IconLoader.getIcon(IMAGES_STATEMENT_SVG, Icons.class);
}
