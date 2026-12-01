package com.baomidou.plugin.idea.mybatisx.kotlin.util;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParserFacade;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtImportList;
import org.jetbrains.kotlin.psi.KtModifierListOwner;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPackageDirective;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPsiFactory;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.uast.UClass;
import org.jetbrains.uast.UMethod;
import org.jetbrains.uast.UParameter;
import org.jetbrains.uast.UastContextKt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Utility methods for Kotlin PSI / UAST interoperability, import management,
 * and Java-to-Kotlin type mapping (compatible with both K1 and K2 modes).
 */
public final class KotlinPsiUtils {

    private static final Set<String> PRIMITIVE_TYPE_NAMES = Set.of(
        "boolean", "byte", "short", "int", "long", "float", "double", "char", "void"
    );

    private static final Set<String> KOTLIN_DEFAULT_IMPORTED_COLLECTION_FQNS = Set.of(
        "java.util.List",
        "java.util.Collection",
        "java.util.Set",
        "java.util.Map"
    );

    private static final Map<String, String> JAVA_TO_KOTLIN_SIMPLE_TYPES = Map.ofEntries(
        Map.entry("byte", "Byte"),
        Map.entry("Byte", "Byte"),
        Map.entry("java.lang.Byte", "Byte"),
        Map.entry("short", "Short"),
        Map.entry("Short", "Short"),
        Map.entry("java.lang.Short", "Short"),
        Map.entry("int", "Int"),
        Map.entry("Integer", "Int"),
        Map.entry("java.lang.Integer", "Int"),
        Map.entry("long", "Long"),
        Map.entry("Long", "Long"),
        Map.entry("java.lang.Long", "Long"),
        Map.entry("float", "Float"),
        Map.entry("Float", "Float"),
        Map.entry("java.lang.Float", "Float"),
        Map.entry("double", "Double"),
        Map.entry("Double", "Double"),
        Map.entry("java.lang.Double", "Double"),
        Map.entry("boolean", "Boolean"),
        Map.entry("Boolean", "Boolean"),
        Map.entry("java.lang.Boolean", "Boolean"),
        Map.entry("char", "Char"),
        Map.entry("Character", "Char"),
        Map.entry("java.lang.Character", "Char"),
        Map.entry("void", "Unit"),
        Map.entry("Void", "Unit"),
        Map.entry("java.lang.Void", "Unit"),
        Map.entry("Object", "Any"),
        Map.entry("java.lang.Object", "Any"),
        Map.entry("String", "String"),
        Map.entry("java.lang.String", "String"),
        Map.entry("CharSequence", "CharSequence"),
        Map.entry("java.lang.CharSequence", "CharSequence"),
        Map.entry("Number", "Number"),
        Map.entry("java.lang.Number", "Number"),
        Map.entry("java.util.List", "List"),
        Map.entry("java.util.Collection", "Collection"),
        Map.entry("java.util.Set", "Set"),
        Map.entry("java.util.Map", "Map")
    );

    private static final Map<String, String> PRIMITIVE_ARRAY_TYPES = Map.of(
        "byte", "ByteArray",
        "short", "ShortArray",
        "int", "IntArray",
        "long", "LongArray",
        "float", "FloatArray",
        "double", "DoubleArray",
        "boolean", "BooleanArray",
        "char", "CharArray"
    );

    private static final Set<String> KOTLIN_HARD_KEYWORDS = Set.of(
        "as", "break", "class", "continue", "do", "else", "false", "for",
        "fun", "if", "in", "interface", "is", "null", "object", "package",
        "return", "super", "this", "throw", "true", "try", "typealias",
        "typeof", "val", "var", "when", "while"
    );

    private KotlinPsiUtils() {
        throw new UnsupportedOperationException();
    }

    /**
     * Find element at caret, stepping back one character when caret sits immediately
     * before whitespace (for example at end of line after an identifier or closing paren).
     */
    @Nullable
    public static PsiElement findElementAtCaret(@NotNull PsiFile file, @Nullable Editor editor) {
        if (editor == null) {
            return null;
        }
        int offset = editor.getCaretModel().getOffset();
        PsiElement element = file.findElementAt(offset);
        if ((element == null || element instanceof PsiWhiteSpace) && offset > 0) {
            PsiElement prev = file.findElementAt(offset - 1);
            if (prev != null && !(prev instanceof PsiWhiteSpace)) {
                return prev;
            }
        }
        return element;
    }

    /**
     * Convert a Kotlin class/interface to its Light/Java {@link PsiClass}.
     */
    public static Optional<PsiClass> toPsiClass(@Nullable KtClass ktClass) {
        if (ktClass == null || !ktClass.isValid()) {
            return Optional.empty();
        }
        UClass uClass = UastContextKt.toUElement(ktClass, UClass.class);
        if (uClass != null) {
            return Optional.of(uClass.getJavaPsi());
        }
        FqName fqName = ktClass.getFqName();
        if (fqName != null) {
            PsiClass found = JavaPsiFacade.getInstance(ktClass.getProject())
                .findClass(fqName.asString(), GlobalSearchScope.allScope(ktClass.getProject()));
            return Optional.ofNullable(found);
        }
        return Optional.empty();
    }

    /**
     * Convert a Kotlin function to its Light/Java {@link PsiMethod}.
     */
    public static Optional<PsiMethod> toPsiMethod(@Nullable KtNamedFunction ktFunction) {
        if (ktFunction == null || !ktFunction.isValid()) {
            return Optional.empty();
        }
        UMethod uMethod = UastContextKt.toUElement(ktFunction, UMethod.class);
        if (uMethod != null) {
            return Optional.of(uMethod.getJavaPsi());
        }
        KtClass parentClass = PsiTreeUtil.getParentOfType(ktFunction, KtClass.class);
        String name = ktFunction.getName();
        if (parentClass != null && StringUtils.isNotBlank(name)) {
            Optional<PsiClass> psiClassOpt = toPsiClass(parentClass);
            if (psiClassOpt.isPresent()) {
                PsiMethod[] methods = psiClassOpt.get().findMethodsByName(name, false);
                for (PsiMethod method : methods) {
                    if (method.getNavigationElement() == ktFunction) {
                        return Optional.of(method);
                    }
                }
                if (methods.length > 0) {
                    return Optional.of(methods[0]);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Check whether the given PSI element is inside a Kotlin interface.
     */
    public static boolean isElementWithinKotlinInterface(@Nullable PsiElement element) {
        if (element == null) {
            return false;
        }
        if (element instanceof KtClass ktClass) {
            return ktClass.isInterface();
        }
        KtClass parentClass = PsiTreeUtil.getParentOfType(element, KtClass.class);
        return parentClass != null && parentClass.isInterface();
    }

    /**
     * Check whether the Kotlin declaration or parameter carries the specified annotation.
     */
    public static boolean isAnnotationPresent(@NotNull KtModifierListOwner owner, @NotNull Annotation annotation) {
        if (owner instanceof KtParameter ktParameter) {
            UParameter uParameter = UastContextKt.toUElement(ktParameter, UParameter.class);
            PsiElement javaPsi = uParameter != null ? uParameter.getJavaPsi() : null;
            if (javaPsi instanceof PsiModifierListOwner psiOwner
                && JavaUtils.isAnnotationPresent(psiOwner, annotation)) {
                return true;
            }
        } else if (owner instanceof KtNamedFunction ktFunction) {
            Optional<PsiMethod> psiMethod = toPsiMethod(ktFunction);
            if (psiMethod.isPresent() && JavaUtils.isAnnotationPresent(psiMethod.get(), annotation)) {
                return true;
            }
        } else if (owner instanceof KtClass ktClass) {
            Optional<PsiClass> psiClass = toPsiClass(ktClass);
            if (psiClass.isPresent() && JavaUtils.isAnnotationPresent(psiClass.get(), annotation)) {
                return true;
            }
        }

        String qualifiedName = annotation.getQualifiedName();
        String shortName = StringUtils.substringAfterLast(qualifiedName, ".");
        String pkg = StringUtils.substringBeforeLast(qualifiedName, ".");
        for (KtAnnotationEntry entry : owner.getAnnotationEntries()) {
            KtTypeReference typeReference = entry.getTypeReference();
            String typeText = typeReference != null ? typeReference.getText().trim() : "";
            if (qualifiedName.equals(typeText)) {
                return true;
            }
            if (entry.getShortName() != null && shortName.equals(entry.getShortName().asString())) {
                PsiFile file = owner.getContainingFile();
                if (file instanceof KtFile ktFile && isImportedOrSamePackage(ktFile, qualifiedName, pkg)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Check whether any of the given annotations is present on the Kotlin element.
     */
    public static boolean isAnyAnnotationPresent(@NotNull KtModifierListOwner owner, @NotNull Set<Annotation> annotations) {
        for (Annotation annotation : annotations) {
            if (isAnnotationPresent(owner, annotation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Check whether all parameters of the function carry the specified annotation.
     */
    public static boolean isAllParametersWithAnnotation(@NotNull KtNamedFunction function, @NotNull Annotation annotation) {
        for (KtParameter parameter : function.getValueParameters()) {
            if (!isAnnotationPresent(parameter, annotation)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Check whether a Kotlin function declaration is a private or concrete method with a body.
     */
    public static boolean isAbstractInterfaceFunction(@NotNull KtNamedFunction function) {
        return !function.hasBody() && !function.hasModifier(KtTokens.PRIVATE_KEYWORD);
    }

    /**
     * Add a single import directive to a {@link KtFile} if needed.
     */
    public static void addImport(@NotNull KtFile ktFile, @Nullable String fqName) {
        if (StringUtils.isNotBlank(fqName)) {
            addImports(ktFile, List.of(fqName));
        }
    }

    /**
     * Add missing import directives to a {@link KtFile}, filtering out built-in,
     * java.lang, Kotlin default-imported collections, and same-package types.
     */
    public static void addImports(@NotNull KtFile ktFile, @NotNull Collection<String> fqNames) {
        Set<String> toAdd = new LinkedHashSet<>();
        for (String rawFqn : fqNames) {
            if (StringUtils.isBlank(rawFqn)) {
                continue;
            }
            String fqName = rawFqn.trim();
            if (shouldSkipImport(ktFile, fqName) || isAlreadyImported(ktFile, fqName)) {
                continue;
            }
            toAdd.add(fqName);
        }
        if (toAdd.isEmpty()) {
            return;
        }

        Project project = ktFile.getProject();
        KtPsiFactory psiFactory = new KtPsiFactory(project);
        StringBuilder importBlock = new StringBuilder();
        for (String fqName : toAdd) {
            if (!importBlock.isEmpty()) {
                importBlock.append("\n");
            }
            importBlock.append("import ").append(fqName);
        }
        KtFile dummyFile = psiFactory.createFile("dummy_imports.kt", importBlock + "\n");
        List<KtImportDirective> newDirectives = dummyFile.getImportDirectives();
        if (newDirectives.isEmpty()) {
            return;
        }

        PsiParserFacade parserFacade = PsiParserFacade.getInstance(project);
        KtImportList importList = ktFile.getImportList();
        if (importList != null) {
            boolean wasEmpty = importList.getImports().isEmpty();
            for (KtImportDirective directive : newDirectives) {
                if (!importList.getImports().isEmpty()) {
                    importList.add(parserFacade.createWhiteSpaceFromText("\n"));
                }
                importList.add(directive);
            }
            if (wasEmpty) {
                KtPackageDirective pkgDirective = ktFile.getPackageDirective();
                if (pkgDirective != null && pkgDirective.getTextLength() > 0) {
                    PsiElement prev = importList.getPrevSibling();
                    if (!(prev instanceof PsiWhiteSpace) || !prev.getText().contains("\n")) {
                        ktFile.addBefore(parserFacade.createWhiteSpaceFromText("\n\n"), importList);
                    }
                }
                PsiElement next = importList.getNextSibling();
                if (!(next instanceof PsiWhiteSpace) || !next.getText().contains("\n")) {
                    ktFile.addAfter(parserFacade.createWhiteSpaceFromText("\n\n"), importList);
                }
            }
            CodeStyleManager.getInstance(project).reformat(importList);
        } else if (dummyFile.getImportList() != null) {
            KtPackageDirective pkgDirective = ktFile.getPackageDirective();
            PsiElement inserted;
            if (pkgDirective != null && pkgDirective.getTextLength() > 0) {
                inserted = ktFile.addAfter(dummyFile.getImportList(), pkgDirective);
                ktFile.addBefore(parserFacade.createWhiteSpaceFromText("\n\n"), inserted);
            } else {
                inserted = ktFile.addBefore(dummyFile.getImportList(), ktFile.getFirstChild());
            }
            ktFile.addAfter(parserFacade.createWhiteSpaceFromText("\n\n"), inserted);
            CodeStyleManager.getInstance(project).reformat(inserted);
        }
    }

    /**
     * Convert a Java type representation (simple, canonical, primitive, array, or generic)
     * into idiomatic Kotlin type syntax.
     */
    @NotNull
    public static String toKotlinType(@Nullable String javaTypeText, boolean nullable) {
        if (StringUtils.isBlank(javaTypeText)) {
            return nullable ? "Any?" : "Any";
        }
        String text = javaTypeText.trim();
        if (text.endsWith("?")) {
            return text;
        }
        if (text.endsWith("[]")) {
            String component = text.substring(0, text.length() - 2).trim();
            String primitiveArray = PRIMITIVE_ARRAY_TYPES.get(component);
            String result = primitiveArray != null
                ? primitiveArray
                : "Array<" + toKotlinType(component, false) + ">";
            return nullable ? result + "?" : result;
        }

        int ltIdx = text.indexOf('<');
        if (ltIdx > 0 && text.endsWith(">")) {
            String rawType = text.substring(0, ltIdx).trim();
            String argsText = text.substring(ltIdx + 1, text.length() - 1).trim();
            List<String> args = splitTopLevelTypeArgs(argsText);
            List<String> convertedArgs = new ArrayList<>(args.size());
            for (String arg : args) {
                convertedArgs.add(toKotlinType(arg, false));
            }
            String mappedRaw = mapNonGenericType(rawType);
            String result = mappedRaw + "<" + String.join(", ", convertedArgs) + ">";
            return nullable ? result + "?" : result;
        }

        if ("?".equals(text)) {
            return "*";
        }
        if (text.startsWith("? extends ")) {
            return "out " + toKotlinType(text.substring("? extends ".length()), false);
        }
        if (text.startsWith("? super ")) {
            return "in " + toKotlinType(text.substring("? super ".length()), false);
        }

        String result = mapNonGenericType(text);
        if (nullable && !"Unit".equals(result) && !result.endsWith("?")) {
            return result + "?";
        }
        return result;
    }

    /**
     * Escape Kotlin hard keywords with backticks when generating parameter names.
     */
    @NotNull
    public static String escapeKotlinIdentifier(@NotNull String name) {
        if (KOTLIN_HARD_KEYWORDS.contains(name)) {
            return "`" + name + "`";
        }
        return name;
    }

    private static String mapNonGenericType(@NotNull String rawType) {
        String mapped = JAVA_TO_KOTLIN_SIMPLE_TYPES.get(rawType);
        if (mapped != null) {
            return mapped;
        }
        int lastDot = rawType.lastIndexOf('.');
        String simple = lastDot >= 0 ? rawType.substring(lastDot + 1) : rawType;
        String simpleMapped = JAVA_TO_KOTLIN_SIMPLE_TYPES.get(simple);
        return simpleMapped != null ? simpleMapped : simple;
    }

    private static List<String> splitTopLevelTypeArgs(@NotNull String argsText) {
        List<String> result = new ArrayList<>();
        if (argsText.isEmpty()) {
            return result;
        }
        int depth = 0;
        int start = 0;
        for (int i = 0; i < argsText.length(); i++) {
            char c = argsText.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                result.add(argsText.substring(start, i).trim());
                start = i + 1;
            }
        }
        result.add(argsText.substring(start).trim());
        return result;
    }

    private static boolean shouldSkipImport(@NotNull KtFile ktFile, @NotNull String fqName) {
        if (fqName.contains("<") || fqName.contains("[") || PRIMITIVE_TYPE_NAMES.contains(fqName)) {
            return true;
        }
        if (KOTLIN_DEFAULT_IMPORTED_COLLECTION_FQNS.contains(fqName)) {
            return true;
        }
        int lastDot = fqName.lastIndexOf('.');
        if (lastDot < 0) {
            return true;
        }
        String pkg = fqName.substring(0, lastDot);
        if ("java.lang".equals(pkg) || "kotlin".equals(pkg) || "kotlin.collections".equals(pkg)) {
            return true;
        }
        String filePackage = ktFile.getPackageFqName().asString();
        return Objects.equals(pkg, filePackage);
    }

    private static boolean isAlreadyImported(@NotNull KtFile ktFile, @NotNull String fqName) {
        String pkg = StringUtils.substringBeforeLast(fqName, ".");
        return isImportedOrSamePackage(ktFile, fqName, pkg);
    }

    private static boolean isImportedOrSamePackage(@NotNull KtFile ktFile,
                                                   @NotNull String qualifiedName,
                                                   @NotNull String pkg) {
        if (Objects.equals(pkg, ktFile.getPackageFqName().asString())) {
            return true;
        }
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            FqName imported = directive.getImportedFqName();
            if (imported == null) {
                continue;
            }
            if (!directive.isAllUnder() && qualifiedName.equals(imported.asString())) {
                return true;
            }
            if (directive.isAllUnder() && pkg.equals(imported.asString())) {
                return true;
            }
        }
        return false;
    }
}
