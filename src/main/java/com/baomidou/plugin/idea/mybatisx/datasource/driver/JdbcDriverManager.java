package com.baomidou.plugin.idea.mybatisx.datasource.driver;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.PathUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Driver;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * Dynamically discovers, isolates, loads, and optionally downloads JDBC drivers without
 * bundling bulky or license-restricted driver JARs inside the MybatisX plugin archive.
 * <p>
 * Discovery order:
 * <ol>
 *   <li>Explicit custom JAR(s) configured on the DataSource</li>
 *   <li>Active IntelliJ project library dependencies (Maven / Gradle / Project SDK libraries)</li>
 *   <li>MyBatisX drivers cache ({@code <IDE config>/extensions/mybatisx/jdbc-drivers})</li>
 *   <li>IntelliJ / DataGrip local drivers cache ({@code <IDE config>/jdbc-drivers})</li>
 *   <li>Local Maven repository ({@code ~/.m2/repository}) and Gradle cache ({@code ~/.gradle/caches})</li>
 * </ol>
 */
public final class JdbcDriverManager implements Disposable {

    private static final Logger LOG = Logger.getInstance(JdbcDriverManager.class);
    private static final String ALIYUN_MAVEN = "https://maven.aliyun.com/repository/public";
    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2";
    private static final Pattern M2_LOCAL_REPO = Pattern.compile("<localRepository>\\s*([^<]+?)\\s*</localRepository>");

    public enum DriverSource {
        CUSTOM_JARS,
        PROJECT_LIBRARY,
        MYBATISX_CACHE,
        DATAGRIP_CACHE,
        MAVEN_LOCAL,
        GRADLE_CACHE,
        NOT_FOUND
    }

    public record DriverResolution(@NotNull DriverSource source,
                                   @NotNull List<Path> jarPaths,
                                   @Nullable String driverClassName,
                                   boolean found,
                                   @Nullable String detail) {
    }

    public record LoadedDriver(@NotNull Driver driver,
                               @NotNull ClassLoader classLoader,
                               @NotNull DriverResolution resolution) {
    }

    private final Map<String, URLClassLoader> classLoaderCache = new ConcurrentHashMap<>();

    public static @NotNull JdbcDriverManager getInstance() {
        return ApplicationManager.getApplication().getService(JdbcDriverManager.class);
    }

    public static @NotNull Path getDriversRootDir() {
        String custom = MybatisXDataSourceState.getInstance().getCustomDriversDir();
        if (!custom.isBlank()) {
            return Path.of(custom);
        }
        return DataGripExtractorPaths.getIdeConfigDir()
            .resolve("extensions")
            .resolve("mybatisx")
            .resolve("jdbc-drivers");
    }

    /**
     * Resolves matching JDBC driver JAR(s) for the given DataSource configuration.
     * Should be invoked on a background thread (scans disk caches).
     */
    public @NotNull DriverResolution resolveDriver(@Nullable Project project,
                                                   @NotNull MybatisXDataSourceConfig config) {
        DbmsType dbms = config.getDbmsTypeOption();
        List<String> targetDriverClasses = collectCandidateDriverClasses(config, dbms);

        // 1. User-configured custom JARs / directories
        if (!config.getDriverJarPaths().isEmpty()) {
            List<Path> customJars = expandJarPaths(config.getDriverJarPaths());
            if (!customJars.isEmpty()) {
                String matchedClass = findMatchingDriverClassInJars(customJars, targetDriverClasses);
                return new DriverResolution(
                    DriverSource.CUSTOM_JARS,
                    customJars,
                    matchedClass != null ? matchedClass : config.getEffectiveDriverClassName(),
                    true,
                    customJars.get(0).getFileName().toString()
                );
            }
            return new DriverResolution(
                DriverSource.NOT_FOUND,
                List.of(),
                config.getEffectiveDriverClassName(),
                false,
                "Configured JDBC driver JAR(s) not found on disk"
            );
        }

        // 2. Active project libraries (Maven / Gradle dependencies already in project)
        if (project != null && !project.isDisposed()) {
            DriverResolution fromProject = probeProjectLibraries(project, dbms, targetDriverClasses);
            if (fromProject != null) {
                return fromProject;
            }
        }

        // 3. MyBatisX downloaded drivers cache
        Path mybatisxDir = getDriversRootDir().resolve(dbms.name().toLowerCase(Locale.ROOT));
        DriverResolution fromMybatisX = probeDirectoryForDriver(mybatisxDir, dbms, targetDriverClasses, DriverSource.MYBATISX_CACHE, 2);
        if (fromMybatisX != null) {
            return fromMybatisX;
        }
        DriverResolution fromMybatisXRoot = probeDirectoryForDriver(getDriversRootDir(), dbms, targetDriverClasses, DriverSource.MYBATISX_CACHE, 2);
        if (fromMybatisXRoot != null) {
            return fromMybatisXRoot;
        }

        // 4. IntelliJ / DataGrip local jdbc-drivers cache
        Path dgDriversDir = DataGripExtractorPaths.getIdeConfigDir().resolve("jdbc-drivers");
        DriverResolution fromDataGrip = probeDirectoryForDriver(dgDriversDir, dbms, targetDriverClasses, DriverSource.DATAGRIP_CACHE, 4);
        if (fromDataGrip != null) {
            return fromDataGrip;
        }

        // 5. Local Maven repository (~/.m2/repository)
        DriverResolution fromMaven = probeMavenLocal(dbms, targetDriverClasses);
        if (fromMaven != null) {
            return fromMaven;
        }

        // 6. Local Gradle cache (~/.gradle/caches/modules-2/files-2.1)
        DriverResolution fromGradle = probeGradleCache(dbms, targetDriverClasses);
        if (fromGradle != null) {
            return fromGradle;
        }

        return new DriverResolution(
            DriverSource.NOT_FOUND,
            List.of(),
            config.getEffectiveDriverClassName(),
            false,
            "No JDBC driver JAR found for " + dbms.getDisplayName()
        );
    }

    /**
     * Loads and instantiates a {@link Driver} in an isolated {@link URLClassLoader}.
     */
    public @NotNull LoadedDriver loadDriver(@Nullable Project project,
                                            @NotNull MybatisXDataSourceConfig config) throws IOException {
        DriverResolution resolution = resolveDriver(project, config);
        if (!resolution.found() || resolution.jarPaths().isEmpty()) {
            throw new IOException(
                "JDBC driver not found for " + config.getDbmsTypeOption().getDisplayName()
                    + ". Please configure a local driver JAR or click 'Download Driver' in Data Source settings."
            );
        }

        URLClassLoader loader = getOrCreateClassLoader(resolution.jarPaths());
        List<String> candidates = new ArrayList<>();
        if (resolution.driverClassName() != null && !resolution.driverClassName().isBlank()) {
            candidates.add(resolution.driverClassName());
        }
        for (String cls : collectCandidateDriverClasses(config, config.getDbmsTypeOption())) {
            if (!candidates.contains(cls)) {
                candidates.add(cls);
            }
        }

        Throwable lastError = null;
        for (String className : candidates) {
            try {
                Class<?> raw = Class.forName(className, true, loader);
                if (Driver.class.isAssignableFrom(raw)) {
                    Driver driver = (Driver) raw.getDeclaredConstructor().newInstance();
                    return new LoadedDriver(driver, loader, resolution);
                }
            } catch (Throwable ex) {
                lastError = ex;
            }
        }

        // Fallback: JDBC 4+ ServiceLoader discovery inside the isolated JARs
        try {
            ServiceLoader<Driver> serviceLoader = ServiceLoader.load(Driver.class, loader);
            for (Driver discovered : serviceLoader) {
                if (discovered != null) {
                    return new LoadedDriver(discovered, loader, resolution);
                }
            }
        } catch (Throwable ex) {
            lastError = ex;
        }

        String detail = lastError != null && lastError.getMessage() != null
            ? lastError.getMessage()
            : "No compatible java.sql.Driver implementation found in " + resolution.jarPaths();
        throw new IOException("Failed to load JDBC driver: " + detail, lastError);
    }

    /**
     * Downloads the standard Maven-hosted JDBC driver JAR for {@code dbms} into the local
     * MyBatisX drivers directory with integrity verification.
     */
    public @NotNull Path downloadDriver(@NotNull DbmsType dbms,
                                        @Nullable Consumer<String> progressCallback) throws IOException {
        if (!dbms.supportsAutoDownload()
            || dbms.getMavenGroupId() == null
            || dbms.getMavenArtifactId() == null
            || dbms.getMavenVersion() == null) {
            throw new IOException("Automatic download is not available for " + dbms.getDisplayName()
                + ". Please add the vendor JDBC driver JAR manually.");
        }

        String groupPath = dbms.getMavenGroupId().replace('.', '/');
        String artifactId = dbms.getMavenArtifactId();
        String version = dbms.getMavenVersion();
        String jarFileName = artifactId + "-" + version + ".jar";
        String relativePath = groupPath + "/" + artifactId + "/" + version + "/" + jarFileName;

        Path targetDir = getDriversRootDir().resolve(dbms.name().toLowerCase(Locale.ROOT));
        Files.createDirectories(targetDir);
        Path targetFile = targetDir.resolve(jarFileName);

        List<String> repoUrls = new ArrayList<>();
        String customRepo = MybatisXDataSourceState.getInstance().getCustomDriverDownloadRepoUrl();
        if (!customRepo.isBlank()) {
            repoUrls.add(stripTrailingSlash(customRepo));
        }
        repoUrls.add(ALIYUN_MAVEN);
        repoUrls.add(MAVEN_CENTRAL);

        IOException lastEx = null;
        for (String repo : repoUrls) {
            String fullUrl = repo + "/" + relativePath;
            if (progressCallback != null) {
                progressCallback.accept("Downloading " + jarFileName + " from " + repo + "...");
            }
            Path tmpFile = Files.createTempFile(targetDir, jarFileName + ".", ".part");
            try {
                downloadUrlToFile(fullUrl, tmpFile);
                if (!verifyDriverJar(tmpFile, dbms)) {
                    throw new IOException("Downloaded file is not a valid JDBC driver JAR: " + fullUrl);
                }
                try {
                    Files.move(tmpFile, targetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmpFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                }
                return targetFile;
            } catch (IOException ex) {
                lastEx = ex;
                try {
                    Files.deleteIfExists(tmpFile);
                } catch (IOException ignored) {
                }
                LOG.info("JDBC driver download attempt failed for " + fullUrl + ": " + ex.getMessage());
            }
        }
        throw lastEx != null ? lastEx : new IOException("Failed to download JDBC driver " + jarFileName);
    }

    private static void downloadUrlToFile(@NotNull String urlStr, @NotNull Path destination) throws IOException {
        URL url = URI.create(urlStr).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(60_000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "MyBatisX-Plugin/1.8");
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

    private static boolean verifyDriverJar(@NotNull Path jarFile, @NotNull DbmsType dbms) {
        try (ZipFile zf = new ZipFile(jarFile.toFile())) {
            if (!dbms.getDriverClassName().isBlank()) {
                String entry = dbms.getDriverClassName().replace('.', '/') + ".class";
                if (zf.getEntry(entry) != null) {
                    return true;
                }
            }
            for (String fb : dbms.getFallbackDriverClasses()) {
                if (zf.getEntry(fb.replace('.', '/') + ".class") != null) {
                    return true;
                }
            }
            return zf.getEntry("META-INF/services/java.sql.Driver") != null;
        } catch (IOException ex) {
            return false;
        }
    }

    private @Nullable DriverResolution probeProjectLibraries(@NotNull Project project,
                                                             @NotNull DbmsType dbms,
                                                             @NotNull List<String> targetDriverClasses) {
        try {
            List<Path> candidateJars = ReadAction.compute(() -> {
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
                    if (localPath == null || !localPath.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                        continue;
                    }
                    Path p = Path.of(localPath);
                    if (matchesJarHint(p.getFileName().toString(), dbms) && Files.isRegularFile(p)) {
                        matched.add(p);
                    }
                }
                return matched;
            });

            if (candidateJars.isEmpty()) {
                return null;
            }
            candidateJars.sort(Comparator.comparing(p -> p.getFileName().toString(), Comparator.reverseOrder()));
            for (Path jar : candidateJars) {
                String cls = findMatchingDriverClassInJar(jar, targetDriverClasses);
                if (cls != null) {
                    return new DriverResolution(
                        DriverSource.PROJECT_LIBRARY,
                        List.of(jar),
                        cls,
                        true,
                        jar.getFileName().toString()
                    );
                }
            }
        } catch (Throwable ex) {
            LOG.debug("Project library JDBC driver probe failed", ex);
        }
        return null;
    }

    private static @Nullable DriverResolution probeDirectoryForDriver(@NotNull Path dir,
                                                                      @NotNull DbmsType dbms,
                                                                      @NotNull List<String> targetDriverClasses,
                                                                      @NotNull DriverSource source,
                                                                      int maxDepth) {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        List<Path> matchedJars = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(dir, maxDepth)) {
            stream
                .filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                .filter(p -> !isSourcesOrJavadocJar(p.getFileName().toString()))
                .filter(p -> matchesJarHint(p.getFileName().toString(), dbms) || targetDriverClasses.isEmpty())
                .forEach(matchedJars::add);
        } catch (IOException ex) {
            LOG.debug("Failed to scan JDBC driver directory " + dir, ex);
            return null;
        }
        matchedJars.sort(Comparator.comparing(p -> p.getFileName().toString(), Comparator.reverseOrder()));
        for (Path jar : matchedJars) {
            String cls = findMatchingDriverClassInJar(jar, targetDriverClasses);
            if (cls != null) {
                return new DriverResolution(source, List.of(jar), cls, true, jar.getFileName().toString());
            }
        }
        return null;
    }

    private static @Nullable DriverResolution probeMavenLocal(@NotNull DbmsType dbms,
                                                              @NotNull List<String> targetDriverClasses) {
        Path repo = resolveMavenLocalRepo();
        if (!Files.isDirectory(repo)) {
            return null;
        }
        List<Path> artifactDirs = new ArrayList<>();
        if (dbms.getMavenGroupId() != null && dbms.getMavenArtifactId() != null) {
            artifactDirs.add(repo.resolve(dbms.getMavenGroupId().replace('.', '/')).resolve(dbms.getMavenArtifactId()));
        }
        // Also check legacy mysql:mysql-connector-java for MySQL-compatible databases
        if (dbms == DbmsType.MYSQL || dbms == DbmsType.TIDB || dbms == DbmsType.DORIS || dbms == DbmsType.STARROCKS) {
            artifactDirs.add(repo.resolve("mysql").resolve("mysql-connector-java"));
        }
        if (dbms == DbmsType.ORACLE) {
            artifactDirs.add(repo.resolve("com/oracle/database/jdbc/ojdbc8"));
            artifactDirs.add(repo.resolve("com/oracle/ojdbc/ojdbc8"));
        }
        if (dbms == DbmsType.DM) {
            artifactDirs.add(repo.resolve("com/dameng/Dm8JdbcDriver18"));
            artifactDirs.add(repo.resolve("com/dameng/DmJdbcDriver18"));
        }
        for (Path dir : artifactDirs) {
            DriverResolution found = probeDirectoryForDriver(dir, dbms, targetDriverClasses, DriverSource.MAVEN_LOCAL, 3);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static @Nullable DriverResolution probeGradleCache(@NotNull DbmsType dbms,
                                                               @NotNull List<String> targetDriverClasses) {
        Path gradleModules = Path.of(System.getProperty("user.home", "."), ".gradle", "caches", "modules-2", "files-2.1");
        if (!Files.isDirectory(gradleModules)) {
            return null;
        }
        List<Path> artifactDirs = new ArrayList<>();
        if (dbms.getMavenGroupId() != null && dbms.getMavenArtifactId() != null) {
            artifactDirs.add(gradleModules.resolve(dbms.getMavenGroupId()).resolve(dbms.getMavenArtifactId()));
        }
        if (dbms == DbmsType.MYSQL || dbms == DbmsType.TIDB || dbms == DbmsType.DORIS || dbms == DbmsType.STARROCKS) {
            artifactDirs.add(gradleModules.resolve("mysql").resolve("mysql-connector-java"));
        }
        for (Path dir : artifactDirs) {
            DriverResolution found = probeDirectoryForDriver(dir, dbms, targetDriverClasses, DriverSource.GRADLE_CACHE, 4);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static @NotNull Path resolveMavenLocalRepo() {
        Path m2Dir = Path.of(System.getProperty("user.home", "."), ".m2");
        Path settingsXml = m2Dir.resolve("settings.xml");
        if (Files.isRegularFile(settingsXml)) {
            try {
                String content = Files.readString(settingsXml, StandardCharsets.UTF_8);
                // Strip XML comments before matching <localRepository>
                content = content.replaceAll("(?s)<!--.*?-->", "");
                Matcher m = M2_LOCAL_REPO.matcher(content);
                if (m.find()) {
                    String configured = m.group(1).trim();
                    if (!configured.isEmpty()) {
                        return Path.of(configured);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return m2Dir.resolve("repository");
    }

    private static @NotNull List<Path> expandJarPaths(@NotNull List<String> rawPaths) {
        Set<Path> result = new LinkedHashSet<>();
        for (String raw : rawPaths) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            Path p = Path.of(raw.trim());
            if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                result.add(p.toAbsolutePath().normalize());
            } else if (Files.isDirectory(p)) {
                try (Stream<Path> s = Files.list(p)) {
                    s.filter(Files::isRegularFile)
                        .filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                        .forEach(f -> result.add(f.toAbsolutePath().normalize()));
                } catch (IOException ignored) {
                }
            }
        }
        return new ArrayList<>(result);
    }

    private static @NotNull List<String> collectCandidateDriverClasses(@NotNull MybatisXDataSourceConfig config,
                                                                       @NotNull DbmsType dbms) {
        List<String> list = new ArrayList<>();
        if (!config.getDriverClassName().isBlank()) {
            list.add(config.getDriverClassName());
        }
        if (!dbms.getDriverClassName().isBlank() && !list.contains(dbms.getDriverClassName())) {
            list.add(dbms.getDriverClassName());
        }
        for (String fb : dbms.getFallbackDriverClasses()) {
            if (!fb.isBlank() && !list.contains(fb)) {
                list.add(fb);
            }
        }
        return list;
    }

    private static boolean matchesJarHint(@NotNull String fileName, @NotNull DbmsType dbms) {
        if (dbms.getJarNameHints().isEmpty()) {
            return true;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (isSourcesOrJavadocJar(lower)) {
            return false;
        }
        for (String hint : dbms.getJarNameHints()) {
            if (lower.contains(hint.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSourcesOrJavadocJar(@NotNull String lowerName) {
        return lowerName.endsWith("-sources.jar")
            || lowerName.endsWith("-javadoc.jar")
            || lowerName.endsWith("-tests.jar");
    }

    private static @Nullable String findMatchingDriverClassInJars(@NotNull List<Path> jars,
                                                                  @NotNull List<String> candidateClasses) {
        for (Path jar : jars) {
            String found = findMatchingDriverClassInJar(jar, candidateClasses);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static @Nullable String findMatchingDriverClassInJar(@NotNull Path jar,
                                                                 @NotNull List<String> candidateClasses) {
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            for (String cls : candidateClasses) {
                if (zf.getEntry(cls.replace('.', '/') + ".class") != null) {
                    return cls;
                }
            }
            if (candidateClasses.isEmpty() && zf.getEntry("META-INF/services/java.sql.Driver") != null) {
                return "";
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private @NotNull URLClassLoader getOrCreateClassLoader(@NotNull List<Path> jars) throws IOException {
        StringBuilder keyBuilder = new StringBuilder();
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < jars.size(); i++) {
            Path norm = jars.get(i).toAbsolutePath().normalize();
            long mtime = 0L;
            try {
                mtime = Files.getLastModifiedTime(norm).toMillis();
            } catch (IOException ignored) {
            }
            keyBuilder.append(norm).append('@').append(mtime).append(';');
            urls[i] = norm.toUri().toURL();
        }
        String cacheKey = keyBuilder.toString();
        return classLoaderCache.computeIfAbsent(cacheKey, k ->
            new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())
        );
    }

    private static @NotNull String stripTrailingSlash(@NotNull String url) {
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    @Override
    public void dispose() {
        for (URLClassLoader loader : classLoaderCache.values()) {
            try {
                loader.close();
            } catch (IOException ignored) {
            }
        }
        classLoaderCache.clear();
    }
}
