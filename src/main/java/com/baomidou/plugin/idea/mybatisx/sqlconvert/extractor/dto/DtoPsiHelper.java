package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.ide.util.PackageUtil;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiRecordComponent;
import com.intellij.psi.PsiType;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * IDEA PSI utilities for inspecting existing DTO classes and creating new {@code .java} DTO files.
 */
public final class DtoPsiHelper {

    private static final Set<String> LOMBOK_BUILDER_ANNOTATIONS = Set.of(
        "lombok.Builder",
        "lombok.experimental.SuperBuilder"
    );
    private static final Set<String> LOMBOK_SETTER_ANNOTATIONS = Set.of(
        "lombok.Data",
        "lombok.Setter"
    );
    private static final Set<String> LOMBOK_NO_ARG_ANNOTATIONS = Set.of(
        "lombok.NoArgsConstructor",
        "lombok.Data"
    );
    private static final Set<String> LOMBOK_ALL_ARG_ANNOTATIONS = Set.of(
        "lombok.AllArgsConstructor",
        "lombok.Value"
    );

    public enum CreateStatus {
        CREATED,
        OVERWRITTEN,
        ALREADY_EXISTS,
        FAILED
    }

    public record CreateFileResult(
        @NotNull CreateStatus status,
        @Nullable PsiFile file,
        @Nullable String message
    ) {
    }

    private DtoPsiHelper() {
    }

    /**
     * Resolves an existing project class by its fully qualified name inside a read action.
     */
    public static @Nullable PsiClass findClass(@NotNull Project project, @Nullable String qualifiedName) {
        if (qualifiedName == null || qualifiedName.isBlank()) {
            return null;
        }
        String trimmed = qualifiedName.trim();
        return ReadAction.compute(() ->
            JavaPsiFacade.getInstance(project).findClass(trimmed, GlobalSearchScope.projectScope(project))
        );
    }

    /**
     * Inspects an existing {@link PsiClass} and maps its fields against the current query result selection.
     */
    public static @NotNull DtoTargetSpec inspectExistingClass(@NotNull PsiClass psiClass,
                                                              @NotNull ResultSelectionData selection) {
        return ReadAction.compute(() -> {
            String className = psiClass.getName() != null ? psiClass.getName() : "DTO";
            String fqn = psiClass.getQualifiedName();
            String packageName = (fqn != null && fqn.contains("."))
                ? fqn.substring(0, fqn.lastIndexOf('.'))
                : null;

            boolean isRecord = psiClass.isRecord();
            boolean hasBuilder = hasAnyAnnotation(psiClass, LOMBOK_BUILDER_ANNOTATIONS);
            boolean hasClassSetter = hasAnyAnnotation(psiClass, LOMBOK_SETTER_ANNOTATIONS);
            boolean hasNoArgCtor = hasAnyAnnotation(psiClass, LOMBOK_NO_ARG_ANNOTATIONS);
            boolean hasAllArgCtor = isRecord || hasAnyAnnotation(psiClass, LOMBOK_ALL_ARG_ANNOTATIONS);

            Map<String, String> setterByFieldLower = new LinkedHashMap<>();
            for (PsiMethod method : psiClass.getAllMethods()) {
                if (method.isConstructor() || method.hasModifierProperty(PsiModifier.STATIC)) {
                    continue;
                }
                String name = method.getName();
                if (name.startsWith("set") && name.length() > 3 && method.getParameterList().getParametersCount() == 1
                    && method.hasModifierProperty(PsiModifier.PUBLIC)) {
                    String prop = Character.toLowerCase(name.charAt(3)) + name.substring(4);
                    setterByFieldLower.putIfAbsent(prop.toLowerCase(Locale.ROOT), name);
                }
                if ("builder".equals(name) && method.hasModifierProperty(PsiModifier.STATIC)
                    && method.getParameterList().getParametersCount() == 0) {
                    hasBuilder = true;
                }
            }

            List<DtoCodeGenerator.ExistingFieldInfo> existingFields = new ArrayList<>();
            List<String> constructorFieldOrder = new ArrayList<>();

            if (isRecord) {
                for (PsiRecordComponent component : psiClass.getRecordComponents()) {
                    String name = component.getName();
                    PsiType type = component.getType();
                    String canonical = type.getCanonicalText();
                    String simple = type.getPresentableText();
                    existingFields.add(new DtoCodeGenerator.ExistingFieldInfo(
                        name, canonical, simple, false, null, true
                    ));
                    constructorFieldOrder.add(name);
                }
            } else {
                List<PsiField> instanceFields = new ArrayList<>();
                for (PsiField field : psiClass.getAllFields()) {
                    if (field.hasModifierProperty(PsiModifier.STATIC)
                        || field.hasModifierProperty(PsiModifier.TRANSIENT)
                        || field.getName().equals("serialVersionUID")) {
                        continue;
                    }
                    String fieldName = field.getName();
                    if (existingFields.stream().anyMatch(f -> f.fieldName().equals(fieldName))) {
                        continue;
                    }
                    PsiType type = field.getType();
                    String canonical = type.getCanonicalText();
                    String simple = type.getPresentableText();
                    boolean fieldHasSetterAnnotation = hasAnyAnnotation(field, Set.of("lombok.Setter"));
                    String explicitSetter = setterByFieldLower.get(fieldName.toLowerCase(Locale.ROOT));
                    boolean hasSetter = explicitSetter != null || hasClassSetter || fieldHasSetterAnnotation;
                    if (!field.hasModifierProperty(PsiModifier.FINAL) || hasSetter) {
                        existingFields.add(new DtoCodeGenerator.ExistingFieldInfo(
                            fieldName,
                            canonical,
                            simple,
                            hasSetter,
                            explicitSetter != null ? explicitSetter : DtoFieldSpec.defaultSetterName(fieldName),
                            false
                        ));
                    }
                    instanceFields.add(field);
                }

                PsiMethod[] constructors = psiClass.getConstructors();
                if (constructors.length == 0) {
                    hasNoArgCtor = true;
                } else {
                    PsiMethod bestAllArg = null;
                    for (PsiMethod ctor : constructors) {
                        if (!ctor.hasModifierProperty(PsiModifier.PUBLIC)) {
                            continue;
                        }
                        int count = ctor.getParameterList().getParametersCount();
                        if (count == 0) {
                            hasNoArgCtor = true;
                        } else if (bestAllArg == null || count > bestAllArg.getParameterList().getParametersCount()) {
                            bestAllArg = ctor;
                        }
                    }
                    if (bestAllArg != null) {
                        int paramCount = bestAllArg.getParameterList().getParametersCount();
                        if (paramCount >= instanceFields.size() && paramCount > 0) {
                            hasAllArgCtor = true;
                            for (PsiParameter p : bestAllArg.getParameterList().getParameters()) {
                                constructorFieldOrder.add(p.getName());
                            }
                        }
                    }
                }
                if (constructorFieldOrder.isEmpty() && hasAllArgCtor) {
                    for (PsiField f : instanceFields) {
                        constructorFieldOrder.add(f.getName());
                    }
                }
            }

            boolean anySetter = existingFields.stream().anyMatch(DtoCodeGenerator.ExistingFieldInfo::hasSetter);
            DtoGenerationStyle recommended;
            if (isRecord) {
                recommended = DtoGenerationStyle.CONSTRUCTOR;
            } else if (hasBuilder) {
                recommended = DtoGenerationStyle.BUILDER;
            } else if (anySetter) {
                recommended = DtoGenerationStyle.SETTER;
            } else if (hasAllArgCtor) {
                recommended = DtoGenerationStyle.CONSTRUCTOR;
            } else {
                recommended = DtoGenerationStyle.SETTER;
            }

            return DtoCodeGenerator.buildTargetForExistingDto(
                className,
                packageName,
                selection,
                existingFields,
                hasBuilder,
                hasNoArgCtor,
                hasAllArgCtor,
                isRecord,
                constructorFieldOrder,
                recommended
            );
        });
    }

    /**
     * Resolves a default source root directory in the project for creating new DTO files.
     */
    public static @Nullable PsiDirectory findDefaultSourceRoot(@NotNull Project project,
                                                                 @Nullable VirtualFile hintFile) {
        return ReadAction.compute(() -> {
            PsiManager psiManager = PsiManager.getInstance(project);
            ModuleManager moduleManager = ModuleManager.getInstance(project);
            Module hintModule = null;
            if (hintFile != null) {
                for (Module m : moduleManager.getModules()) {
                    ModuleRootManager rootManager = ModuleRootManager.getInstance(m);
                    for (VirtualFile root : rootManager.getSourceRoots(false)) {
                        if (hintFile.getPath().startsWith(root.getParent() != null ? root.getParent().getPath() : root.getPath())) {
                            hintModule = m;
                            break;
                        }
                    }
                    if (hintModule != null) {
                        break;
                    }
                }
            }
            if (hintModule != null) {
                VirtualFile javaRoot = findPreferredJavaSourceRoot(hintModule);
                if (javaRoot != null) {
                    return psiManager.findDirectory(javaRoot);
                }
            }
            for (Module m : moduleManager.getModules()) {
                VirtualFile javaRoot = findPreferredJavaSourceRoot(m);
                if (javaRoot != null) {
                    return psiManager.findDirectory(javaRoot);
                }
            }
            return null;
        });
    }

    /**
     * Creates or overwrites a {@code .java} DTO file in the target package directory.
     */
    public static @NotNull CreateFileResult createDtoJavaFile(@NotNull Project project,
                                                              @Nullable PsiDirectory explicitBaseDir,
                                                              @Nullable VirtualFile hintFile,
                                                              @NotNull String targetPackage,
                                                              @NotNull String className,
                                                              @NotNull String sourceContent,
                                                              boolean allowOverwrite) {
        String fileName = className.trim() + ".java";
        try {
            PsiDirectory targetDir = resolveOrCreatePackageDir(project, explicitBaseDir, hintFile, targetPackage.trim());
            if (targetDir == null) {
                return new CreateFileResult(CreateStatus.FAILED, null, "Unable to locate or create source directory for package: " + targetPackage);
            }
            PsiFile existing = ReadAction.compute(() -> targetDir.findFile(fileName));
            if (existing != null && !allowOverwrite) {
                return new CreateFileResult(CreateStatus.ALREADY_EXISTS, existing, fileName);
            }
            PsiFile[] resultHolder = new PsiFile[1];
            WriteCommandAction.runWriteCommandAction(project, "Create DTO " + className, null, () -> {
                PsiFile newFile = PsiFileFactory.getInstance(project)
                    .createFileFromText(fileName, JavaFileType.INSTANCE, sourceContent);
                PsiFile saved;
                if (existing != null) {
                    existing.delete();
                }
                saved = (PsiFile) targetDir.add(newFile);
                if (saved instanceof PsiJavaFile) {
                    CodeStyleManager.getInstance(project).reformat(saved);
                }
                resultHolder[0] = saved;
            });
            return new CreateFileResult(
                existing != null ? CreateStatus.OVERWRITTEN : CreateStatus.CREATED,
                resultHolder[0],
                resultHolder[0] != null ? resultHolder[0].getVirtualFile().getPath() : fileName
            );
        } catch (Exception ex) {
            return new CreateFileResult(CreateStatus.FAILED, null, ex.getMessage());
        }
    }

    public static void openFileInEditor(@NotNull Project project, @Nullable PsiFile file) {
        if (file == null || file.getVirtualFile() == null) {
            return;
        }
        FileEditorManager.getInstance(project).openFile(file.getVirtualFile(), true);
    }

    private static @Nullable PsiDirectory resolveOrCreatePackageDir(@NotNull Project project,
                                                                    @Nullable PsiDirectory explicitBaseDir,
                                                                    @Nullable VirtualFile hintFile,
                                                                    @NotNull String targetPackage) {
        if (explicitBaseDir != null) {
            if (targetPackage.isEmpty()) {
                return explicitBaseDir;
            }
            return WriteCommandAction.writeCommandAction(project).compute(() -> {
                PsiDirectory current = explicitBaseDir;
                for (String part : targetPackage.split("\\.")) {
                    if (part.isBlank()) {
                        continue;
                    }
                    PsiDirectory sub = current.findSubdirectory(part);
                    current = sub != null ? sub : current.createSubdirectory(part);
                }
                return current;
            });
        }
        PsiDirectory sourceRoot = findDefaultSourceRoot(project, hintFile);
        if (sourceRoot != null) {
            if (targetPackage.isEmpty()) {
                return sourceRoot;
            }
            return WriteCommandAction.writeCommandAction(project).compute(() -> {
                PsiDirectory current = sourceRoot;
                for (String part : targetPackage.split("\\.")) {
                    if (part.isBlank()) {
                        continue;
                    }
                    PsiDirectory sub = current.findSubdirectory(part);
                    current = sub != null ? sub : current.createSubdirectory(part);
                }
                return current;
            });
        }
        Module[] modules = ModuleManager.getInstance(project).getModules();
        if (modules.length == 0) {
            return null;
        }
        return PackageUtil.findOrCreateDirectoryForPackage(modules[0], targetPackage, null, false);
    }

    private static @Nullable VirtualFile findPreferredJavaSourceRoot(@NotNull Module module) {
        ModuleRootManager rootManager = ModuleRootManager.getInstance(module);
        VirtualFile[] roots = rootManager.getSourceRoots(false);
        VirtualFile fallback = null;
        for (VirtualFile root : roots) {
            String path = root.getPath().replace('\\', '/').toLowerCase(Locale.ROOT);
            if (path.endsWith("/src/main/java")) {
                return root;
            }
            if (fallback == null && !path.contains("resources")) {
                fallback = root;
            }
        }
        return fallback;
    }

    private static boolean hasAnyAnnotation(@NotNull PsiClass psiClass, @NotNull Set<String> fqns) {
        for (String fqn : fqns) {
            PsiAnnotation annotation = psiClass.getAnnotation(fqn);
            if (annotation != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAnyAnnotation(@NotNull PsiField psiField, @NotNull Set<String> fqns) {
        for (String fqn : fqns) {
            PsiAnnotation annotation = psiField.getAnnotation(fqn);
            if (annotation != null) {
                return true;
            }
        }
        return false;
    }
}
