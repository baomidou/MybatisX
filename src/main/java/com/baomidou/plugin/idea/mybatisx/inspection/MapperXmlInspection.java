package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.openapi.project.DumbService;
import com.intellij.psi.PsiFile;
import com.intellij.util.xml.DomElement;
import com.intellij.util.xml.highlighting.BasicDomElementsInspection;
import com.intellij.util.xml.highlighting.DomElementAnnotationHolder;
import com.intellij.util.xml.highlighting.DomHighlightingHelper;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

/**
 * <p>
 * Mapper XML 检查
 * </p>
 *
 * @author yanglin
 * @since 2018 -07-30
 */
@Slf4j
public class MapperXmlInspection extends BasicDomElementsInspection<Mapper> {

    /**
     * Instantiates a new Mapper xml inspection.
     */
    public MapperXmlInspection() {
        super(Mapper.class);
    }

    @Override
    protected void checkDomElement(@NotNull DomElement element, @NotNull DomElementAnnotationHolder holder, @NotNull DomHighlightingHelper helper) {
        if (element.getXmlElement() != null && DumbService.isDumb(element.getXmlElement().getProject())) {
            return;
        }
        try {
            super.checkDomElement(element, holder, helper);
        } catch (Exception | LinkageError e) {
            log.warn("checkDomElement error: {}", e.getMessage());
        }
    }

    @Override
    public String getStaticDescription() {
        return "Static MapperXmlInspection";
    }

    @Override
    public boolean isAvailableForFile(@NotNull PsiFile file) {
        return DomUtils.isMybatisFile(file);
    }
}
