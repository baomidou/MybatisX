package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.json.psi.JsonArray;
import com.intellij.json.psi.JsonBooleanLiteral;
import com.intellij.json.psi.JsonFile;
import com.intellij.json.psi.JsonObject;
import com.intellij.json.psi.JsonProperty;
import com.intellij.json.psi.JsonStringLiteral;
import com.intellij.json.psi.JsonValue;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 检查 type-mapping/*.json 中无效的别名（指向不存在/已禁用规则、自引用或循环引用）。
 */
public class TypeMappingAliasInspection extends LocalInspectionTool {

    private static final int MAX_ALIAS_HOPS = 5;

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("typeMapping.inspection.alias.description");
    }

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        PsiFile file = holder.getFile();
        if (!(file instanceof JsonFile) || !isTypeMappingFile(file)) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new PsiElementVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile visited) {
                if (visited instanceof JsonFile jsonFile) {
                    inspectFile(jsonFile, holder);
                }
            }
        };
    }

    private static boolean isTypeMappingFile(@NotNull PsiFile file) {
        VirtualFile vf = file.getOriginalFile().getVirtualFile();
        if (vf != null) {
            if (vf.isDirectory() || !vf.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
                return false;
            }
            VirtualFile parent = vf.getParent();
            return parent != null && "type-mapping".equals(parent.getName());
        }
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".json")) {
            return false;
        }
        PsiDirectory dir = file.getContainingDirectory();
        return dir != null && "type-mapping".equals(dir.getName());
    }

    private static void inspectFile(@NotNull JsonFile file, @NotNull ProblemsHolder holder) {
        if (!(file.getTopLevelValue() instanceof JsonObject root)) {
            return;
        }
        JsonProperty aliasesProp = root.findProperty("aliases");
        if (aliasesProp == null || !(aliasesProp.getValue() instanceof JsonObject aliasesObj)) {
            return;
        }
        List<JsonProperty> aliasProperties = aliasesObj.getPropertyList();
        if (aliasProperties.isEmpty()) {
            return;
        }

        Set<String> activeRuleTypes = collectActiveRuleTypes(root);
        Map<String, String> aliasMap = new LinkedHashMap<>();
        for (JsonProperty prop : aliasProperties) {
            if (prop.getValue() instanceof JsonStringLiteral literal) {
                String key = normalize(prop.getName());
                String val = normalize(literal.getValue());
                if (!key.isEmpty() && !val.isEmpty()) {
                    aliasMap.putIfAbsent(key, val);
                }
            }
        }

        LocalQuickFix quickFix = new RemoveUnusedAliasQuickFix();
        for (JsonProperty prop : aliasProperties) {
            if (!(prop.getValue() instanceof JsonStringLiteral literal)) {
                continue;
            }
            String key = normalize(prop.getName());
            String directTarget = normalize(literal.getValue());
            if (key.isEmpty() || directTarget.isEmpty()) {
                continue;
            }
            if (key.equals(directTarget)) {
                holder.registerProblem(
                    prop,
                    MybatisXBundle.message("typeMapping.inspection.alias.selfReference", prop.getName()),
                    ProblemHighlightType.WARNING,
                    quickFix
                );
                continue;
            }

            Resolution resolution = resolveAliasTarget(key, aliasMap);
            if (resolution.cyclic) {
                holder.registerProblem(
                    prop,
                    MybatisXBundle.message("typeMapping.inspection.alias.cyclic", prop.getName()),
                    ProblemHighlightType.WARNING,
                    quickFix
                );
            } else if (!activeRuleTypes.contains(resolution.target)) {
                holder.registerProblem(
                    prop,
                    MybatisXBundle.message("typeMapping.inspection.alias.unresolved", prop.getName(), resolution.target),
                    ProblemHighlightType.WARNING,
                    quickFix
                );
            }
        }
    }

    private static Set<String> collectActiveRuleTypes(@NotNull JsonObject root) {
        Set<String> types = new HashSet<>();
        JsonProperty rulesProp = root.findProperty("rules");
        if (rulesProp == null || !(rulesProp.getValue() instanceof JsonArray rulesArray)) {
            return types;
        }
        for (JsonValue item : rulesArray.getValueList()) {
            if (!(item instanceof JsonObject ruleObj)) {
                continue;
            }
            JsonProperty enabledProp = ruleObj.findProperty("enabled");
            if (enabledProp != null
                && enabledProp.getValue() instanceof JsonBooleanLiteral boolLit
                && !boolLit.getValue()) {
                continue;
            }
            JsonProperty typeProp = ruleObj.findProperty("type");
            if (typeProp != null && typeProp.getValue() instanceof JsonStringLiteral typeLit) {
                String type = normalize(typeLit.getValue());
                if (!type.isEmpty()) {
                    types.add(type);
                }
            }
        }
        return types;
    }

    private static Resolution resolveAliasTarget(String startKey, Map<String, String> aliasMap) {
        Set<String> visited = new HashSet<>();
        visited.add(startKey);
        String current = aliasMap.get(startKey);
        for (int i = 0; i < MAX_ALIAS_HOPS && current != null; i++) {
            if (!visited.add(current)) {
                return new Resolution(current, true);
            }
            String next = aliasMap.get(current);
            if (next == null) {
                return new Resolution(current, false);
            }
            current = next;
        }
        return new Resolution(current == null ? "" : current, false);
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).trim();
    }

    private record Resolution(String target, boolean cyclic) {
    }

    private static final class RemoveUnusedAliasQuickFix implements LocalQuickFix {

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message("typeMapping.inspection.alias.removeFix");
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            JsonProperty prop = PsiTreeUtil.getParentOfType(element, JsonProperty.class, false);
            if (prop != null && prop.isValid()) {
                prop.delete();
            }
        }
    }
}
