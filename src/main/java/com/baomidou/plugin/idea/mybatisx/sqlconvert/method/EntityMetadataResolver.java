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
import com.intellij.psi.PsiModifier;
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
            for (PsiField field : cls.getFields()) {
                String fieldName = field.getName();
                if (fieldName.isBlank() || !seenFieldNames.add(fieldName)) {
                    continue;
                }
                if (isNonPersistentField(field)) {
                    continue;
                }
                String column = resolveFieldColumnName(field);
                columns.add(column);
                propertyToColumn.put(fieldName, column);
                // Handle boolean isXxx fields accessed via isXxx() or getIsXxx()
                if (fieldName.length() > 2 && fieldName.startsWith("is") && Character.isUpperCase(fieldName.charAt(2))) {
                    String stripped = Character.toLowerCase(fieldName.charAt(2)) + fieldName.substring(3);
                    propertyToColumn.putIfAbsent(stripped, column);
                }
                if (primaryKeyColumn == null && isPrimaryKeyField(field)) {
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

    private static boolean isKnownBaseMapper(@NotNull String simpleName, @NotNull String qName) {
        return qName.equals("com.baomidou.mybatisplus.core.mapper.BaseMapper")
            || qName.equals("com.baomidou.mybatisplus.mapper.BaseMapper")
            || simpleName.equals("BaseMapper")
            || simpleName.equals("BaseMapperX")
            || simpleName.equals("MPJBaseMapper")
            || simpleName.endsWith("BaseMapper")
            || simpleName.endsWith("BaseMapperX");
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
        if (field.hasModifierProperty(PsiModifier.STATIC) || field.hasModifierProperty(PsiModifier.TRANSIENT)) {
            return true;
        }
        if ("serialVersionUID".equals(field.getName())) {
            return true;
        }
        for (PsiAnnotation ann : field.getAnnotations()) {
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
        for (PsiAnnotation ann : field.getAnnotations()) {
            if (matchesAnnotation(ann, TABLE_ID_ANNOTATIONS, Set.of("TableId"))
                || matchesAnnotation(ann, Set.of("javax.persistence.Id", "jakarta.persistence.Id"), Set.of("Id"))) {
                return true;
            }
        }
        return false;
    }

    public static @NotNull String resolveFieldColumnName(@NotNull PsiField field) {
        for (PsiAnnotation ann : field.getAnnotations()) {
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
