package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingHolder;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingResolverFactory;
import com.intellij.openapi.project.Project;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.util.TypeConversionUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves MyBatis-Plus entity class, table name, persistent columns (including superclasses),
 * and Java property-to-DB-column mappings from a Mapper interface and optional Wrapper entity type.
 */
public final class EntityMetadataResolver {

    private static final Set<String> TABLE_NAME_ANNOTATIONS = Set.of(
        "com.baomidou.mybatisplus.annotation.TableName",
        "com.baomidou.mybatisplus.annotations.TableName",
        "javax.persistence.Table",
        "jakarta.persistence.Table"
    );
    private static final Set<String> TABLE_ID_ANNOTATIONS = Set.of(
        "com.baomidou.mybatisplus.annotation.TableId",
        "com.baomidou.mybatisplus.annotations.TableId"
    );
    private static final Set<String> TABLE_FIELD_ANNOTATIONS = Set.of(
        "com.baomidou.mybatisplus.annotation.TableField",
        "com.baomidou.mybatisplus.annotations.TableField"
    );
    private static final Set<String> JPA_COLUMN_ANNOTATIONS = Set.of(
        "javax.persistence.Column",
        "jakarta.persistence.Column"
    );
    private static final Set<String> JPA_TRANSIENT_ANNOTATIONS = Set.of(
        "javax.persistence.Transient",
        "jakarta.persistence.Transient"
    );

    private static final Set<String> BASE_MAPPER_FQNS = Set.of(
        "com.baomidou.mybatisplus.core.mapper.BaseMapper",
        "com.baomidou.mybatisplus.mapper.BaseMapper",
        "com.baomidou.mybatisplus.core.mapper.Mapper",
        "com.baomidou.mybatisplus.mapper.Mapper"
    );

    private static final Set<String> SERVICE_FQNS = Set.of(
        "com.baomidou.mybatisplus.extension.service.IService",
        "com.baomidou.mybatisplus.extension.service.impl.ServiceImpl",
        "com.baomidou.mybatisplus.service.IService",
        "com.baomidou.mybatisplus.service.impl.ServiceImpl"
    );

    private static final Set<String> CHAIN_WRAPPER_FQNS = Set.of(
        "com.baomidou.mybatisplus.extension.conditions.ChainWrapper",
        "com.baomidou.mybatisplus.extension.conditions.AbstractChainWrapper",
        "com.baomidou.mybatisplus.extension.conditions.query.ChainQuery",
        "com.baomidou.mybatisplus.extension.conditions.update.ChainUpdate",
        "com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper",
        "com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper",
        "com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper",
        "com.baomidou.mybatisplus.extension.conditions.update.UpdateChainWrapper",
        "com.baomidou.mybatisplus.extension.kotlin.KtQueryChainWrapper",
        "com.baomidou.mybatisplus.extension.kotlin.KtUpdateChainWrapper",
        "com.baomidou.mybatisplus.extension.service.additional.query.impl.LambdaQueryChainWrapper",
        "com.baomidou.mybatisplus.extension.service.additional.query.impl.QueryChainWrapper",
        "com.baomidou.mybatisplus.extension.service.additional.update.impl.LambdaUpdateChainWrapper",
        "com.baomidou.mybatisplus.extension.service.additional.update.impl.UpdateChainWrapper",
        "com.baomidou.mybatisplus.extension.service.additional.ChainWrapper"
    );

    public record ResolvedMapperContext(
        @Nullable PsiClass mapperClass,
        @Nullable PsiClass entityClass
    ) {
    }

    public record EntityMetadata(
        @Nullable PsiClass entityClass,
        @NotNull String tableName,
        @NotNull List<String> columns,
        @NotNull Map<String, String> propertyToColumn,
        @Nullable String primaryKeyColumn
    ) {
        public @NotNull String resolveColumnForProperty(@NotNull String propertyName) {
            String mapped = propertyToColumn.get(propertyName);
            if (mapped != null && !mapped.isBlank()) {
                return mapped;
            }
            return camelToUnderline(propertyName);
        }
    }

    private EntityMetadataResolver() {
    }

    public static @NotNull EntityMetadata resolve(@NotNull Project project,
                                                  @Nullable PsiClass mapperClass,
                                                  @Nullable PsiClass explicitEntityClass) {
        PsiClass entityClass = explicitEntityClass;
        if (entityClass == null && mapperClass != null) {
            entityClass = findEntityClassFromMapper(project, mapperClass);
        }
        if (entityClass == null) {
            String fallbackTable = mapperClass != null && mapperClass.getName() != null
                ? inferTableNameFromMapperName(mapperClass.getName())
                : "unknown_table";
            return new EntityMetadata(null, fallbackTable, List.of(), Map.of(), null);
        }

        String tableName = resolveTableName(project, entityClass);
        List<String> columns = new ArrayList<>();
        Map<String, String> propertyToColumn = new LinkedHashMap<>();
        String primaryKeyColumn = null;
        Set<String> seenFieldNames = new HashSet<>();

        List<PsiClass> hierarchy = collectClassHierarchy(entityClass);
        for (PsiClass cls : hierarchy) {
            Map<String, List<PsiAnnotation>> extraPropAnnotations = collectConstructorAndGetterAnnotations(cls);
            for (PsiField field : cls.getFields()) {
                String fieldName = field.getName();
                if (fieldName.isBlank() || !seenFieldNames.add(fieldName)) {
                    continue;
                }
                List<PsiAnnotation> allAnns = mergeFieldAnnotations(field, extraPropAnnotations.get(fieldName));
                if (isNonPersistentField(field, allAnns)) {
                    continue;
                }
                String column = resolveFieldColumnName(field, allAnns);
                columns.add(column);
                propertyToColumn.put(fieldName, column);
                // Handle boolean isXxx fields accessed via isXxx() or getIsXxx()
                if (fieldName.length() > 2 && fieldName.startsWith("is") && Character.isUpperCase(fieldName.charAt(2))) {
                    String stripped = Character.toLowerCase(fieldName.charAt(2)) + fieldName.substring(3);
                    propertyToColumn.putIfAbsent(stripped, column);
                }
                if (primaryKeyColumn == null && isPrimaryKeyField(allAnns)) {
                    primaryKeyColumn = column;
                }
            }
        }
        if (primaryKeyColumn == null && propertyToColumn.containsKey("id")) {
            primaryKeyColumn = propertyToColumn.get("id");
        }
        return new EntityMetadata(
            entityClass,
            tableName,
            List.copyOf(columns),
            Map.copyOf(propertyToColumn),
            primaryKeyColumn
        );
    }

    public static @Nullable PsiClass findEntityClassFromMapper(@NotNull Project project,
                                                               @NotNull PsiClass mapperClass) {
        // 1. Traverse super-interface hierarchy with generic substitution (handles BaseMapperX<DO> -> BaseMapper<DO>)
        PsiClass fromGenerics = findEntityFromSuperGenerics(mapperClass);
        if (fromGenerics != null) {
            return fromGenerics;
        }
        // 2. Fallback to existing EntityMappingResolverFactory (handles MP3/MP2/JPA/ResultMap/Comment)
        try {
            EntityMappingResolverFactory factory = new EntityMappingResolverFactory(project);
            EntityMappingHolder holder = factory.searchEntity(mapperClass);
            if (holder != null && holder.getEntityClass() != null) {
                return holder.getEntityClass();
            }
        } catch (RuntimeException ignored) {
            // Best-effort fallback
        }
        return null;
    }

    private static @Nullable PsiClass findEntityFromSuperGenerics(@NotNull PsiClass mapperClass) {
        Set<PsiClass> visited = new HashSet<>();
        Deque<PsiClassType> queue = new ArrayDeque<>();
        for (PsiClassType superType : mapperClass.getExtendsListTypes()) {
            queue.add(superType);
        }
        PsiClass fallbackGenericArg = null;
        while (!queue.isEmpty()) {
            PsiClassType currentType = queue.poll();
            PsiClassType.ClassResolveResult res = currentType.resolveGenerics();
            PsiClass resolved = res.getElement();
            if (resolved == null || !visited.add(resolved)) {
                continue;
            }
            PsiSubstitutor substitutor = res.getSubstitutor();
            PsiTypeParameter[] typeParams = resolved.getTypeParameters();
            String simpleName = resolved.getName() == null ? "" : resolved.getName();
            String qName = resolved.getQualifiedName() == null ? "" : resolved.getQualifiedName();
            if (typeParams.length == 1) {
                PsiType argType = substitutor.substitute(typeParams[0]);
                PsiClass argClass = extractConcreteClass(argType);
                if (argClass != null) {
                    if (isKnownBaseMapper(simpleName, qName)) {
                        return argClass;
                    }
                    if (fallbackGenericArg == null) {
                        fallbackGenericArg = argClass;
                    }
                }
            }
            for (PsiClassType nextSuper : resolved.getExtendsListTypes()) {
                PsiType substituted = substitutor.substitute(nextSuper);
                if (substituted instanceof PsiClassType nextClassType) {
                    queue.add(nextClassType);
                } else {
                    queue.add(nextSuper);
                }
            }
        }
        return fallbackGenericArg;
    }

    public static boolean isKnownBaseMapper(@NotNull String simpleName, @NotNull String qName) {
        return BASE_MAPPER_FQNS.contains(qName)
            || simpleName.equals("BaseMapper")
            || simpleName.equals("BaseMapperX")
            || simpleName.equals("MPJBaseMapper")
            || simpleName.endsWith("BaseMapper")
            || simpleName.endsWith("BaseMapperX");
    }

    public static boolean isKnownBaseMapperClass(@Nullable PsiClass psiClass) {
        if (psiClass == null) {
            return false;
        }
        String simple = psiClass.getName() == null ? "" : psiClass.getName();
        String qName = psiClass.getQualifiedName() == null ? "" : psiClass.getQualifiedName();
        return isKnownBaseMapper(simple, qName);
    }

    public static boolean isInheritorOfBaseMapper(@Nullable PsiClass psiClass) {
        if (psiClass == null) {
            return false;
        }
        if (isKnownBaseMapperClass(psiClass)) {
            return true;
        }
        Set<PsiClass> visited = new HashSet<>();
        Deque<PsiClass> queue = new ArrayDeque<>();
        queue.add(psiClass);
        while (!queue.isEmpty()) {
            PsiClass cur = queue.poll();
            if (cur == null || !visited.add(cur)) {
                continue;
            }
            if (isKnownBaseMapperClass(cur)) {
                return true;
            }
            for (PsiClass sup : cur.getInterfaces()) {
                queue.add(sup);
            }
            PsiClass superCls = cur.getSuperClass();
            if (superCls != null && !CommonClassNames.JAVA_LANG_OBJECT.equals(superCls.getQualifiedName())) {
                queue.add(superCls);
            }
        }
        return false;
    }

    public static boolean isChainWrapperClass(@Nullable PsiClass psiClass) {
        if (psiClass == null) {
            return false;
        }
        Set<PsiClass> visited = new HashSet<>();
        Deque<PsiClass> queue = new ArrayDeque<>();
        queue.add(psiClass);
        while (!queue.isEmpty()) {
            PsiClass cur = queue.poll();
            if (cur == null || !visited.add(cur)) {
                continue;
            }
            String qName = cur.getQualifiedName() == null ? "" : cur.getQualifiedName();
            String simple = cur.getName() == null ? "" : cur.getName();
            if (CHAIN_WRAPPER_FQNS.contains(qName)
                || simple.endsWith("ChainWrapper")
                || simple.equals("ChainQuery")
                || simple.equals("ChainUpdate")) {
                return true;
            }
            for (PsiClass sup : cur.getInterfaces()) {
                queue.add(sup);
            }
            PsiClass superCls = cur.getSuperClass();
            if (superCls != null && !CommonClassNames.JAVA_LANG_OBJECT.equals(superCls.getQualifiedName())) {
                queue.add(superCls);
            }
        }
        return false;
    }

    public static boolean isChainWrapperType(@Nullable PsiType psiType) {
        if (!(psiType instanceof PsiClassType classType)) {
            return false;
        }
        PsiClass resolved = classType.resolve();
        if (resolved != null) {
            return isChainWrapperClass(resolved);
        }
        String text = classType.getPresentableText();
        return text.contains("ChainWrapper") || text.startsWith("ChainQuery") || text.startsWith("ChainUpdate");
    }

    /**
     * Resolves {@link ResolvedMapperContext} (mapper interface and/or entity class) from a
     * call-site receiver {@link PsiType} (such as a concrete {@code UserMapper}, parameterized
     * {@code BaseMapper<User>}, {@code ServiceImpl<UserMapper, User>}, {@code IService<User>},
     * or {@code LambdaQueryChainWrapper<User>}).
     */
    public static @NotNull ResolvedMapperContext resolveMapperAndEntityFromType(@NotNull Project project,
                                                                                @Nullable PsiType receiverType) {
        if (!(receiverType instanceof PsiClassType rootClassType)) {
            return new ResolvedMapperContext(null, null);
        }
        PsiClassType.ClassResolveResult rootRes = rootClassType.resolveGenerics();
        PsiClass rootCls = rootRes.getElement();
        if (rootCls == null) {
            return new ResolvedMapperContext(null, null);
        }

        // Direct concrete Mapper interface (e.g. BlogSelectMapper)
        if (rootCls.isInterface() && !isKnownBaseMapperClass(rootCls) && !isServiceClassSingle(rootCls) && !isChainWrapperClass(rootCls)) {
            PsiClass entity = findEntityClassFromMapper(project, rootCls);
            if (entity == null) {
                entity = extractFirstConcreteTypeArg(rootRes);
            }
            return new ResolvedMapperContext(rootCls, entity);
        }

        // Traverse super-types carrying generic substitutions (handles parameterized BaseMapper<T>, ServiceImpl<M,T>, ChainWrapper<T>)
        PsiClass foundMapper = rootCls.isInterface() && isKnownBaseMapperClass(rootCls) ? rootCls : null;
        PsiClass foundEntity = null;

        Set<PsiClass> visited = new HashSet<>();
        Deque<PsiClassType> queue = new ArrayDeque<>();
        queue.add(rootClassType);

        while (!queue.isEmpty()) {
            PsiClassType curType = queue.poll();
            PsiClassType.ClassResolveResult res = curType.resolveGenerics();
            PsiClass cls = res.getElement();
            if (cls == null || !visited.add(cls)) {
                continue;
            }
            PsiSubstitutor sub = res.getSubstitutor();
            PsiTypeParameter[] tps = cls.getTypeParameters();
            String simple = cls.getName() == null ? "" : cls.getName();
            String qName = cls.getQualifiedName() == null ? "" : cls.getQualifiedName();

            if (isKnownBaseMapper(simple, qName)) {
                if (foundMapper == null) {
                    foundMapper = cls;
                }
                if (foundEntity == null && tps.length >= 1) {
                    foundEntity = extractConcreteClass(sub.substitute(tps[0]));
                }
            } else if (isServiceImplSingle(simple, qName)) {
                // ServiceImpl<M extends BaseMapper<T>, T>
                if (tps.length >= 2) {
                    PsiClass mCls = extractConcreteClass(sub.substitute(tps[0]));
                    if (mCls != null && mCls.isInterface()) {
                        foundMapper = mCls;
                    }
                    if (foundEntity == null) {
                        foundEntity = extractConcreteClass(sub.substitute(tps[1]));
                    }
                }
            } else if (isServiceClassSingle(cls) || isChainWrapperSingle(simple, qName)) {
                if (foundEntity == null && tps.length >= 1) {
                    foundEntity = extractConcreteClass(sub.substitute(tps[0]));
                }
            }

            if (foundMapper != null && !isKnownBaseMapperClass(foundMapper) && foundEntity != null) {
                break;
            }

            for (PsiClassType supType : cls.getSuperTypes()) {
                PsiType substituted = sub.substitute(supType);
                if (substituted instanceof PsiClassType nextCt) {
                    queue.add(nextCt);
                } else {
                    queue.add(supType);
                }
            }
        }

        if (foundEntity == null && foundMapper != null && !isKnownBaseMapperClass(foundMapper)) {
            foundEntity = findEntityClassFromMapper(project, foundMapper);
        }
        return new ResolvedMapperContext(foundMapper, foundEntity);
    }

    public static @NotNull ResolvedMapperContext resolveMapperAndEntityFromEnclosingClass(@NotNull Project project,
                                                                                          @Nullable PsiClass enclosingClass) {
        if (enclosingClass == null) {
            return new ResolvedMapperContext(null, null);
        }
        PsiClassType classType = JavaPsiFacade.getElementFactory(project).createType(enclosingClass);
        return resolveMapperAndEntityFromType(project, classType);
    }

    private static @Nullable PsiClass extractFirstConcreteTypeArg(@NotNull PsiClassType.ClassResolveResult res) {
        PsiClass cls = res.getElement();
        if (cls == null) {
            return null;
        }
        for (PsiTypeParameter tp : cls.getTypeParameters()) {
            PsiClass arg = extractConcreteClass(res.getSubstitutor().substitute(tp));
            if (arg != null) {
                return arg;
            }
        }
        return null;
    }

    private static boolean isServiceImplSingle(@NotNull String simple, @NotNull String qName) {
        return qName.equals("com.baomidou.mybatisplus.extension.service.impl.ServiceImpl")
            || qName.equals("com.baomidou.mybatisplus.service.impl.ServiceImpl")
            || simple.equals("ServiceImpl")
            || simple.endsWith("ServiceImpl");
    }

    private static boolean isServiceClassSingle(@NotNull PsiClass cls) {
        String qName = cls.getQualifiedName() == null ? "" : cls.getQualifiedName();
        String simple = cls.getName() == null ? "" : cls.getName();
        return SERVICE_FQNS.contains(qName) || simple.equals("IService");
    }

    private static boolean isChainWrapperSingle(@NotNull String simple, @NotNull String qName) {
        return CHAIN_WRAPPER_FQNS.contains(qName)
            || simple.endsWith("ChainWrapper")
            || simple.equals("ChainQuery")
            || simple.equals("ChainUpdate");
    }

    private static @Nullable PsiClass extractConcreteClass(@Nullable PsiType type) {
        if (!(type instanceof PsiClassType classType)) {
            return null;
        }
        PsiClass cls = classType.resolve();
        if (cls == null || cls instanceof PsiTypeParameter) {
            return null;
        }
        if (CommonClassNames.JAVA_LANG_OBJECT.equals(cls.getQualifiedName())) {
            return null;
        }
        return cls;
    }

    public static @NotNull String resolveTableName(@NotNull Project project, @NotNull PsiClass entityClass) {
        for (PsiAnnotation ann : entityClass.getAnnotations()) {
            if (matchesAnnotation(ann, TABLE_NAME_ANNOTATIONS, Set.of("TableName", "Table"))) {
                String value = readStringAttribute(ann, "value");
                if (value == null || value.isBlank()) {
                    value = readStringAttribute(ann, "name");
                }
                if (value != null && !value.isBlank()) {
                    String schema = readStringAttribute(ann, "schema");
                    if (schema != null && !schema.isBlank() && !value.contains(".")) {
                        return schema.trim() + "." + value.trim();
                    }
                    return value.trim();
                }
            }
        }
        try {
            String fromFactory = new EntityMappingResolverFactory(project).findTableName(entityClass);
            if (fromFactory != null && !fromFactory.isBlank()) {
                return fromFactory.trim();
            }
        } catch (RuntimeException ignored) {
            // Fall through to naming convention
        }
        String name = entityClass.getName();
        return name == null || name.isBlank() ? "unknown_table" : camelToUnderline(name);
    }

    public static boolean isNonPersistentField(@NotNull PsiField field) {
        return isNonPersistentField(field, List.of(field.getAnnotations()));
    }

    public static boolean isNonPersistentField(@NotNull PsiField field, @NotNull List<PsiAnnotation> annotations) {
        if (field.hasModifierProperty(PsiModifier.STATIC) || field.hasModifierProperty(PsiModifier.TRANSIENT)) {
            return true;
        }
        if ("serialVersionUID".equals(field.getName()) || "Companion".equals(field.getName())) {
            return true;
        }
        for (PsiAnnotation ann : annotations) {
            if (matchesAnnotation(ann, TABLE_FIELD_ANNOTATIONS, Set.of("TableField"))) {
                Boolean exist = readBooleanAttribute(ann, "exist");
                if (Boolean.FALSE.equals(exist)) {
                    return true;
                }
            }
            if (matchesAnnotation(ann, JPA_TRANSIENT_ANNOTATIONS, Set.of("Transient"))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isPrimaryKeyField(@NotNull PsiField field) {
        return isPrimaryKeyField(List.of(field.getAnnotations()));
    }

    public static boolean isPrimaryKeyField(@NotNull List<PsiAnnotation> annotations) {
        for (PsiAnnotation ann : annotations) {
            if (matchesAnnotation(ann, TABLE_ID_ANNOTATIONS, Set.of("TableId"))
                || matchesAnnotation(ann, Set.of("javax.persistence.Id", "jakarta.persistence.Id"), Set.of("Id"))) {
                return true;
            }
        }
        return false;
    }

    public static @NotNull String resolveFieldColumnName(@NotNull PsiField field) {
        return resolveFieldColumnName(field, List.of(field.getAnnotations()));
    }

    public static @NotNull String resolveFieldColumnName(@NotNull PsiField field,
                                                         @NotNull List<PsiAnnotation> annotations) {
        for (PsiAnnotation ann : annotations) {
            if (matchesAnnotation(ann, TABLE_ID_ANNOTATIONS, Set.of("TableId"))
                || matchesAnnotation(ann, TABLE_FIELD_ANNOTATIONS, Set.of("TableField"))) {
                String value = readStringAttribute(ann, "value");
                if (value != null && !value.isBlank()) {
                    return value.trim();
                }
            }
            if (matchesAnnotation(ann, JPA_COLUMN_ANNOTATIONS, Set.of("Column"))) {
                String name = readStringAttribute(ann, "name");
                if (name != null && !name.isBlank()) {
                    return name.trim();
                }
            }
        }
        return camelToUnderline(field.getName());
    }

    /**
     * Collects annotations placed on primary-constructor parameters or property getters (e.g. Kotlin
     * {@code data class Blog(@TableField("create_time") var createTime: Date?)}) where annotations
     * do not land on the synthetic backing {@link PsiField} unless {@code @field:} was specified.
     */
    public static @NotNull Map<String, List<PsiAnnotation>> collectConstructorAndGetterAnnotations(@NotNull PsiClass cls) {
        Map<String, List<PsiAnnotation>> result = new LinkedHashMap<>();
        for (PsiMethod ctor : cls.getConstructors()) {
            for (PsiParameter param : ctor.getParameterList().getParameters()) {
                String pName = param.getName();
                PsiAnnotation[] anns = param.getAnnotations();
                if (!pName.isBlank() && anns.length > 0) {
                    List<PsiAnnotation> list = result.computeIfAbsent(pName, k -> new ArrayList<>());
                    for (PsiAnnotation ann : anns) {
                        list.add(ann);
                    }
                }
            }
        }
        for (PsiMethod method : cls.getMethods()) {
            if (method.getParameterList().getParametersCount() != 0) {
                continue;
            }
            String mName = method.getName();
            if ((mName.startsWith("get") && mName.length() > 3) || (mName.startsWith("is") && mName.length() > 2)) {
                PsiAnnotation[] anns = method.getAnnotations();
                if (anns.length > 0) {
                    String prop = extractPropertyNameFromAccessor(mName);
                    List<PsiAnnotation> list = result.computeIfAbsent(prop, k -> new ArrayList<>());
                    for (PsiAnnotation ann : anns) {
                        list.add(ann);
                    }
                }
            }
        }
        return result;
    }

    public static @NotNull List<PsiAnnotation> mergeFieldAnnotations(@NotNull PsiField field,
                                                                     @Nullable List<PsiAnnotation> extra) {
        PsiAnnotation[] direct = field.getAnnotations();
        if (extra == null || extra.isEmpty()) {
            return List.of(direct);
        }
        List<PsiAnnotation> merged = new ArrayList<>(direct.length + extra.size());
        for (PsiAnnotation ann : direct) {
            merged.add(ann);
        }
        merged.addAll(extra);
        return merged;
    }

    public static @NotNull List<PsiClass> collectClassHierarchy(@NotNull PsiClass entityClass) {
        List<PsiClass> chain = new ArrayList<>();
        Set<PsiClass> visited = new HashSet<>();
        PsiClass current = entityClass;
        while (current != null && visited.add(current)) {
            if (CommonClassNames.JAVA_LANG_OBJECT.equals(current.getQualifiedName())) {
                break;
            }
            chain.add(current);
            current = current.getSuperClass();
        }
        return chain;
    }

    public static @NotNull String extractPropertyNameFromAccessor(@NotNull String accessorMethodName) {
        if (accessorMethodName.startsWith("get") && accessorMethodName.length() > 3) {
            return decapitalizeProperty(accessorMethodName.substring(3));
        }
        if (accessorMethodName.startsWith("is") && accessorMethodName.length() > 2
            && Character.isUpperCase(accessorMethodName.charAt(2))) {
            return decapitalizeProperty(accessorMethodName.substring(2));
        }
        if (accessorMethodName.startsWith("set") && accessorMethodName.length() > 3) {
            return decapitalizeProperty(accessorMethodName.substring(3));
        }
        return accessorMethodName;
    }

    private static @NotNull String decapitalizeProperty(@NotNull String name) {
        if (name.isEmpty()) {
            return name;
        }
        if (name.length() > 1 && Character.isUpperCase(name.charAt(0)) && Character.isUpperCase(name.charAt(1))) {
            return name;
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    public static @NotNull String camelToUnderline(@NotNull String input) {
        if (input.isBlank()) {
            return input;
        }
        StringBuilder sb = new StringBuilder(input.length() + 4);
        int len = input.length();
        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0) {
                    char prev = input.charAt(i - 1);
                    boolean nextIsLower = (i + 1 < len) && Character.isLowerCase(input.charAt(i + 1));
                    if (prev != '_' && (!Character.isUpperCase(prev) || nextIsLower)) {
                        sb.append('_');
                    }
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static @NotNull String inferTableNameFromMapperName(@NotNull String mapperSimpleName) {
        String base = mapperSimpleName;
        for (String suffix : List.of("Mapper", "Dao", "Repository")) {
            if (base.endsWith(suffix) && base.length() > suffix.length()) {
                base = base.substring(0, base.length() - suffix.length());
                break;
            }
        }
        return camelToUnderline(base);
    }

    public static boolean matchesAnnotation(@NotNull PsiAnnotation ann,
                                            @NotNull Set<String> fqns,
                                            @NotNull Set<String> simpleNames) {
        String qName = ann.getQualifiedName();
        if (qName != null) {
            if (fqns.contains(qName)) {
                return true;
            }
            int dot = qName.lastIndexOf('.');
            String simple = dot >= 0 ? qName.substring(dot + 1) : qName;
            return simpleNames.contains(simple);
        }
        var ref = ann.getNameReferenceElement();
        if (ref == null) {
            return false;
        }
        String text = ref.getText().trim();
        int dot = text.lastIndexOf('.');
        String simple = dot >= 0 ? text.substring(dot + 1) : text;
        return simpleNames.contains(simple);
    }

    public static @Nullable String readStringAttribute(@NotNull PsiAnnotation ann, @NotNull String attrName) {
        PsiAnnotationMemberValue val = ann.findDeclaredAttributeValue(attrName);
        if (val == null) {
            return null;
        }
        if (val instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s) {
            return s;
        }
        try {
            PsiConstantEvaluationHelper helper = JavaPsiFacade.getInstance(ann.getProject()).getConstantEvaluationHelper();
            Object evaluated = helper.computeConstantExpression(val);
            if (evaluated instanceof String s) {
                return s;
            }
        } catch (RuntimeException ignored) {
            // Fallback to text stripping
        }
        String raw = val.getText().trim();
        if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return raw.substring(1, raw.length() - 1);
        }
        return null;
    }

    public static @Nullable Boolean readBooleanAttribute(@NotNull PsiAnnotation ann, @NotNull String attrName) {
        PsiAnnotationMemberValue val = ann.findDeclaredAttributeValue(attrName);
        if (val == null) {
            return null;
        }
        if (val instanceof PsiLiteralExpression lit && lit.getValue() instanceof Boolean b) {
            return b;
        }
        String text = val.getText().trim().toLowerCase(Locale.ROOT);
        if ("true".equals(text)) {
            return Boolean.TRUE;
        }
        if ("false".equals(text)) {
            return Boolean.FALSE;
        }
        return null;
    }

    public static @Nullable PsiType resolveSuperTypeArg(@NotNull PsiClassType type,
                                                        @NotNull String targetSuperFqn) {
        PsiClassType.ClassResolveResult res = type.resolveGenerics();
        PsiClass cls = res.getElement();
        if (cls == null) {
            return null;
        }
        PsiClass target = JavaPsiFacade.getInstance(cls.getProject())
            .findClass(targetSuperFqn, cls.getResolveScope());
        if (target == null || target.getTypeParameters().length == 0) {
            return null;
        }
        if (!cls.isEquivalentTo(target) && !cls.isInheritor(target, true)) {
            return null;
        }
        PsiSubstitutor sub = TypeConversionUtil.getSuperClassSubstitutor(target, cls, res.getSubstitutor());
        return sub.substitute(target.getTypeParameters()[0]);
    }
}
