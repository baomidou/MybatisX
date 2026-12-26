package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Discovers, validates, lists, downloads, and cleans up Alibaba Druid JAR artifacts without
 * bundling extra versions inside the plugin archive.
 * <p>
 * Reuses the Maven mirror setting from {@link MybatisXDataSourceState#getCustomDriverDownloadRepoUrl()}
 * before falling back to Aliyun Maven and Maven Central.
 */
public final class DruidArtifactLocator {

    private static final Logger LOG = Logger.getInstance(DruidArtifactLocator.class);

    public static final String GROUP_PATH = "com/alibaba/druid";
    public static final String ARTIFACT_ID = "druid";
    private static final String ALIYUN_MAVEN = "https://maven.aliyun.com/repository/public";
    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2";

    private static final Pattern VERSION_TAG_PATTERN = Pattern.compile("<version>\\s*([^<\\s]+)\\s*</version>");
    private static final Pattern RELEASE_TAG_PATTERN = Pattern.compile("<release>\\s*([^<\\s]+)\\s*</release>");
    private static final Pattern LATEST_TAG_PATTERN = Pattern.compile("<latest>\\s*([^<\\s]+)\\s*</latest>");

    private static final int MAX_METADATA_BYTES = 2 * 1024 * 1024;

    private DruidArtifactLocator() {
    }

    public record DownloadedDruidJar(@NotNull String version, @NotNull Path jarPath, long sizeBytes) {
    }

    public record RemoteVersionCatalog(
        @Nullable String releaseVersion,
        @Nullable String latestVersion,
        @NotNull List<String> stableVersionsDesc,
        @NotNull List<String> allVersionsDesc,
        @NotNull String sourceRepo
    ) {
    }

    public record ProjectDruidCandidate(@NotNull Path jarPath, @NotNull String version) {
    }

    public static @NotNull Path getCacheRootDir() {
        return DataGripExtractorPaths.getIdeConfigDir()
            .resolve("extensions")
            .resolve("mybatisx")
            .resolve("druid");
    }

    /**
     * Resolves the cached JAR path for a downloaded Druid version with path-traversal protection.
     */
    public static @Nullable Path resolveDownloadedJarPath(@Nullable String version) {
        if (!DruidVersion.isValidVersionSyntax(version)) {
            return null;
        }
        String clean = version.trim();
        Path root = getCacheRootDir().toAbsolutePath().normalize();
        Path candidate = root.resolve(ARTIFACT_ID + "-" + clean + ".jar").normalize();
        if (!candidate.startsWith(root)) {
            return null;
        }
        return candidate;
    }

    /**
     * Lists all valid Druid JAR files currently stored in the plugin cache directory, newest first.
     */
    public static @NotNull List<DownloadedDruidJar> listDownloadedJars() {
        Path root = getCacheRootDir();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<DownloadedDruidJar> result = new ArrayList<>();
        try (Stream<Path> stream = Files.list(root)) {
            stream
                .filter(Files::isRegularFile)
                .filter(p -> {
                    String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    return name.startsWith("druid-") && name.endsWith(".jar");
                })
                .forEach(p -> {
                    String version = DruidVersion.readVersionFromJar(p);
                    if (version == null || version.isBlank()) {
                        version = DruidVersion.extractVersionFromFileName(p.getFileName().toString());
                    }
                    if (version == null || version.isBlank()) {
                        return;
                    }
                    long size = 0L;
                    try {
                        size = Files.size(p);
                    } catch (IOException ignored) {
                    }
                    result.add(new DownloadedDruidJar(version, p.toAbsolutePath().normalize(), size));
                });
        } catch (IOException ex) {
            LOG.info("Failed to list downloaded Druid JARs in " + root + ": " + ex.getMessage());
        }
        result.sort((a, b) -> DruidVersion.compare(b.version(), a.version()));
        return result;
    }

    /**
     * Fetches {@code com/alibaba/druid/maven-metadata.xml} from configured Maven repositories.
     * Invoked ONLY on explicit user action (never automatically on IDE startup).
     */
    public static @NotNull RemoteVersionCatalog fetchAvailableVersions() throws IOException {
        List<String> repos = buildRepositoryUrls();
        IOException lastEx = null;
        for (String repo : repos) {
            String metadataUrl = repo + "/" + GROUP_PATH + "/maven-metadata.xml";
            try {
                String xml = downloadSmallText(metadataUrl, MAX_METADATA_BYTES);
                RemoteVersionCatalog catalog = parseMavenMetadata(xml, repo);
                if (!catalog.allVersionsDesc().isEmpty()) {
                    return catalog;
                }
            } catch (IOException ex) {
                lastEx = ex;
                LOG.info("Druid maven-metadata fetch failed for " + metadataUrl + ": " + ex.getMessage());
            }
        }
        throw lastEx != null ? lastEx : new IOException("No Druid versions found in Maven repositories");
    }

    /**
     * Pure Java parser for {@code maven-metadata.xml}, exposed for unit testing.
     * Uses safe regex extraction without invoking an XML parser (immune to XXE).
     */
    public static @NotNull RemoteVersionCatalog parseMavenMetadata(@NotNull String xml, @NotNull String sourceRepo) {
        String release = firstGroup(RELEASE_TAG_PATTERN, xml);
        String latest = firstGroup(LATEST_TAG_PATTERN, xml);
        Set<String> unique = new LinkedHashSet<>();
        Matcher matcher = VERSION_TAG_PATTERN.matcher(xml);
        while (matcher.find()) {
            String v = matcher.group(1);
            if (DruidVersion.isValidVersionSyntax(v)) {
                unique.add(v.trim());
            }
        }
        List<String> allDesc = new ArrayList<>(unique);
        allDesc.sort((a, b) -> DruidVersion.compare(b, a));
        List<String> stableDesc = new ArrayList<>();
        for (String v : allDesc) {
            if (DruidVersion.isStableRelease(v)) {
                stableDesc.add(v);
            }
        }
        return new RemoteVersionCatalog(release, latest, stableDesc, allDesc, sourceRepo);
    }

    /**
     * Downloads {@code com.alibaba:druid:<version>} into the plugin cache directory, verifies
     * that it contains SQL parser classes, and validates it with an isolated smoke test before
     * atomically moving it into place.
     */
    public static @NotNull Path downloadAndVerifyDruid(@NotNull String rawVersion,
                                                       @Nullable Consumer<String> progressCallback) throws IOException {
        if (!DruidVersion.isValidVersionSyntax(rawVersion)) {
            throw new IOException("Invalid Druid version: " + rawVersion);
        }
        String version = rawVersion.trim();
        String jarFileName = ARTIFACT_ID + "-" + version + ".jar";
        String relativePath = GROUP_PATH + "/" + version + "/" + jarFileName;

        Path root = getCacheRootDir().toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path targetFile = root.resolve(jarFileName).normalize();
        if (!targetFile.startsWith(root)) {
            throw new IOException("Invalid target path for Druid version: " + version);
        }

        List<String> repos = buildRepositoryUrls();
        IOException lastEx = null;
        for (String repo : repos) {
            String fullUrl = repo + "/" + relativePath;
            if (progressCallback != null) {
                progressCallback.accept("Downloading " + jarFileName + " from " + repo + "...");
            }
            Path tmpFile = Files.createTempFile(root, jarFileName + ".", ".part");
            try {
                downloadUrlToFile(fullUrl, tmpFile);
                if (!DruidVersion.hasParserClasses(tmpFile)) {
                    throw new IOException("Downloaded archive is not a valid Druid parser JAR: " + fullUrl);
                }
                if (progressCallback != null) {
                    progressCallback.accept("Verifying Druid " + version + " compatibility...");
                }
                try {
                    DruidEngineClassLoader.LoadedExternalEngine loaded = DruidEngineClassLoader.loadAndVerify(
                        tmpFile, DruidEngine.class.getClassLoader()
                    );
                    loaded.classLoader().close();
                } catch (Throwable verifyEx) {
                    throw new IOException(
                        "Druid " + version + " failed compatibility smoke test: " + describeThrowable(verifyEx),
                        verifyEx
                    );
                }
                moveAtomically(tmpFile, targetFile);
                return targetFile;
            } catch (IOException ex) {
                lastEx = ex;
                try {
                    Files.deleteIfExists(tmpFile);
                } catch (IOException ignored) {
                }
                LOG.info("Druid download attempt failed for " + fullUrl + ": " + ex.getMessage());
            }
        }
        throw lastEx != null ? lastEx : new IOException("Failed to download " + jarFileName);
    }

    /**
     * Scans active project library dependencies for a Druid parser JAR whose version is strictly
     * higher than {@code bundledVersion}. Returns {@code null} if none qualifies.
     */
    public static @Nullable ProjectDruidCandidate findNewerProjectDruid(@Nullable Project project,
                                                                        @NotNull String bundledVersion) {
        if (project == null || project.isDisposed()) {
            return null;
        }
        List<Path> candidates;
        try {
            candidates = ReadAction.compute(() -> {
                VirtualFile[] roots = OrderEnumerator.orderEntries(project)
                    .librariesOnly()
                    .classes()
                    .getRoots();
                List<Path> matched = new ArrayList<>();
                for (VirtualFile root : roots) {
                    if (root == null) {
                        continue;
                    }
                    String localPath = PathUtil.getLocalPath(root);
                    if (localPath == null) {
                        continue;
                    }
                    Path p = Path.of(localPath);
                    if (isCandidateDruidJarName(p.getFileName() != null ? p.getFileName().toString() : "")
                        && Files.isRegularFile(p)) {
                        matched.add(p.toAbsolutePath().normalize());
                    }
                }
                return matched;
            });
        } catch (Throwable ex) {
            LOG.debug("Project library Druid probe failed", ex);
            return null;
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return selectNewestStrictlyNewer(candidates, bundledVersion);
    }

    /**
     * Selects the highest-version valid Druid parser JAR strictly newer than {@code baselineVersion}.
     */
    public static @Nullable ProjectDruidCandidate selectNewestStrictlyNewer(@NotNull List<Path> jars,
                                                                              @NotNull String baselineVersion) {
        List<ProjectDruidCandidate> qualified = new ArrayList<>();
        for (Path jar : jars) {
            if (!DruidVersion.hasParserClasses(jar)) {
                continue;
            }
            String version = DruidVersion.readVersionFromJar(jar);
            if (version != null && DruidVersion.isNewer(version, baselineVersion)) {
                qualified.add(new ProjectDruidCandidate(jar.toAbsolutePath().normalize(), version));
            }
        }
        if (qualified.isEmpty()) {
            return null;
        }
        qualified.sort(Comparator.comparing(ProjectDruidCandidate::version, DruidVersion::compare).reversed());
        return qualified.get(0);
    }

    static boolean isCandidateDruidJarName(@NotNull String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".jar") || !lower.contains("druid")) {
            return false;
        }
        return !lower.endsWith("-sources.jar")
            && !lower.endsWith("-javadoc.jar")
            && !lower.endsWith("-tests.jar")
            && !lower.contains("druid-spring-boot-starter");
    }

    public static @NotNull List<String> buildRepositoryUrls() {
        List<String> repos = new ArrayList<>();
        if (ApplicationManager.getApplication() != null) {
            try {
                String custom = MybatisXDataSourceState.getInstance().getCustomDriverDownloadRepoUrl();
                if (custom != null && !custom.isBlank()) {
                    repos.add(stripTrailingSlash(custom));
                }
            } catch (Throwable ignored) {
            }
        }
        repos.add(ALIYUN_MAVEN);
        repos.add(MAVEN_CENTRAL);
        return repos;
    }

    private static @NotNull String downloadSmallText(@NotNull String urlStr, int maxBytes) throws IOException {
        URL url = URI.create(urlStr).toURL();
        HttpURLConnection conn = openConnection(url);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " for " + urlStr);
            }
            try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) {
                        throw new IOException("Response too large from " + urlStr);
                    }
                    out.write(buf, 0, n);
                }
                return out.toString(StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static void downloadUrlToFile(@NotNull String urlStr, @NotNull Path destination) throws IOException {
        URL url = URI.create(urlStr).toURL();
        HttpURLConnection conn = openConnection(url);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " for " + urlStr);
            }
            try (InputStream in = conn.getInputStream(); OutputStream out = Files.newOutputStream(destination)) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
        } finally {
            conn.disconnect();
        }
    }

    private static @NotNull HttpURLConnection openConnection(@NotNull URL url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(30_000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "MyBatisX-Plugin/DruidUpdater");
        return conn;
    }

    private static void moveAtomically(@NotNull Path source, @NotNull Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static @Nullable String firstGroup(@NotNull Pattern pattern, @NotNull String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private static @NotNull String stripTrailingSlash(@NotNull String url) {
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public static @NotNull String describeThrowable(@NotNull Throwable ex) {
        String msg = ex.getMessage();
        String cls = ex.getClass().getSimpleName();
        return (msg == null || msg.isBlank()) ? cls : cls + ": " + msg;
    }
}
