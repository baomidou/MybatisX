package com.baomidou.plugin.idea.mybatisx.generate.util;

import com.baomidou.plugin.idea.mybatisx.generate.dto.DomainInfo;
import com.baomidou.plugin.idea.mybatisx.generate.ui.CodeGenerateUI;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateExceptionHandler;
import lombok.extern.slf4j.Slf4j;

import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.Map;

/**
 * @author : ls9527
 * @date : 2021/7/2
 */
@Slf4j
public class DomainPlaceHolder {

    private static final Configuration SHARED_CFG = createSharedCfg();

    private static Configuration createSharedCfg() {
        Configuration cfg = new Configuration(Configuration.VERSION_2_3_22);
        cfg.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        return cfg;
    }

    public static String replace(String templateText, DomainInfo domainInfo) {
        if (templateText == null || templateText.trim().isEmpty() || domainInfo == null) {
            return templateText;
        }
        if (!containsFreemarkerSyntax(templateText)) {
            return templateText;
        }
        try {
            Template template = new Template("default", new StringReader(templateText), SHARED_CFG, domainInfo.getEncoding());
            Writer writer = new StringWriter();
            template.process(Map.of(CodeGenerateUI.DOMAIN, domainInfo), writer);
            return writer.toString();
        } catch (Exception e) {
            log.error("动态参数替换错误", e);
            return templateText;
        }
    }

    private static boolean containsFreemarkerSyntax(String text) {
        return text.contains("${") || text.contains("#{")
            || text.contains("<#") || text.contains("<@")
            || text.contains("[#") || text.contains("[@");
    }
}
