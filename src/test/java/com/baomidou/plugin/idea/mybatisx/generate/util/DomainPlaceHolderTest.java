package com.baomidou.plugin.idea.mybatisx.generate.util;

import com.baomidou.plugin.idea.mybatisx.generate.dto.DomainInfo;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class DomainPlaceHolderTest {

    @Test
    public void returnsOriginalTextForNullBlankPlainOrMissingDomain() {
        DomainInfo domain = createDomainInfo();
        assertNull(DomainPlaceHolder.replace(null, domain));
        assertEquals("   ", DomainPlaceHolder.replace("   ", domain));
        assertEquals("src/main/java", DomainPlaceHolder.replace("src/main/java", domain));
        assertEquals("${domain.basePackage}", DomainPlaceHolder.replace("${domain.basePackage}", null));
    }

    @Test
    public void replacesPlaceholdersAndFreemarkerExpressions() {
        DomainInfo domain = createDomainInfo();
        assertEquals(
            "com.example.entity",
            DomainPlaceHolder.replace("${domain.basePackage}.${domain.relativePackage}", domain)
        );
        assertEquals(
            "com/example/entity",
            DomainPlaceHolder.replace("${domain.basePackage?replace('.', '/')}/${domain.relativePackage}", domain)
        );
        assertEquals(
            "OK",
            DomainPlaceHolder.replace("<#if domain.fileName == 'User'>OK</#if>", domain)
        );
    }

    @Test
    public void fallsBackToOriginalTextOnInvalidTemplate() {
        DomainInfo domain = createDomainInfo();
        String broken = "${domain.nonExistentProperty}";
        assertEquals(broken, DomainPlaceHolder.replace(broken, domain));
    }

    private static DomainInfo createDomainInfo() {
        DomainInfo info = new DomainInfo();
        info.setModulePath("C:/workspace/demo");
        info.setBasePath("src/main/java");
        info.setBasePackage("com.example");
        info.setRelativePackage("entity");
        info.setEncoding("UTF-8");
        info.setFileName("User");
        return info;
    }
}
