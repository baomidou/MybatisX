package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.codeInsight.navigation.GotoTargetPresentationProvider;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.platform.backend.presentation.TargetPresentation;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.xml.XmlTagImpl;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.xml.util.XmlUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.intellij.openapi.module.Module;

public class GotoMapperXmlSchemaTypePresentationProvider implements GotoTargetPresentationProvider {
    private static String getPresentableTest(XmlTagImpl element) {
        XmlAttribute attr = element.getAttribute("id", XmlUtil.XML_SCHEMA_URI);
        attr = attr == null ? element.getAttribute("id") : attr;
        return (attr == null || attr.getValue() == null ? element.getName() : attr.getValue());
    }

    private static String getContainerText(XmlTagImpl element) {
        final PsiFile file = element.getContainingFile();
        String databaseId = getDatabaseId(element);
        String moduleName = getModuleName(element);
        String location = databaseId.isEmpty()
            ? moduleName
            : moduleName.isEmpty() ? databaseId : moduleName + "#" + databaseId;
        return location + (location.isEmpty() ? "" : ",") + file.getVirtualFile().getName();
    }

    private static String getModuleName(XmlTagImpl element) {
        Module module = ModuleUtilCore.findModuleForPsiElement(element);
        return module == null ? "" : module.getName();
    }

    @NotNull
    private static String getDatabaseId(XmlTagImpl element) {
        final XmlAttribute databaseIdAttr = element.getAttribute("databaseId");
        String databaseId = null;
        if (databaseIdAttr != null) {
            databaseId = databaseIdAttr.getValue();
        }
        return databaseId == null ? "" : databaseId;
    }

    @Override
    public @Nullable TargetPresentation getTargetPresentation(@NotNull PsiElement element, boolean differentNames) {
        if (element instanceof XmlTagImpl xmlTag) {
            if (MapperUtils.isElementWithinMybatisFile(element)) {
                return TargetPresentation
                    .builder(getPresentableTest(xmlTag))
                    .containerText(getContainerText(xmlTag))
                    .presentation();
            }
        }
        return null;
    }
}
