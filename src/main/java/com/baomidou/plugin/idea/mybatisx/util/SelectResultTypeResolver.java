package com.baomidou.plugin.idea.mybatisx.util;

import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiWildcardType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.ClassUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Infers MyBatis {@code resultType} candidates from a Mapper method's actual return type
 * (including {@code List}/{@code Collection}/{@code Set}/{@code IPage}/{@code Page}/{@code Cursor}/
 * {@code Optional}/arrays, {@code Map} with or without {@code @MapKey}, {@code ResultHandler<T>},
 * inherited generic Mapper methods, and Kotlin covariant types).
 */
public final class SelectResultTypeResolver {

    public static final String MAP_KEY_ANNOTATION = "org.apache.ibatis.annotations.MapKey";
    private static final String RESULT_HANDLER_FQN = "org.apache.ibatis.session.ResultHandler";
    private static final String CURSOR_FQN = "org.apache.ibatis.cursor.Cursor";
    private static final String OPTIONAL_FQN = "java.util.Optional";
    private static final String MP_IPAGE_FQN = "com.baomidou.mybatisplus.core.metadata.IPage";
    private static final String SPRING_SLICE_FQN = "org.springframework.data.domain.Slice";
    private static final String SPRING_PAGE_FQN = "org.springframework.data.domain.Page";
    private static final String KOTLIN_UNIT_FQN = "kotlin.Unit";

    private static final List<String> CONTAINER_FQNS = List.of(
        CommonClassNames.JAVA_UTIL_COLLECTION,
        CURSOR_FQN,
        MP_IPAGE_FQN,
        SPRING_SLICE_FQN,
        SPRING_PAGE_FQN,
        CommonClassNames.JAVA_LANG_ITERABLE
    );

    private static final int MAX_UNWRAP_DEPTH = 4;

    private SelectResultTypeResolver() {
    }

    /**
     * A single inferred {@code resultType} candidate.
     *
     * @param psiClass             resolved target class
     * @param insertQualifiedName  JVM binary class name to write into XML (uses {@code $} for nested classes)
     * @param displayQualifiedName source-level qualified name for display
     * @param sourceReturnTypeText concise return type summary (e.g. {@code List<TagVO>}, {@code @MapKey Map<Long, TagVO>})
     * @param primary              {@code true} for the exact MyBatis row result type; {@code false} for secondary hint
     * @param note                 optional short hint (e.g. {@code "@MapKey"})
     */
    public record InferredResultType(
        @NotNull PsiClass psiClass,
        @NotNull String insertQualifiedName,
        @NotNull String displayQualifiedName,
        @NotNull String sourceReturnTypeText,
        boolean primary,
        @Nullable String note
    ) {
    }

    public record BoundMethods(
        @NotNull PsiClass mapperClass,
        @NotNull List<PsiMethod> methods
    ) {
    }

    /**
     * Resolves the single primary MyBatis {@code resultType} class for a Mapper method.
     */
    @NotNull
    public static Optional<PsiClass> resolvePrimaryResultType(@Nullable PsiMethod method) {
        return resolvePrimaryResultType(method, null);
    }

    /**
     * Resolves the single primary MyBatis {@code resultType} class for a Mapper method in the context
     * of {@code targetMapperClass} (supporting generic type-parameter substitution on inherited methods).
     */
    @NotNull
    public static Optional<PsiClass> resolvePrimaryResultType(@Nullable PsiMethod method,
                                                              @Nullable PsiClass targetMapperClass) {
        for (InferredResultType inferred : inferResultTypes(method, targetMapperClass)) {
            if (inferred.primary()) {
                return Optional.of(inferred.psiClass());
            }
        }
        return Optional.empty();
    }

    /**
     * Infers all {@code resultType} candidates for a Mapper XML {@code <select>} tag.
     */
    @NotNull
    public static List<InferredResultType> inferForSelectTag(@Nullable XmlTag selectTag) {
        BoundMethods bound = findBoundMethodsForSelectTag(selectTag);
        if (bound == null) {
            return List.of();
        }
        return inferFromMethods(bound.methods(), bound.mapperClass());
    }

    /**
     * Infers {@code resultType} candidates for a Mapper XML {@code <resultMap>} tag by finding
     * {@code <select>} tags in the same {@code <mapper>} that reference this resultMap.
     */
    @NotNull
    public static List<InferredResultType> inferForResultMapTag(@Nullable XmlTag resultMapTag) {
        if (resultMapTag == null || DumbService.isDumb(resultMapTag.getProject())) {
            return List.of();
        }
        String resultMapId = trimToNull(resultMapTag.getAttributeValue("id"));
        if (resultMapId == null) {
            return List.of();
        }
        XmlTag mapperTag = findEnclosingMapperTag(resultMapTag);
        if (mapperTag == null) {
            return List.of();
        }
        String namespace = trimToNull(mapperTag.getAttributeValue("namespace"));
        if (namespace == null) {
            return List.of();
        }
        PsiClass mapperClass = findMapperClass(resultMapTag.getProject(), namespace);
        if (mapperClass == null) {
            return List.of();
        }
        String canonicalNs = MapperNamespace.of(namespace).getCanonicalName();
        String qualifiedMapId = canonicalNs.isEmpty() ? resultMapId : canonicalNs + "." + resultMapId;

        List<PsiMethod> matchedMethods = new ArrayList<>();
        for (XmlTag selectTag : mapperTag.findSubTags("select")) {
            String refAttr = trimToNull(selectTag.getAttributeValue("resultMap"));
            if (refAttr == null || !matchesResultMapRef(refAttr, resultMapId, qualifiedMapId)) {
                continue;
            }
            String selectId = trimToNull(selectTag.getAttributeValue("id"));
            if (selectId != null) {
                matchedMethods.addAll(findMethodsOnMapper(mapperClass, selectId));
            }
        }
        return inferFromMethods(matchedMethods, mapperClass);
    }

    /**
     * Resolves the Mapper class and candidate {@link PsiMethod}s bound to a {@code <select>} XML tag.
     */
    @Nullable
    public static BoundMethods findBoundMethodsForSelectTag(@Nullable XmlTag selectTag) {
        if (selectTag == null || DumbService.isDumb(selectTag.getProject())) {
            return null;
        }
        String statementId = trimToNull(selectTag.getAttributeValue("id"));
        if (statementId == null) {
            return null;
        }
        XmlTag mapperTag = findEnclosingMapperTag(selectTag);
        if (mapperTag == null) {
            return null;
        }
        String namespace = trimToNull(mapperTag.getAttributeValue("namespace"));
        if (namespace == null) {
            return null;
        }
        PsiClass mapperClass = findMapperClass(selectTag.getProject(), namespace);
        if (mapperClass == null) {
            return null;
        }
        List<PsiMethod> methods = findMethodsOnMapper(mapperClass, statementId);
        return methods.isEmpty() ? null : new BoundMethods(mapperClass, methods);
    }

    /**
     * Infers ordered, deduplicated {@code resultType} candidates from a Mapper method.
     */
    @NotNull
    public static List<InferredResultType> inferResultTypes(@Nullable PsiMethod method,
                                                            @Nullable PsiClass targetMapperClass) {
        if (method == null || !method.isValid()) {
            return List.of();
        }
        Project project = method.getProject();
        if (DumbService.isDumb(project)) {
            return List.of();
        }
        try {
            PsiType rawReturnType = method.getReturnType();
            if (rawReturnType == null) {
                return List.of();
            }
            PsiSubstitutor classSubstitutor = resolveClassSubstitutor(method, targetMapperClass);
            PsiType returnType = classSubstitutor.substitute(rawReturnType);
            if (returnType == null) {
                return List.of();
            }
            return inferFromTopLevelReturnType(returnType, null, method, classSubstitutor, project, 0);
        } catch (IndexNotReadyException e) {
            return List.of();
        }
    }

    @NotNull
    private static List<InferredResultType> inferFromMethods(@NotNull List<PsiMethod> methods,
                                                             @NotNull PsiClass mapperClass) {
        if (methods.isEmpty()) {
            return List.of();
        }
        Map<String, InferredResultType> dedup = new LinkedHashMap<>();
        for (PsiMethod method : methods) {
            for (InferredResultType candidate : inferResultTypes(method, mapperClass)) {
                InferredResultType existing = dedup.get(candidate.insertQualifiedName());
                if (existing == null || (!existing.primary() && candidate.primary())) {
                    dedup.put(candidate.insertQualifiedName(), candidate);
                }
            }
        }
        return new ArrayList<>(dedup.values());
    }

    @NotNull
    private static List<InferredResultType> inferFromTopLevelReturnType(@NotNull PsiType returnType,
                                                                        @Nullable String topLevelReturnTypeText,
                                                                        @NotNull PsiMethod method,
                                                                        @NotNull PsiSubstitutor classSubstitutor,
                                                                        @NotNull Project project,
                                                                        int depth) {
        if (depth > MAX_UNWRAP_DEPTH) {
            return List.of();
        }
        if (isVoidOrUnitType(returnType)) {
            return inferFromResultHandlerParam(method, classSubstitutor, project);
        }
        String returnTypeText = topLevelReturnTypeText != null ? topLevelReturnTypeText : returnType.getPresentableText();

        if (returnType instanceof PsiPrimitiveType primitiveType) {
            String boxedName = primitiveType.getBoxedTypeName();
            if (boxedName == null) {
                return List.of();
            }
            return JavaUtils.findClazz(project, boxedName)
                .map(c -> List.of(createCandidate(c, returnTypeText, true, null)))
                .orElse(List.of());
        }

        if (returnType instanceof PsiArrayType arrayType) {
            PsiType componentType = arrayType.getComponentType();
            if (PsiTypes.byteType().equals(componentType)) {
                // byte[] is typically a single BLOB column value, not a multi-row Byte result
                return List.of();
            }
            PsiClass elementClass = resolveRowElementClass(componentType, project, depth + 1);
            return elementClass != null
                ? List.of(createCandidate(elementClass, returnTypeText, true, null))
                : List.of();
        }

        if (returnType instanceof PsiWildcardType wildcardType) {
            if (wildcardType.isExtends() && wildcardType.getBound() != null) {
                return inferFromTopLevelReturnType(wildcardType.getBound(), returnTypeText, method, classSubstitutor, project, depth + 1);
            }
            return List.of();
        }

        if (!(returnType instanceof PsiClassType classType)) {
            return List.of();
        }

        PsiClassType.ClassResolveResult resolveResult = classType.resolveGenerics();
        PsiClass resolvedClass = resolveResult.getElement();
        if (resolvedClass == null) {
            return List.of();
        }

        if (resolvedClass instanceof PsiTypeParameter typeParameter) {
            PsiType bound = findNonObjectUpperBound(typeParameter);
            return bound != null
                ? inferFromTopLevelReturnType(bound, returnTypeText, method, classSubstitutor, project, depth + 1)
                : List.of();
        }

        String qName = resolvedClass.getQualifiedName();
        if (KOTLIN_UNIT_FQN.equals(qName) || CommonClassNames.JAVA_LANG_VOID.equals(qName)) {
            return inferFromResultHandlerParam(method, classSubstitutor, project);
        }

        // Optional<T> -> unwrap T
        if (isTypeOrInheritor(resolvedClass, OPTIONAL_FQN, project)) {
            PsiType innerType = extractTypeArgument(classType, OPTIONAL_FQN, 0, project);
            if (innerType == null) {
                return List.of();
            }
            PsiType unwrapped = unwrapExtendsWildcard(innerType);
            if (unwrapped == null) {
                return List.of();
            }
            return inferFromTopLevelReturnType(unwrapped, returnTypeText, method, classSubstitutor, project, depth + 1);
        }

        // List / Set / Collection / Cursor / IPage / Page / Slice / Iterable -> unwrap element type E
        if (isMultiRowContainer(resolvedClass, project)) {
            PsiType elementType = extractMultiRowElementType(classType, resolvedClass, project);
            if (elementType == null) {
                // Raw List / Collection / IPage: never infer java.util.List as resultType
                return List.of();
            }
            PsiType unwrapped = unwrapExtendsWildcard(elementType);
            if (unwrapped == null) {
                // Wildcard List<?> or List<? super T>: row type is unbounded
                return List.of();
            }
            PsiClass rowClass = resolveRowElementClass(unwrapped, project, depth + 1);
            return rowClass != null
                ? List.of(createCandidate(rowClass, returnTypeText, true, null))
                : List.of();
        }

        // Map / HashMap / LinkedHashMap / custom Map
        if (isTypeOrInheritor(resolvedClass, CommonClassNames.JAVA_UTIL_MAP, project)) {
            return inferFromTopLevelMapType(classType, resolvedClass, returnTypeText, method, project, depth);
        }

        // Direct POJO / VO / DTO / Entity / Enum / JDK scalar / non-container generic bean
        return isValidResultClass(resolvedClass)
            ? List.of(createCandidate(resolvedClass, returnTypeText, true, null))
            : List.of();
    }

    @NotNull
    private static List<InferredResultType> inferFromTopLevelMapType(@NotNull PsiClassType mapType,
                                                                     @NotNull PsiClass resolvedMapClass,
                                                                     @NotNull String returnTypeText,
                                                                     @NotNull PsiMethod method,
                                                                     @NotNull Project project,
                                                                     int depth) {
        PsiType valueType = extractTypeArgument(mapType, CommonClassNames.JAVA_UTIL_MAP, 1, project);
        PsiType unwrappedValue = valueType != null ? unwrapExtendsWildcard(valueType) : null;

        if (hasMapKeyAnnotation(method)) {
            // @MapKey("...") Map<K, V> -> MyBatis maps each row to V
            if (unwrappedValue == null) {
                return List.of();
            }
            PsiClass valueClass = resolveRowElementClass(unwrappedValue, project, depth + 1);
            if (valueClass == null) {
                return List.of();
            }
            return List.of(createCandidate(valueClass, "@MapKey " + returnTypeText, true, null));
        }

        // Map<K, V> without @MapKey -> single-row Map; primary resultType is the Map type itself
        List<InferredResultType> candidates = new ArrayList<>(2);
        if (isValidResultClass(resolvedMapClass)) {
            candidates.add(createCandidate(resolvedMapClass, returnTypeText, true, null));
        }

        // If V is a concrete custom bean/VO (e.g. Map<Long, UserVO> before adding @MapKey),
        // also expose V as a secondary completion hint labeled with @MapKey.
        if (unwrappedValue != null) {
            PsiClass valueClass = resolveRowElementClass(unwrappedValue, project, depth + 1);
            if (valueClass != null && isCustomModelClass(valueClass, project)) {
                String mapFqn = resolveInsertQualifiedName(resolvedMapClass);
                String valFqn = resolveInsertQualifiedName(valueClass);
                if (!valFqn.equals(mapFqn)) {
                    candidates.add(createCandidate(valueClass, returnTypeText, false, "@MapKey"));
                }
            }
        }
        return candidates;
    }

    @NotNull
    private static List<InferredResultType> inferFromResultHandlerParam(@NotNull PsiMethod method,
                                                                        @NotNull PsiSubstitutor classSubstitutor,
                                                                        @NotNull Project project) {
        for (PsiParameter param : method.getParameterList().getParameters()) {
            PsiType paramType = classSubstitutor.substitute(param.getType());
            if (!(paramType instanceof PsiClassType classType)) {
                continue;
            }
            PsiClass resolved = classType.resolve();
            if (resolved == null || !isTypeOrInheritor(resolved, RESULT_HANDLER_FQN, project)) {
                continue;
            }
            PsiType handledType = extractTypeArgument(classType, RESULT_HANDLER_FQN, 0, project);
            if (handledType == null) {
                return List.of();
            }
            PsiType unwrapped = unwrapExtendsWildcard(handledType);
            if (unwrapped == null) {
                return List.of();
            }
            PsiClass rowClass = resolveRowElementClass(unwrapped, project, 1);
            if (rowClass != null) {
                return List.of(createCandidate(rowClass, classType.getPresentableText(), true, null));
            }
        }
        return List.of();
    }

    /**
     * Resolves a single-row element type (e.g. the {@code E} in {@code List<E>}, {@code V} in {@code @MapKey Map<K, V>},
     * or {@code T} in {@code T[]}/{@code ResultHandler<T>}).
     * <p>
     * Unlike top-level inference, a {@code Map} inside {@code List<Map<K, V>>} always resolves to the Map class itself
     * (never its value type), and nested multi-row containers such as {@code List<List<T>>} do not resolve to
     * {@code java.util.List}.
     */
    @Nullable
    private static PsiClass resolveRowElementClass(@NotNull PsiType type,
                                                   @NotNull Project project,
                                                   int depth) {
        if (depth > MAX_UNWRAP_DEPTH) {
            return null;
        }
        if (type instanceof PsiWildcardType) {
            PsiType unwrapped = unwrapExtendsWildcard(type);
            return unwrapped != null ? resolveRowElementClass(unwrapped, project, depth + 1) : null;
        }
        if (type instanceof PsiPrimitiveType primitiveType) {
            if (PsiTypes.voidType().equals(primitiveType)) {
                return null;
            }
            String boxed = primitiveType.getBoxedTypeName();
            return boxed != null ? JavaUtils.findClazz(project, boxed).orElse(null) : null;
        }
        if (!(type instanceof PsiClassType classType)) {
            return null;
        }
        PsiClass resolvedClass = classType.resolve();
        if (resolvedClass == null) {
            return null;
        }
        if (resolvedClass instanceof PsiTypeParameter typeParameter) {
            PsiType bound = findNonObjectUpperBound(typeParameter);
            return bound != null ? resolveRowElementClass(bound, project, depth + 1) : null;
        }
        String qName = resolvedClass.getQualifiedName();
        if (qName == null || KOTLIN_UNIT_FQN.equals(qName) || CommonClassNames.JAVA_LANG_VOID.equals(qName)) {
            return null;
        }
        if (isMultiRowContainer(resolvedClass, project) || isTypeOrInheritor(resolvedClass, OPTIONAL_FQN, project)) {
            // Do not infer java.util.List / Optional as a MyBatis per-row resultType
            return null;
        }
        return isValidResultClass(resolvedClass) ? resolvedClass : null;
    }

    private static boolean isVoidOrUnitType(@NotNull PsiType type) {
        if (PsiTypes.voidType().equals(type)) {
            return true;
        }
        if (type instanceof PsiClassType classType) {
            PsiClass resolved = classType.resolve();
            if (resolved != null) {
                String qName = resolved.getQualifiedName();
                return CommonClassNames.JAVA_LANG_VOID.equals(qName) || KOTLIN_UNIT_FQN.equals(qName);
            }
        }
        return false;
    }

    private static boolean isValidResultClass(@NotNull PsiClass psiClass) {
        if (psiClass.isAnnotationType() || psiClass instanceof PsiTypeParameter) {
            return false;
        }
        String qName = resolveInsertQualifiedName(psiClass);
        return !qName.isEmpty() && !KOTLIN_UNIT_FQN.equals(qName) && !CommonClassNames.JAVA_LANG_VOID.equals(qName);
    }

    private static boolean isCustomModelClass(@NotNull PsiClass psiClass, @NotNull Project project) {
        if (psiClass.isInterface() || psiClass.isEnum() || psiClass.isAnnotationType()) {
            return false;
        }
        String qName = psiClass.getQualifiedName();
        if (qName == null
            || qName.startsWith("java.")
            || qName.startsWith("javax.")
            || qName.startsWith("jakarta.")
            || qName.startsWith("kotlin.")) {
            return false;
        }
        return !isMultiRowContainer(psiClass, project)
            && !isTypeOrInheritor(psiClass, CommonClassNames.JAVA_UTIL_MAP, project);
    }

    private static boolean isMultiRowContainer(@NotNull PsiClass resolvedClass, @NotNull Project project) {
        for (String containerFqn : CONTAINER_FQNS) {
            if (isTypeOrInheritor(resolvedClass, containerFqn, project)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static PsiType extractMultiRowElementType(@NotNull PsiClassType classType,
                                                      @NotNull PsiClass resolvedClass,
                                                      @NotNull Project project) {
        for (String containerFqn : CONTAINER_FQNS) {
            if (isTypeOrInheritor(resolvedClass, containerFqn, project)) {
                return extractTypeArgument(classType, containerFqn, 0, project);
            }
        }
        return null;
    }

    @Nullable
    private static PsiType extractTypeArgument(@NotNull PsiClassType classType,
                                               @NotNull String targetBaseFqn,
                                               int paramIndex,
                                               @NotNull Project project) {
        PsiClassType.ClassResolveResult resolveResult = classType.resolveGenerics();
        PsiClass resolvedClass = resolveResult.getElement();
        if (resolvedClass == null) {
            return null;
        }
        if (targetBaseFqn.equals(resolvedClass.getQualifiedName())) {
            if (classType.isRaw()) {
                return null;
            }
            PsiType[] parameters = classType.getParameters();
            if (parameters.length > paramIndex) {
                return parameters[paramIndex];
            }
            return null;
        }
        PsiClass targetBase = JavaPsiFacade.getInstance(project)
            .findClass(targetBaseFqn, GlobalSearchScope.allScope(project));
        if (targetBase == null || targetBase.getTypeParameters().length <= paramIndex) {
            return null;
        }
        if (!resolvedClass.isEquivalentTo(targetBase) && !resolvedClass.isInheritor(targetBase, true)) {
            return null;
        }
        PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(
            targetBase, resolvedClass, resolveResult.getSubstitutor()
        );
        return substitutor.substitute(targetBase.getTypeParameters()[paramIndex]);
    }

    private static boolean isTypeOrInheritor(@NotNull PsiClass candidate,
                                             @NotNull String targetFqn,
                                             @NotNull Project project) {
        if (targetFqn.equals(candidate.getQualifiedName())) {
            return true;
        }
        PsiClass target = JavaPsiFacade.getInstance(project)
            .findClass(targetFqn, GlobalSearchScope.allScope(project));
        return target != null && (candidate.isEquivalentTo(target) || candidate.isInheritor(target, true));
    }

    @Nullable
    private static PsiType unwrapExtendsWildcard(@NotNull PsiType type) {
        if (type instanceof PsiWildcardType wildcardType) {
            if (wildcardType.isExtends()) {
                return wildcardType.getBound();
            }
            // Unbounded `?` or lower-bounded `? super T` cannot determine a concrete resultType
            return null;
        }
        return type;
    }

    @Nullable
    private static PsiType findNonObjectUpperBound(@NotNull PsiTypeParameter typeParameter) {
        for (PsiClassType bound : typeParameter.getExtendsListTypes()) {
            PsiClass resolved = bound.resolve();
            if (resolved != null && !CommonClassNames.JAVA_LANG_OBJECT.equals(resolved.getQualifiedName())) {
                return bound;
            }
        }
        return null;
    }

    public static boolean hasMapKeyAnnotation(@NotNull PsiMethod method) {
        return method.getModifierList().findAnnotation(MAP_KEY_ANNOTATION) != null;
    }

    @NotNull
    private static PsiSubstitutor resolveClassSubstitutor(@NotNull PsiMethod method,
                                                          @Nullable PsiClass targetMapperClass) {
        if (targetMapperClass == null) {
            return PsiSubstitutor.EMPTY;
        }
        PsiClass containingClass = method.getContainingClass();
        if (containingClass == null || targetMapperClass.equals(containingClass)) {
            return PsiSubstitutor.EMPTY;
        }
        if (!targetMapperClass.isInheritor(containingClass, true)) {
            return PsiSubstitutor.EMPTY;
        }
        return TypeConversionUtil.getSuperClassSubstitutor(containingClass, targetMapperClass, PsiSubstitutor.EMPTY);
    }

    @NotNull
    private static InferredResultType createCandidate(@NotNull PsiClass psiClass,
                                                      @NotNull String sourceReturnTypeText,
                                                      boolean primary,
                                                      @Nullable String note) {
        String insertFqn = resolveInsertQualifiedName(psiClass);
        String displayFqn = psiClass.getQualifiedName() != null ? psiClass.getQualifiedName() : insertFqn;
        return new InferredResultType(psiClass, insertFqn, displayFqn, sourceReturnTypeText, primary, note);
    }

    @NotNull
    public static String resolveInsertQualifiedName(@NotNull PsiClass psiClass) {
        String jvmName = ClassUtil.getJVMClassName(psiClass);
        if (jvmName != null && !jvmName.isBlank()) {
            return jvmName;
        }
        String qualifiedName = psiClass.getQualifiedName();
        return qualifiedName != null ? qualifiedName : "";
    }

    @Nullable
    private static XmlTag findEnclosingMapperTag(@NotNull XmlTag startTag) {
        XmlTag cursor = startTag;
        while (cursor != null) {
            if ("mapper".equals(cursor.getName())) {
                return cursor;
            }
            cursor = cursor.getParentTag();
        }
        return null;
    }

    @Nullable
    private static PsiClass findMapperClass(@NotNull Project project, @NotNull String namespace) {
        String canonical = MapperNamespace.of(namespace).getCanonicalName();
        if (canonical.isEmpty()) {
            return null;
        }
        return JavaUtils.findClazz(project, canonical).orElse(null);
    }

    @NotNull
    private static List<PsiMethod> findMethodsOnMapper(@NotNull PsiClass mapperClass, @NotNull String methodName) {
        PsiMethod[] allMethods = mapperClass.findMethodsByName(methodName, true);
        if (allMethods.length == 0) {
            return List.of();
        }
        List<PsiMethod> abstractMethods = new ArrayList<>();
        for (PsiMethod method : allMethods) {
            if (!method.hasModifierProperty(PsiModifier.DEFAULT)
                && !method.hasModifierProperty(PsiModifier.STATIC)
                && !method.hasModifierProperty(PsiModifier.PRIVATE)
                && method.getBody() == null) {
                abstractMethods.add(method);
            }
        }
        if (!abstractMethods.isEmpty()) {
            return abstractMethods;
        }
        return List.of(allMethods);
    }

    private static boolean matchesResultMapRef(@NotNull String refAttr,
                                               @NotNull String resultMapId,
                                               @NotNull String qualifiedMapId) {
        for (String part : refAttr.split(",")) {
            String trimmed = part.trim();
            if (resultMapId.equals(trimmed) || qualifiedMapId.equals(trimmed)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
