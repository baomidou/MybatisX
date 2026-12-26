package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import com.alibaba.druid.sql.parser.SQLParserUtils;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidArtifactLocator.ProjectDruidCandidate;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidArtifactLocator.RemoteVersionCatalog;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineClassLoader.LoadedExternalEngine;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager.SmokeTestOutcome;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl.DruidEngineImpl;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.ColumnOrigin;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.JdbcColumnSignal;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DruidRuntimeSupportTest {

    @Rule
    public TemporaryFolder tempDir = new TemporaryFolder();

    @Test
    public void comparesDruidVersionsCorrectly() {
        assertTrue(DruidVersion.isNewer("1.2.29", "1.2.28"));
        assertTrue(DruidVersion.isNewer("1.2.28", "1.2.9"));
        assertTrue(DruidVersion.isNewer("2.0.0", "1.2.99"));
        assertTrue(DruidVersion.isNewer("1.2.29", "1.2.29-RC1"));
        assertTrue(DruidVersion.isNewer("1.2.29-RC2", "1.2.29-RC1"));
        assertTrue(DruidVersion.isOlder("1.2.20", "1.2.28"));
        assertEquals(0, DruidVersion.compare("1.2.28", "1.2.28"));
        assertFalse(DruidVersion.isNewer("1.2.28", "1.2.28"));
    }

    @Test
    public void validatesVersionSyntaxAndRejectsTraversal() {
        assertTrue(DruidVersion.isValidVersionSyntax("1.2.29"));
        assertTrue(DruidVersion.isValidVersionSyntax("1.2.29-RC1"));
        assertFalse(DruidVersion.isValidVersionSyntax(""));
        assertFalse(DruidVersion.isValidVersionSyntax("../1.2.29"));
        assertFalse(DruidVersion.isValidVersionSyntax("1.2.29/evil"));
        assertFalse(DruidVersion.isValidVersionSyntax("1.2.29\\evil"));
        assertFalse(DruidVersion.isStableRelease("1.2.29-SNAPSHOT"));
        assertFalse(DruidVersion.isStableRelease("1.2.29-RC1"));
        assertTrue(DruidVersion.isStableRelease("1.2.29"));
        assertEquals("1.2.28", DruidVersion.extractVersionFromFileName("druid-1.2.28.jar"));
        assertNull(DruidVersion.extractVersionFromFileName("druid-spring-boot-starter-1.2.28.jar"));
    }

    @Test
    public void parsesMavenMetadataAndFiltersStableVersions() {
        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <metadata>
              <groupId>com.alibaba</groupId>
              <artifactId>druid</artifactId>
              <versioning>
                <latest>1.2.30-RC1</latest>
                <release>1.2.29</release>
                <versions>
                  <version>1.2.9</version>
                  <version>1.2.28</version>
                  <version>1.2.29</version>
                  <version>1.2.30-RC1</version>
                  <version>../invalid</version>
                </versions>
              </versioning>
            </metadata>
            """;

        RemoteVersionCatalog catalog = DruidArtifactLocator.parseMavenMetadata(xml, "https://example.test");
        assertEquals("1.2.29", catalog.releaseVersion());
        assertEquals("1.2.30-RC1", catalog.latestVersion());
        assertEquals(List.of("1.2.29", "1.2.28", "1.2.9"), catalog.stableVersionsDesc());
        assertEquals(List.of("1.2.30-RC1", "1.2.29", "1.2.28", "1.2.9"), catalog.allVersionsDesc());
    }

    @Test
    public void selectsOnlyStrictlyNewerParserJarsFromCandidates() throws IOException {
        Path older = createStubJar("druid-1.2.20.jar", "1.2.20", true);
        Path starter = createStubJar("druid-spring-boot-starter-1.2.35.jar", "1.2.35", false);
        Path newerLow = createStubJar("druid-1.2.29.jar", "1.2.29", true);
        Path newerHigh = createStubJar("druid-1.2.32.jar", "1.2.32", true);

        ProjectDruidCandidate selected = DruidArtifactLocator.selectNewestStrictlyNewer(
            List.of(older, starter, newerLow, newerHigh), "1.2.28"
        );
        assertNotNull(selected);
        assertEquals("1.2.32", selected.version());
        assertEquals(newerHigh.toAbsolutePath().normalize(), selected.jarPath());

        assertNull(DruidArtifactLocator.selectNewestStrictlyNewer(List.of(older, starter), "1.2.28"));
    }

    @Test
    public void rejectsCorruptAndNonParserJarsInSmokeTest() throws IOException {
        Path stubWithoutParser = createStubJar("druid-fake-9.9.9.jar", "9.9.9", false);
        SmokeTestOutcome noParser = DruidEngineManager.smokeTestJar(stubWithoutParser);
        assertFalse(noParser.success());
        assertNotNull(noParser.errorMessage());

        Path corrupt = tempDir.newFile("druid-corrupt.jar").toPath();
        Files.writeString(corrupt, "not a jar archive", StandardCharsets.UTF_8);
        SmokeTestOutcome corruptOutcome = DruidEngineManager.smokeTestJar(corrupt);
        assertFalse(corruptOutcome.success());
        assertNotNull(corruptOutcome.errorMessage());
    }

    @Test
    public void loadsAndVerifiesDruidInIsolatedChildFirstClassLoader() throws Throwable {
        Path druidJar = locateRuntimeDruidJar();
        assertNotNull("Expected test classpath to contain Druid JAR", druidJar);

        LoadedExternalEngine loaded = DruidEngineClassLoader.loadAndVerify(
            druidJar, DruidEngine.class.getClassLoader()
        );
        try {
            DruidEngine isolated = loaded.engine();
            assertNotEquals(
                "Isolated engine must be defined in child classloader",
                DruidEngineImpl.class.getClassLoader(),
                isolated.getClass().getClassLoader()
            );
            Class<?> isolatedParser = Class.forName(
                "com.alibaba.druid.sql.parser.SQLParserUtils", false, loaded.classLoader()
            );
            assertEquals(
                "Druid classes must be loaded child-first by the isolated classloader",
                loaded.classLoader(),
                isolatedParser.getClassLoader()
            );
            assertEquals(DruidVersion.getBundledVersion(), isolated.getDruidVersion());

            // Verify parent-classloader DTO interoperability with zero ClassCastException
            ValidationResult ok = isolated.validateStatementWithSchema(
                "SELECT id, name FROM t_user WHERE id = 1",
                BuiltInDialects.find("mysql"),
                null,
                null
            );
            assertTrue(ok.isValid());

            ValidationResult bad = isolated.validateStatementWithSchema(
                "SELECT FROM WHERE",
                BuiltInDialects.find("mysql"),
                null,
                null
            );
            assertFalse(bad.syntaxErrors().isEmpty());

            List<ColumnOrigin> origins = isolated.resolveColumnOrigins(
                "SELECT u.id FROM t_user u",
                "mysql",
                List.of(new JdbcColumnSignal("id", null, "u", "id"))
            );
            assertEquals(1, origins.size());
            assertEquals("t_user", origins.get(0).tableName());
        } finally {
            loaded.classLoader().close();
        }
    }

    @Test
    public void supportsConfigCopyEqualityAndNullApplicationFallback() {
        DruidRuntimeConfig cfg = new DruidRuntimeConfig();
        assertTrue(cfg.isDefault());
        cfg.setModeOption(DruidRuntimeMode.DOWNLOADED);
        cfg.setDownloadedVersion("1.2.29");
        cfg.setAutoUseNewerProjectDruid(true);
        assertFalse(cfg.isDefault());

        DruidRuntimeConfig copy = cfg.copy();
        assertEquals(cfg, copy);
        assertEquals(cfg.hashCode(), copy.hashCode());

        assertNotNull(DruidEngineManager.getEngine(null));
        assertEquals(DruidEngineManager.EffectiveSource.BUNDLED, DruidEngineManager.getStatus(null).effectiveSource());
    }

    private Path createStubJar(String fileName, String version, boolean includeParserClasses) throws IOException {
        Path jarPath = tempDir.newFile(fileName).toPath();
        try (OutputStream fos = Files.newOutputStream(jarPath); JarOutputStream jos = new JarOutputStream(fos)) {
            jos.putNextEntry(new JarEntry(DruidVersion.MAVEN_POM_PROPS_ENTRY));
            jos.write(("groupId=com.alibaba\nartifactId=druid\nversion=" + version + "\n")
                .getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
            if (includeParserClasses) {
                jos.putNextEntry(new JarEntry(DruidVersion.SQL_PARSER_UTILS_ENTRY));
                jos.write(new byte[]{0x00});
                jos.closeEntry();
                jos.putNextEntry(new JarEntry(DruidVersion.DB_TYPE_ENTRY));
                jos.write(new byte[]{0x00});
                jos.closeEntry();
            }
        }
        return jarPath;
    }

    private static Path locateRuntimeDruidJar() throws Exception {
        // 1. Try ProtectionDomain code source (works on standard URLClassLoader)
        try {
            URL location = SQLParserUtils.class.getProtectionDomain().getCodeSource().getLocation();
            if (location != null && "file".equalsIgnoreCase(location.getProtocol())) {
                Path path = Path.of(location.toURI());
                if (Files.isRegularFile(path) && path.toString().toLowerCase().endsWith(".jar")) {
                    return path;
                }
            }
        } catch (Throwable ignored) {
        }

        // 2. Try jar:file:/...!/ resource URL (works under IntelliJ PathClassLoader)
        URL resource = SQLParserUtils.class.getResource("SQLParserUtils.class");
        if (resource != null && "jar".equalsIgnoreCase(resource.getProtocol())) {
            String raw = resource.toString();
            int bang = raw.indexOf("!/");
            if (bang > 4) {
                Path path = Path.of(URI.create(raw.substring(4, bang)));
                if (Files.isRegularFile(path)) {
                    return path;
                }
            }
        }

        // 3. Fallback: scan java.class.path
        String cp = System.getProperty("java.class.path", "");
        String sep = System.getProperty("path.separator", ";");
        for (String entry : cp.split(java.util.regex.Pattern.quote(sep))) {
            if (entry.toLowerCase().contains("druid") && entry.toLowerCase().endsWith(".jar")) {
                Path p = Path.of(entry);
                if (Files.isRegularFile(p)) {
                    return p;
                }
            }
        }
        return null;
    }
}
