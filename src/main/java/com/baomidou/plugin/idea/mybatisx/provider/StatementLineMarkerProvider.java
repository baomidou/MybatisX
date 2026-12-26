package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.dom.model.Delete;
import com.baomidou.plugin.idea.mybatisx.dom.model.Insert;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Select;
import com.baomidou.plugin.idea.mybatisx.dom.model.Update;
import com.baomidou.plugin.idea.mybatisx.index.MapperQuickLinkCache;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.google.common.collect.ImmutableSet;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.NotNullLazyValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlToken;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mapper XML 到 Java/Kotlin Mapper 接口与方法的跳转图标提供器。
 * <p>
 * 性能设计：
 * <ul>
 *     <li>先按 {@link XmlTokenType#XML_NAME} 枚举指针过滤，零字符串分配淘汰 85%+ 非标签名 token；</li>
 *     <li>直接读取 XML 属性，完全绕开 {@code DomUtil.getDomElement} 与 {@code NamespaceConverter} 重复查类；</li>
 *     <li>按 {@link XmlFile} 缓存 {@code namespace -> PsiClass[]} 及方法索引，整份 XML 无论多少语句只查 1 次类；</li>
 *     <li>运行在 Fast Pass ({@link #getLineMarkerInfo}) 并实现 {@link DumbAware}，建索引期也可秒出小鸟。</li>
 * </ul>
 *
 * @author yanglin
 */
public class StatementLineMarkerProvider extends SimpleLineMarkerProvider<XmlToken, PsiElement> implements DumbAware {

    private static final String MAPPER_CLASS = Mapper.class.getSimpleName().toLowerCase();
    private static final ImmutableSet<String> TARGET_TYPES = ImmutableSet.of(
        Select.class.getSimpleName().toLowerCase(),
        Insert.class.getSimpleName().toLowerCase(),
        Update.class.getSimpleName().toLowerCase(),
        Delete.class.getSimpleName().toLowerCase()
    );

    private static final Key<CachedValue<XmlFileTargetCache>> XML_TARGET_CACHE_KEY =
        Key.create("mybatisx.xmlFileTargetCache");

    @Override
    @Nullable
    public LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        if (!isTheElement(element)) {
            return null;
        }
        XmlToken token = (XmlToken) element;
        Project project = token.getProject();
        PsiFile containingFile = token.getContainingFile();
        if (!(containingFile instanceof XmlFile xmlFile)) {
            return null;
        }
        XmlTag tag = (XmlTag) token.getParent();
        if (DumbService.isDumb(project)) {
            return createDumbModeMarker(token, xmlFile, tag);
        }

        XmlFileTargetCache cache = getOrComputeFileTargetCache(xmlFile);
        if (cache == null || cache.targetClasses.length == 0) {
            return null;
        }

        if (MAPPER_CLASS.equals(tag.getName())) {
            String tooltip = getTooltip(cache.targetClasses[0], token);
            SmartPsiElementPointer<XmlFile> filePointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(xmlFile);
            NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets = NotNullLazyValue.<Collection<? extends PsiElement>>lazy(() -> {
                XmlFile file = filePointer.getElement();
                if (file == null || !file.isValid()) {
                    return Collections.emptyList();
                }
                XmlFileTargetCache current = getOrComputeFileTargetCache(file);
                if (current == null || current.targetClasses.length == 0) {
                    return Collections.emptyList();
                }
                return Arrays.asList(current.targetClasses);
            });
            return buildLazyMarker(token, tooltip, lazyTargets);
        }

        String id = tag.getAttributeValue("id");
        if (StringUtils.isBlank(id)) {
            return null;
        }
        String trimmedId = id.trim();
        PsiMethod[] methods = cache.findMethods(trimmedId);
        if (methods.length == 0) {
            return null;
        }
        String tooltip = getTooltip(methods[0], token);
        SmartPsiElementPointer<XmlFile> filePointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(xmlFile);
        NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets = NotNullLazyValue.<Collection<? extends PsiElement>>lazy(() -> {
            XmlFile file = filePointer.getElement();
            if (file == null || !file.isValid()) {
                return Collections.emptyList();
            }
            XmlFileTargetCache current = getOrComputeFileTargetCache(file);
            if (current == null) {
                return Collections.emptyList();
            }
            PsiMethod[] resolved = current.findMethods(trimmedId);
            if (resolved.length == 0) {
                return Collections.emptyList();
            }
            return Arrays.asList(resolved);
        });
        return buildLazyMarker(token, tooltip, lazyTargets);
    }

    @NotNull
    private LineMarkerInfo<?> buildLazyMarker(@NotNull XmlToken token,
                                              @NotNull String tooltip,
                                              @NotNull NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets) {
        NavigationGutterIconBuilder<PsiElement> builder =
            NavigationGutterIconBuilder.create(getIcon(), DEFAULT_PSI_CONVERTOR, PSI_GOTO_RELATED_ITEM_PROVIDER);
        builder.setTooltipText(tooltip);
        builder.setTooltipTitle(tooltip);
        builder.setTargets(lazyTargets);
        return builder.createLineMarkerInfo(token);
    }

    @Nullable
    private LineMarkerInfo<?> createDumbModeMarker(@NotNull XmlToken token,
                                                   @NotNull XmlFile xmlFile,
                                                   @NotNull XmlTag tag) {
        XmlTag rootTag = xmlFile.getRootTag();
        if (rootTag == null) {
            return null;
        }
        String namespace = rootTag.getAttributeValue("namespace");
        String canonicalNs = MapperNamespace.of(namespace).getCanonicalName();
        if (canonicalNs.isEmpty()) {
            return null;
        }
        if (MAPPER_CLASS.equals(tag.getName())) {
            return DumbModeMapperMarkerHelper.createXmlMapperMarker(token, canonicalNs);
        }
        String id = tag.getAttributeValue("id");
        if (StringUtils.isBlank(id)) {
            return null;
        }
        return DumbModeMapperMarkerHelper.createXmlStatementMarker(token, canonicalNs, id.trim());
    }

    @Override
    public boolean isTheElement(@NotNull PsiElement element) {
        if (!(element instanceof XmlToken token) || !isTargetType(token)) {
            return false;
        }
        PsiFile containingFile = token.getContainingFile();
        return containingFile instanceof XmlFile
            && DomUtils.isMybatisFile(containingFile)
            && !InjectedLanguageManager.getInstance(token.getProject()).isInjectedFragment(containingFile);
    }

    @Override
    public Optional<? extends PsiElement[]> apply(@NotNull XmlToken from) {
        Project project = from.getProject();
        if (DumbService.isDumb(project)) {
            return Optional.empty();
        }
        PsiFile containingFile = from.getContainingFile();
        if (!(containingFile instanceof XmlFile xmlFile) || !(from.getParent() instanceof XmlTag xmlTag)) {
            return Optional.empty();
        }
        XmlFileTargetCache cache = getOrComputeFileTargetCache(xmlFile);
        if (cache == null || cache.targetClasses.length == 0) {
            return Optional.empty();
        }
        if (MAPPER_CLASS.equals(xmlTag.getName())) {
            return Optional.of(cache.targetClasses);
        }
        String id = xmlTag.getAttributeValue("id");
        if (StringUtils.isBlank(id)) {
            return Optional.empty();
        }
        PsiMethod[] methods = cache.findMethods(id.trim());
        return methods.length == 0 ? Optional.empty() : Optional.of(methods);
    }

    private boolean isTargetType(@NotNull XmlToken token) {
        // 先做枚举指针比较，零内存分配快速淘汰 85%+ 非标签名 token
        if (token.getTokenType() != XmlTokenType.XML_NAME) {
            return false;
        }
        // 只匹配开始标签名（前驱必须为 '<'，自动排除闭合标签 '</...>' 与属性名）
        PsiElement prevSibling = token.getPrevSibling();
        if (!(prevSibling instanceof XmlToken prevToken) || prevToken.getTokenType() != XmlTokenType.XML_START_TAG_START) {
            return false;
        }
        if (!(token.getParent() instanceof XmlTag tag)) {
            return false;
        }
        String name = token.getText();
        if (MAPPER_CLASS.equals(name)) {
            return tag.getParentTag() == null;
        }
        if (TARGET_TYPES.contains(name)) {
            XmlTag parentTag = tag.getParentTag();
            return parentTag != null && MAPPER_CLASS.equals(parentTag.getName());
        }
        return false;
    }

    @Nullable
    private static XmlFileTargetCache getOrComputeFileTargetCache(@NotNull XmlFile xmlFile) {
        Project project = xmlFile.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }
        return CachedValuesManager.getManager(project).getCachedValue(xmlFile, XML_TARGET_CACHE_KEY, () -> {
            Project currentProject = xmlFile.getProject();
            XmlTag rootTag = xmlFile.getRootTag();
            String rawNs = rootTag != null ? rootTag.getAttributeValue("namespace") : null;
            String canonicalNs = MapperNamespace.of(rawNs).getCanonicalName();
            PsiClass[] classes = PsiClass.EMPTY_ARRAY;
            if (!canonicalNs.isEmpty()) {
                classes = JavaUtils.findClasses(currentProject, canonicalNs).orElse(PsiClass.EMPTY_ARRAY);
                if (classes.length > 0) {
                    MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(currentProject);
                    if (quickCache != null) {
                        quickCache.recordXmlFile(canonicalNs, xmlFile.getVirtualFile());
                        quickCache.recordSourceClasses(canonicalNs, classes);
                    }
                }
            }
            return CachedValueProvider.Result.create(
                new XmlFileTargetCache(classes),
                xmlFile,
                JavaService.jvmCodeModificationTracker(currentProject),
                ProjectRootManager.getInstance(currentProject)
            );
        }, false);
    }

    private static final class XmlFileTargetCache {
        @NotNull
        final PsiClass[] targetClasses;
        private final ConcurrentHashMap<String, PsiMethod[]> methodsByName = new ConcurrentHashMap<>();

        XmlFileTargetCache(@NotNull PsiClass[] targetClasses) {
            this.targetClasses = targetClasses;
        }

        @NotNull
        PsiMethod[] findMethods(@NotNull String methodName) {
            if (targetClasses.length == 0 || methodName.isEmpty()) {
                return PsiMethod.EMPTY_ARRAY;
            }
            return methodsByName.computeIfAbsent(methodName, name -> {
                if (targetClasses.length == 1) {
                    PsiClass single = targetClasses[0];
                    return single.isValid() ? single.findMethodsByName(name, true) : PsiMethod.EMPTY_ARRAY;
                }
                List<PsiMethod> collected = new ArrayList<>(2);
                for (PsiClass psiClass : targetClasses) {
                    if (psiClass.isValid()) {
                        Collections.addAll(collected, psiClass.findMethodsByName(name, true));
                    }
                }
                return collected.isEmpty() ? PsiMethod.EMPTY_ARRAY : collected.toArray(PsiMethod.EMPTY_ARRAY);
            });
        }
    }

    @Override
    public @Nullable("null means disabled")
    String getName() {
        return "statement line marker";
    }

    @NotNull
    @Override
    public Icon getIcon() {
        return Icons.STATEMENT_LINE_MARKER_ICON;
    }

    @Override
    @NotNull
    public String getTooltip(PsiElement element, @NotNull PsiElement target) {
        String text = null;
        if (element instanceof PsiMethod psiMethod) {
            PsiClass containingClass = psiMethod.getContainingClass();
            if (containingClass != null) {
                text = containingClass.getName() + "#" + psiMethod.getName();
            }
        }
        if (text == null && element instanceof PsiClass psiClass) {
            text = psiClass.getQualifiedName();
        }
        if (text == null) {
            PsiFile file = target.getContainingFile();
            text = file != null ? file.getName() : target.getText();
        }
        return "Data access object found - " + text;
    }

}
