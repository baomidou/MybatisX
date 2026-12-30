package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiField;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Resolves MyBatis-Plus logical deletion metadata for an entity:
 * <ol>
 *     <li>Scans {@code @TableLogic} across the entity class and all superclasses (e.g. {@code BaseDO}).</li>
 *     <li>Falls back to {@code application*.yml/yaml/properties} global MyBatis-Plus configuration
 *         ({@code mybatis-plus.global-config.db-config.logic-delete-field}, {@code logic-not-delete-value},
 *         {@code logic-delete-value}).</li>
 *     <li>Always attaches user-configured fallback defaults from {@link MybatisXDataSourceState}
 *         so {@link LogicDeleteMode#LOGIC_DELETE} works even when no metadata is detected.</li>
 * </ol>
 */
public final class LogicDeleteResolver {

    private static final Set<String> TABLE_LOGIC_ANNOTATIONS = Set.of(
        "com.baomidou.mybatisplus.annotation.TableLogic",
        "com.baomidou.mybatisplus.annotations.TableLogic"
    );

    private static final List<String> CONFIG_FILE_NAMES = List.of(
        "application.yml",
        "application.yaml",
        "application.properties",
        "application-dev.yml",
        "application-dev.yaml",
        "application-local.yml",
        "application-local.yaml",
        "bootstrap.yml",
        "bootstrap.yaml"
    );

    public record GlobalLogicDeleteProps(
        @Nullable String field,
        @Nullable String notDeleteValue,
        @Nullable String deleteValue,
        @Nullable String sourceFileName
    ) {
        public boolean hasAny() {
            return (field != null && !field.isBlank())
                || (notDeleteValue != null && !notDeleteValue.isBlank())
                || (deleteValue != null && !deleteValue.isBlank());
        }
    }

    private LogicDeleteResolver() {
    }

    public static @NotNull LogicDeleteConfig resolve(@NotNull Project project,
                                                     @NotNull EntityMetadataResolver.EntityMetadata entityMeta,
                                                     @Nullable VirtualFile contextFile) {
        String fallbackCol = MybatisXDataSourceState.getDefaultLogicDeleteColumnSafe();
        String fallbackNotDel = MybatisXDataSourceState.getDefaultLogicNotDeletedValueSafe();
        String fallbackDel = MybatisXDataSourceState.getDefaultLogicDeletedValueSafe();

        GlobalLogicDeleteProps globalProps = null;

        PsiClass entityClass = entityMeta.entityClass();
        if (entityClass != null) {
            for (PsiClass cls : EntityMetadataResolver.collectClassHierarchy(entityClass)) {
                java.util.Map<String, List<PsiAnnotation>> extraAnns =
                    EntityMetadataResolver.collectConstructorAndGetterAnnotations(cls);
                for (PsiField field : cls.getFields()) {
                    List<PsiAnnotation> allAnns = EntityMetadataResolver.mergeFieldAnnotations(
                        field, extraAnns.get(field.getName())
                    );
                    PsiAnnotation logicAnn = findTableLogicAnnotation(allAnns);
                    if (logicAnn == null) {
                        continue;
                    }
                    String column = EntityMetadataResolver.resolveFieldColumnName(field, allAnns);
                    String notDel = EntityMetadataResolver.readStringAttribute(logicAnn, "value");
                    String delVal = EntityMetadataResolver.readStringAttribute(logicAnn, "delval");
                    if ((notDel == null || notDel.isBlank()) || (delVal == null || delVal.isBlank())) {
                        globalProps = resolveGlobalConfig(project, contextFile);
                        if ((notDel == null || notDel.isBlank()) && globalProps != null) {
                            notDel = globalProps.notDeleteValue();
                        }
                        if ((delVal == null || delVal.isBlank()) && globalProps != null) {
                            delVal = globalProps.deleteValue();
                        }
                    }
                    String ownerName = cls.getName() != null ? cls.getName() : "Entity";
                    return LogicDeleteConfig.detected(
                        column,
                        notDel,
                        delVal,
                        "@TableLogic (" + ownerName + "." + field.getName() + ")",
                        fallbackCol,
                        fallbackNotDel,
                        fallbackDel
                    );
                }
            }
        }

        // No @TableLogic found on entity hierarchy -> check global Spring Boot MyBatis-Plus config
        globalProps = resolveGlobalConfig(project, contextFile);
        if (globalProps != null && globalProps.field() != null && !globalProps.field().isBlank()) {
            String globalField = globalProps.field().trim();
            // Match either Java property name or DB column name on the entity
            String matchedCol = matchGlobalLogicField(entityMeta, globalField);
            if (matchedCol != null) {
                return LogicDeleteConfig.detected(
                    matchedCol,
                    globalProps.notDeleteValue(),
                    globalProps.deleteValue(),
                    globalProps.sourceFileName() != null ? globalProps.sourceFileName() : "mybatis-plus global-config",
                    fallbackCol,
                    fallbackNotDel,
                    fallbackDel
                );
            }
        }

        return LogicDeleteConfig.none(fallbackCol, fallbackNotDel, fallbackDel);
    }

    private static @Nullable String matchGlobalLogicField(@NotNull EntityMetadataResolver.EntityMetadata entityMeta,
                                                          @NotNull String globalField) {
        if (entityMeta.entityClass() == null || entityMeta.columns().isEmpty()) {
            return EntityMetadataResolver.camelToUnderline(globalField);
        }
        String byProp = entityMeta.propertyToColumn().get(globalField);
        if (byProp != null) {
            return byProp;
        }
        String lower = globalField.toLowerCase(Locale.ROOT);
        for (String col : entityMeta.columns()) {
            if (col.equalsIgnoreCase(lower)) {
                return col;
            }
        }
        String snake = EntityMetadataResolver.camelToUnderline(globalField);
        for (String col : entityMeta.columns()) {
            if (col.equalsIgnoreCase(snake)) {
                return col;
            }
        }
        return null;
    }

    private static @Nullable PsiAnnotation findTableLogicAnnotation(@NotNull List<PsiAnnotation> annotations) {
        for (PsiAnnotation ann : annotations) {
            if (EntityMetadataResolver.matchesAnnotation(ann, TABLE_LOGIC_ANNOTATIONS, Set.of("TableLogic"))) {
                return ann;
            }
        }
        return null;
    }

    public static @Nullable GlobalLogicDeleteProps resolveGlobalConfig(@NotNull Project project,
                                                                       @Nullable VirtualFile contextFile) {
        Set<VirtualFile> candidateDirs = new LinkedHashSet<>();
        if (contextFile != null && contextFile.isValid()) {
            Module module = ModuleUtilCore.findModuleForFile(contextFile, project);
            if (module != null) {
                for (VirtualFile root : ModuleRootManager.getInstance(module).getSourceRoots()) {
                    candidateDirs.add(root);
                }
                for (VirtualFile root : ModuleRootManager.getInstance(module).getContentRoots()) {
                    addStandardResourceDirs(root, candidateDirs);
                }
            }
        }
        for (VirtualFile root : ProjectRootManager.getInstance(project).getContentSourceRoots()) {
            candidateDirs.add(root);
        }
        for (VirtualFile root : ProjectRootManager.getInstance(project).getContentRoots()) {
            addStandardResourceDirs(root, candidateDirs);
        }

        String field = null;
        String notDel = null;
        String delVal = null;
        String sourceName = null;

        for (VirtualFile dir : candidateDirs) {
            if (dir == null || !dir.isValid() || !dir.isDirectory()) {
                continue;
            }
            for (String fileName : CONFIG_FILE_NAMES) {
                VirtualFile vf = dir.findChild(fileName);
                if (vf == null || !vf.isValid() || vf.isDirectory()) {
                    continue;
                }
                GlobalLogicDeleteProps parsed = parseConfigFile(vf);
                if (parsed == null || !parsed.hasAny()) {
                    continue;
                }
                if (field == null && parsed.field() != null) {
                    field = parsed.field();
                }
                if (notDel == null && parsed.notDeleteValue() != null) {
                    notDel = parsed.notDeleteValue();
                }
                if (delVal == null && parsed.deleteValue() != null) {
                    delVal = parsed.deleteValue();
                }
                if (sourceName == null) {
                    sourceName = fileName;
                }
                if (field != null && notDel != null && delVal != null) {
                    return new GlobalLogicDeleteProps(field, notDel, delVal, sourceName);
                }
            }
        }
        if (field != null || notDel != null || delVal != null) {
            return new GlobalLogicDeleteProps(field, notDel, delVal, sourceName);
        }
        return null;
    }

    private static void addStandardResourceDirs(@NotNull VirtualFile contentRoot,
                                                @NotNull Set<VirtualFile> out) {
        VirtualFile srcMainRes = contentRoot.findFileByRelativePath("src/main/resources");
        if (srcMainRes != null && srcMainRes.isDirectory()) {
            out.add(srcMainRes);
        }
        VirtualFile res = contentRoot.findChild("resources");
        if (res != null && res.isDirectory()) {
            out.add(res);
        }
    }

    private static @Nullable GlobalLogicDeleteProps parseConfigFile(@NotNull VirtualFile vf) {
        try {
            if (vf.getLength() > 512 * 1024) {
                return null;
            }
            String text = VfsUtilCore.loadText(vf);
            if (!text.contains("logic-delete") && !text.contains("logicDelete")
                && !text.contains("logic-not-delete") && !text.contains("logicNotDelete")) {
                return null;
            }
            String name = vf.getName();
            if (name.endsWith(".properties")) {
                return parsePropertiesText(text, name);
            }
            return parseYamlText(text, name);
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    public static @NotNull GlobalLogicDeleteProps parsePropertiesText(@NotNull String text,
                                                                      @Nullable String sourceName) {
        String field = null;
        String notDel = null;
        String delVal = null;
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            int sep = line.indexOf('=');
            if (sep < 0) {
                sep = line.indexOf(':');
            }
            if (sep <= 0) {
                continue;
            }
            String key = normalizePropKey(line.substring(0, sep));
            String val = unquoteScalar(line.substring(sep + 1));
            if (val == null || val.isEmpty()) {
                continue;
            }
            if (key.endsWith("logicdeletefield")) {
                field = val;
            } else if (key.endsWith("logicnotdeletevalue")) {
                notDel = val;
            } else if (key.endsWith("logicdeletevalue")) {
                delVal = val;
            }
        }
        return new GlobalLogicDeleteProps(field, notDel, delVal, sourceName);
    }

    public static @NotNull GlobalLogicDeleteProps parseYamlText(@NotNull String text,
                                                                @Nullable String sourceName) {
        String field = null;
        String notDel = null;
        String delVal = null;
        Deque<YamlFrame> stack = new ArrayDeque<>();

        for (String rawLine : text.split("\\r?\\n")) {
            String withoutComment = stripYamlComment(rawLine);
            if (withoutComment.isBlank()) {
                continue;
            }
            int indent = countLeadingSpaces(withoutComment);
            String trimmed = withoutComment.trim();
            if (trimmed.equals("---") || trimmed.startsWith("- ")) {
                if (trimmed.equals("---")) {
                    stack.clear();
                }
                continue;
            }
            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String keyPart = trimmed.substring(0, colon).trim();
            String valuePart = trimmed.substring(colon + 1).trim();

            while (!stack.isEmpty() && stack.peek().indent() >= indent) {
                stack.pop();
            }
            String fullKey = buildFullYamlPath(stack, keyPart);
            if (valuePart.isEmpty()) {
                stack.push(new YamlFrame(indent, keyPart));
                continue;
            }
            String normKey = normalizePropKey(fullKey);
            String val = unquoteScalar(valuePart);
            if (val == null || val.isEmpty()) {
                continue;
            }
            if (normKey.contains("mybatisplus") && normKey.endsWith("logicdeletefield")) {
                field = val;
            } else if (normKey.contains("mybatisplus") && normKey.endsWith("logicnotdeletevalue")) {
                notDel = val;
            } else if (normKey.contains("mybatisplus") && normKey.endsWith("logicdeletevalue")) {
                delVal = val;
            }
        }
        return new GlobalLogicDeleteProps(field, notDel, delVal, sourceName);
    }

    private record YamlFrame(int indent, @NotNull String key) {
    }

    private static @NotNull String buildFullYamlPath(@NotNull Deque<YamlFrame> stack, @NotNull String leaf) {
        if (stack.isEmpty()) {
            return leaf;
        }
        List<String> parts = new ArrayList<>();
        for (YamlFrame frame : stack) {
            parts.add(0, frame.key());
        }
        parts.add(leaf);
        return String.join(".", parts);
    }

    private static @NotNull String normalizePropKey(@NotNull String key) {
        return key.trim().toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
    }

    private static int countLeadingSpaces(@NotNull String line) {
        int count = 0;
        while (count < line.length()) {
            char c = line.charAt(count);
            if (c == ' ') {
                count++;
            } else if (c == '\t') {
                count += 2;
            } else {
                break;
            }
        }
        return count;
    }

    private static @NotNull String stripYamlComment(@NotNull String line) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == '#' && !inSingle && !inDouble && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static @Nullable String unquoteScalar(@NotNull String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() >= 2 && ((trimmed.startsWith("\"") && trimmed.endsWith("\""))
            || (trimmed.startsWith("'") && trimmed.endsWith("'")))) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }
}
