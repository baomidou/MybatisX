package com.baomidou.plugin.idea.mybatisx.util;

import com.baomidou.plugin.idea.mybatisx.dom.model.Configuration;
import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Package;
import com.baomidou.plugin.idea.mybatisx.dom.model.TypeAlias;
import com.baomidou.plugin.idea.mybatisx.dom.model.TypeAliases;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.model.MapperStatementId;
import com.google.common.collect.Collections2;
import com.google.common.collect.Lists;
import com.intellij.ide.fileTemplates.FileTemplate;
import com.intellij.ide.fileTemplates.FileTemplateManager;
import com.intellij.ide.fileTemplates.FileTemplateUtil;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.ui.Messages;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.Processor;
import com.intellij.util.xml.DomElement;
import com.intellij.util.xml.DomUtil;
import com.intellij.util.xml.GenericAttributeValue;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;


/**
 * The type Mapper utils.
 *
 * @author yanglin
 */
public final class MapperUtils {

    /**
     * 项目级 namespace -> Mapper 索引缓存，PSI 或项目结构变化时自动失效
     */
    private static final Key<CachedValue<Map<String, List<Mapper>>>> MAPPER_NAMESPACE_INDEX =
        Key.create("mybatisx.mapperNamespaceIndex");

    private MapperUtils() {
        throw new UnsupportedOperationException();
    }

    /**
     * Find parent id dom element optional.
     *
     * @param element the element
     * @return the optional
     */
    public static Optional<IdDomElement> findParentIdDomElement(@Nullable PsiElement element) {
        DomElement domElement = DomUtil.getDomElement(element);
        if (null == domElement) {
            return Optional.empty();
        }
        if (domElement instanceof IdDomElement) {
            return Optional.of((IdDomElement) domElement);
        }
        return Optional.ofNullable(DomUtil.getParentOfType(domElement, IdDomElement.class, true));
    }

    /**
     * Create mapper from file template psi element.
     *
     * @param fileTemplateName the file template name
     * @param fileName         the file name
     * @param directory        the directory
     * @param pops             the pops
     * @param project          the project
     * @return the psi element
     * @throws Exception the exception
     */
    public static PsiElement createMapperFromFileTemplate(@NotNull String fileTemplateName,
                                                          @NotNull String fileName,
                                                          @NotNull PsiDirectory directory,
                                                          @Nullable Properties pops,
                                                          @NotNull Project project) throws Exception {
        FileTemplate fileTemplate = FileTemplateManager.getInstance(project).getJ2eeTemplate(fileTemplateName);
        PsiFile file = directory.findFile(fileName + "." + fileTemplate.getExtension());
        // ignore file exists
        if (file != null) {
            Messages.showMessageDialog("file " + file.getName() + " already exists", "Generate File", Messages.getWarningIcon());
            return null;
        }
        return FileTemplateUtil.createFromTemplate(fileTemplate, fileName, pops, directory);
    }

    /**
     * Find mapper directories collection.
     *
     * @param project the project
     * @return the collection
     */
    @NotNull
    public static Collection<PsiDirectory> findMapperDirectories(@NotNull Project project) {
        return Collections2.transform(findMappers(project), input -> Objects.requireNonNull(input.getXmlElement()).getContainingFile().getContainingDirectory());
    }

    /**
     * Is element within mybatis file boolean.
     *
     * @param element the element
     * @return the boolean
     */
    public static boolean isElementWithinMybatisFile(@NotNull PsiElement element) {
        PsiFile psiFile = element.getContainingFile();
        return element instanceof XmlElement && DomUtils.isMybatisFile(psiFile);
    }

    /**
     * Find mappers collection.
     *
     * @param project the project
     * @return the collection
     */
    @NotNull
    @NonNls
    public static Collection<Mapper> findMappers(@NotNull Project project) {
        return DomUtils.findDomElements(project, Mapper.class);
    }

    /**
     * Find mappers collection.
     *
     * @param project   the project
     * @param namespace the namespace
     * @return the collection
     */
    @NotNull
    @NonNls
    public static Collection<Mapper> findMappers(@NotNull Project project, @NotNull MapperNamespace namespace) {
        if (namespace.isEmpty()) {
            return Collections.emptyList();
        }
        List<Mapper> mappers = getMapperNamespaceIndex(project).get(namespace.getCanonicalName());
        if (mappers == null) {
            return Collections.emptyList();
        }
        List<Mapper> result = Lists.newArrayListWithCapacity(mappers.size());
        for (Mapper mapper : mappers) {
            if (mapper.isValid()) {
                result.add(mapper);
            }
        }
        return result;
    }

    /**
     * 获取 namespace -> Mapper 索引：全项目 Mapper XML 只扫描一次，后续按 namespace 直接命中。
     * 索引键使用 XML 中 namespace 的原始文本归一化结果，避免逐个解析 PsiClass 引用。
     */
    @NotNull
    private static Map<String, List<Mapper>> getMapperNamespaceIndex(@NotNull Project project) {
        if (DumbService.isDumb(project)) {
            // 索引未就绪时不缓存空结果，避免 dumb 模式结束后仍命中空索引
            return Collections.emptyMap();
        }
        return CachedValuesManager.getManager(project).getCachedValue(project, MAPPER_NAMESPACE_INDEX, () -> {
            Map<String, List<Mapper>> index = new HashMap<>();
            for (Mapper mapper : findMappers(project)) {
                String key = mapper.getNamespace() == null ? "" :
                    MapperNamespace.of(mapper.getNamespace().getStringValue()).getCanonicalName();
                if (!key.isEmpty()) {
                    index.computeIfAbsent(key, k -> new ArrayList<>(1)).add(mapper);
                }
            }
            return CachedValueProvider.Result.create(Collections.unmodifiableMap(index),
                PsiModificationTracker.MODIFICATION_COUNT, ProjectRootManager.getInstance(project));
        }, false);
    }

    @NotNull
    @NonNls
    public static Collection<Mapper> findMappers(@NotNull Project project, @NotNull String namespace) {
        return findMappers(project, MapperNamespace.of(namespace));
    }

    @NotNull
    @NonNls
    public static Collection<XmlElement> findTags(@NotNull Project project, @NotNull PsiMethod method) {
        final PsiClass containingClass = method.getContainingClass();
        if (containingClass == null) {
            return Collections.emptyList();
        }
        List<XmlElement> result = Lists.newArrayList();
        for (Mapper mapper : findMappers(project)) {
            final GenericAttributeValue<PsiClass> namespace = mapper.getNamespace();
            final PsiClass namespaceValue = namespace.getValue();
            if (namespaceValue == null) {
                continue;
            }
            if (namespaceValue.equals(containingClass) ||
                namespaceValue.isInheritor(containingClass, true)) {
                final Optional<IdDomElement> first = mapper.getDaoElements().stream()
                    .filter(item -> method.getName().equals(item.getId().getStringValue()))
                    .findFirst();
                first.ifPresent(item -> result.add(item.getXmlElement()));
            }
        }
        return result;
    }

    public static XmlTag findTag(Project project, PsiMethod psiMethod) {
        final PsiClass containingClass = psiMethod.getContainingClass();
        if (containingClass == null) {
            return null;
        }
        MapperNamespace targetNs = MapperNamespace.fromPsiClass(containingClass);
        for (Mapper mapper : findMappers(project, targetNs)) {
            return findTagByMapper(mapper, psiMethod.getName());
        }
        return null;
    }

    private static XmlTag findTagByMapper(Mapper mapper, String id) {
        for (IdDomElement daoElement : mapper.getDaoElements()) {
            if (id.equals(daoElement.getId().getStringValue())) {
                return daoElement.getXmlTag();
            }
        }
        return null;
    }

    /**
     * Find mappers collection.
     *
     * @param project the project
     * @param clazz   the clazz
     * @return the collection
     */
    @NotNull
    public static Collection<Mapper> findMappers(Project project, PsiClass clazz) {
        if (project == null || clazz == null || StringUtils.isBlank(clazz.getQualifiedName()) || !JavaUtils.isElementWithinInterface(clazz)) {
            return Collections.emptyList();
        }
        return findMappers(project, MapperNamespace.fromPsiClass(clazz));
    }

    /**
     * Find mappers collection.
     *
     * @param project the project
     * @param method  the method
     * @return the collection
     */
    @NotNull
    public static Collection<Mapper> findMappers(@NotNull Project project, @NotNull PsiMethod method) {
        PsiClass clazz = method.getContainingClass();
        return null == clazz ? Collections.emptyList() : findMappers(project, clazz);
    }

    /**
     * Find first mapper optional.
     *
     * @param project   the project
     * @param namespace the namespace
     * @return the optional
     */
    @NonNls
    public static Optional<Mapper> findFirstMapper(@NotNull Project project, @NotNull String namespace) {
        Collection<Mapper> mappers = findMappers(project, namespace);
        return CollectionUtils.isEmpty(mappers) ? Optional.empty() : Optional.of(mappers.iterator().next());
    }

    /**
     * Find first mapper optional.
     *
     * @param project the project
     * @param clazz   the clazz
     * @return the optional
     */
    @NonNls
    public static Optional<Mapper> findFirstMapper(@NotNull Project project, @NotNull PsiClass clazz) {
        String qualifiedName = clazz.getQualifiedName();
        return null != qualifiedName ? findFirstMapper(project, qualifiedName) : Optional.empty();
    }

    /**
     * Find first mapper optional.
     *
     * @param project the project
     * @param method  the method
     * @return the optional
     */
    @NonNls
    public static Optional<Mapper> findFirstMapper(@NotNull Project project, @NotNull PsiMethod method) {
        PsiClass containingClass = method.getContainingClass();
        return null != containingClass ? findFirstMapper(project, containingClass) : Optional.empty();
    }

    /**
     * Gets mapper.
     *
     * @param element the element
     * @return the mapper
     */
    @NotNull
    @NonNls
    public static Mapper getMapper(@NotNull DomElement element) {
        Optional<Mapper> optional = Optional.ofNullable(DomUtil.getParentOfType(element, Mapper.class, true));
        if (optional.isPresent()) {
            return optional.get();
        } else {
            throw new IllegalArgumentException("Unknown element");
        }
    }

    /**
     * Gets namespace.
     *
     * @param mapper the mapper
     * @return the namespace
     */
    @NotNull
    @NonNls
    public static MapperNamespace getNamespace(@NotNull Mapper mapper) {
        return MapperNamespace.fromMapper(mapper);
    }

    /**
     * Gets namespace.
     *
     * @param element the element
     * @return the namespace
     */
    @NotNull
    @NonNls
    public static MapperNamespace getNamespace(@NotNull DomElement element) {
        return getNamespace(getMapper(element));
    }

    /**
     * Is mapper with same namespace boolean.
     *
     * @param mapper the mapper
     * @param target the target
     * @return the boolean
     */
    @NonNls
    public static boolean isMapperWithSameNamespace(@Nullable Mapper mapper, @Nullable Mapper target) {
        return null != mapper && null != target && getNamespace(mapper).equals(getNamespace(target));
    }

    public static boolean isElementOfMapper(@NotNull Mapper mapper, @NotNull PsiClass clazz) {
        return getNamespace(mapper).matches(clazz);
    }

    public static boolean isNamespaceMatches(@Nullable String namespace, @Nullable PsiClass clazz) {
        return MapperNamespace.of(namespace).matches(clazz);
    }

    public static boolean isNamespaceMatches(@Nullable String ns1, @Nullable String ns2) {
        if (ns1 == null || ns2 == null) {
            return false;
        }
        return MapperNamespace.of(ns1).equals(MapperNamespace.of(ns2));
    }

    /**
     * Gets id.
     *
     * @param <T>        the type parameter
     * @param domElement the dom element
     * @return the id
     */
    @Nullable
    @NonNls
    public static <T extends IdDomElement> String getId(@NotNull T domElement) {
        return domElement.getId().getRawText();
    }

    /**
     * Gets id signature.
     *
     * @param <T>        the type parameter
     * @param domElement the dom element
     * @return the id signature
     */
    @NotNull
    @NonNls
    public static <T extends IdDomElement> MapperStatementId getIdSignature(@NotNull T domElement) {
        return MapperStatementId.ofDomElement(domElement);
    }

    /**
     * Gets id signature.
     *
     * @param <T>        the type parameter
     * @param domElement the dom element
     * @param mapper     the mapper
     * @return the id signature
     */
    @NotNull
    @NonNls
    public static <T extends IdDomElement> String getIdSignature(@NotNull T domElement, @NotNull Mapper mapper) {
        Mapper contextMapper = getMapper(domElement);
        String id = getId(domElement);
        if (id == null) {
            id = "";
        }
        String idsignature = getIdSignature(domElement).getCanonicalId();
        return isMapperWithSameNamespace(contextMapper, mapper) ? id : idsignature;
    }

    /**
     * Process configured type aliases.
     *
     * @param project   the project
     * @param processor the processor
     */
    public static void processConfiguredTypeAliases(@NotNull Project project, @NotNull Processor<TypeAlias> processor) {
        for (Configuration conf : getMybatisConfigurations(project)) {
            for (TypeAliases tas : conf.getTypeAliases()) {
                for (TypeAlias ta : tas.getTypeAlias()) {
                    String stringValue = ta.getAlias().getStringValue();
                    if (null != stringValue && !processor.process(ta)) {
                        return;
                    }
                }
            }
        }
    }

    private static Collection<Configuration> getMybatisConfigurations(Project project) {
        return DomUtils.findDomElements(project, Configuration.class);
    }

    /**
     * Process configured package.
     *
     * @param project   the project
     * @param processor the processor
     */
    public static void processConfiguredPackage(@NotNull Project project,
                                                @NotNull Processor<Package> processor) {
        for (Configuration conf : getMybatisConfigurations(project)) {
            for (TypeAliases tas : conf.getTypeAliases()) {
                for (Package pkg : tas.getPackages()) {
                    if (!processor.process(pkg)) {
                        return;
                    }
                }
            }
        }
    }


}
