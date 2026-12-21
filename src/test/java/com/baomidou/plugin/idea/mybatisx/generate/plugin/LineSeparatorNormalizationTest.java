package com.baomidou.plugin.idea.mybatisx.generate.plugin;

import org.junit.Assert;
import org.junit.Test;

public class LineSeparatorNormalizationTest {

    @Test
    public void shouldNormalizeCrlfTemplateOutputToLf() {
        String mixed = "package com.example;\r\n\r\npublic class User {\r\n    private Long id;\r}\n";
        String normalized = IntellijMyBatisGenerator.normalizeLineEndings(mixed, "\n");
        Assert.assertFalse(normalized.contains("\r"));
        Assert.assertEquals("package com.example;\n\npublic class User {\n    private Long id;\n}\n", normalized);
    }

    @Test
    public void shouldNormalizeToCrlfWhenRequested() {
        String lf = "line1\nline2\n";
        String normalized = IntellijMyBatisGenerator.normalizeLineEndings(lf, "\r\n");
        Assert.assertEquals("line1\r\nline2\r\n", normalized);
    }
}
