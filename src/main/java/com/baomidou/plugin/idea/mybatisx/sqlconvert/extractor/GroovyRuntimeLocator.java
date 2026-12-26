package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.extensions.PluginId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Locates Groovy and JavaScript script runtimes dynamically without bundling Groovy or GraalJS
 * inside the MybatisX plugin archive.
 * <p>
 * Groovy lookup priority:
 * <ol>
 *   <li>User-configured local path (Groovy home directory or a specific {@code groovy-*.jar})</li>
 *   <li>IDEA宿主 / plugin classloader built-in Groovy ({@code groovy.lang.GroovyShell})</li>
 *   <li>Local environment auto-detection ({@code GROOVY_HOME}, SDKMAN, common OS install dirs, {@code PATH})</li>
 * </ol>
 */
public final class GroovyRuntimeLocator {

    private static final String GROOVY_SHELL_CLASS = "groovy.lang.GroovyShell";
    private static final String GROOVY_SYSTEM_CLASS = "groovy.lang.GroovySystem";
    private static final String[] JS_ENGINE_NAMES = {"graal.js", "js", "javascript", "nashorn", "rhino"};
    private static final ConcurrentHashMap<String, ClassLoader> ISOLATED_LOADER_CACHE = new ConcurrentHashMap<>();

    public enum RuntimeSource {
        MANUAL_PATH,
        IDE_BUNDLED,
        AUTO_DETECTED_LOCAL,
        NOT_FOUND
    }

    public record GroovyRuntimeInfo(
        @NotNull RuntimeSource source,
        @Nullable Path rootPath,
        @NotNull List<Path> jars,
        @Nullable ClassLoader classLoader,
        @Nullable String version,
        boolean available,
        @Nullable String detail
    ) {
    }

    public record JsRuntimeInfo(
        boolean available,
        @Nullable String engineName,
        @Nullable String detail
    ) {
    }

    private GroovyRuntimeLocator() {
    }

    public static @NotNull GroovyRuntimeInfo resolveGroovy(@Nullable String manualPath) {
        // 1. User-specified path has highest priority
        if (manualPath != null && !manualPath.isBlank()) {
            Path path = Path.of(manualPath.trim());
            GroovyRuntimeInfo manual = probeLocalPath(path, RuntimeSource.MANUAL_PATH);
            if (manual != null) {
                return manual;
            }
            return new GroovyRuntimeInfo(
                RuntimeSource.NOT_FOUND, path, List.of(), null, null, false,
                "No valid Groovy runtime JAR found at: " + path
            );
        }
        return autoDetectGroovy();
    }

    public static @NotNull GroovyRuntimeInfo autoDetectGroovy() {
        // 2. Try IDEA bundled Groovy first (zero config, zero extra disk usage)
        GroovyRuntimeInfo bundled = probeIdeBundledGroovy();
        if (bundled != null) {
            return bundled;
        }

        // 3. Auto-detect local Groovy installations
        for (Path candidate : collectLocalCandidates()) {
            GroovyRuntimeInfo found = probeLocalPath(candidate, RuntimeSource.AUTO_DETECTED_LOCAL);
            if (found != null) {
                return found;
            }
        }

        return new GroovyRuntimeInfo(
            RuntimeSource.NOT_FOUND, null, List.of(), null, null, false,
            "No Groovy runtime detected in IDE or local environment"
        );
    }

    public static @NotNull JsRuntimeInfo detectJavaScriptEngine() {
        List<ClassLoader> loaders = collectIdeClassLoaders();
        for (ClassLoader loader : loaders) {
            try {
                ScriptEngineManager manager = new ScriptEngineManager(loader);
                for (String name : JS_ENGINE_NAMES) {
                    ScriptEngine engine = manager.getEngineByName(name);
                    if (engine != null) {
                        String factoryName = engine.getFactory() != null ? engine.getFactory().getEngineName() : name;
                        String version = engine.getFactory() != null ? engine.getFactory().getEngineVersion() : "";
                        String display = version == null || version.isBlank() ? factoryName : factoryName + " " + version;
                        return new JsRuntimeInfo(true, display, display);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return new JsRuntimeInfo(false, null, "No JavaScript ScriptEngine available in current IDE runtime");
    }

    public static @Nullable ScriptEngine createJavaScriptEngine() {
        for (ClassLoader loader : collectIdeClassLoaders()) {
            try {
                ScriptEngineManager manager = new ScriptEngineManager(loader);
                for (String name : JS_ENGINE_NAMES) {
                    ScriptEngine engine = manager.getEngineByName(name);
                    if (engine != null) {
                        return engine;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static @NotNull String testGroovyRuntime(@NotNull GroovyRuntimeInfo info) throws Exception {
        if (!info.available() || info.classLoader() == null) {
            throw new IllegalStateException(info.detail() != null ? info.detail() : "Groovy runtime unavailable");
        }
        ClassLoader cl = info.classLoader();
        ClassLoader scriptParentCl = createScriptParentClassLoader(info);
        Class<?> shellClass = Class.forName(GROOVY_SHELL_CLASS, true, cl);
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(scriptParentCl);
        try {
            Object shell;
            try {
                shell = shellClass.getDeclaredConstructor(ClassLoader.class).newInstance(scriptParentCl);
            } catch (NoSuchMethodException ignored) {
                shell = shellClass.getDeclaredConstructor().newInstance();
            }
            Method eval = shellClass.getMethod("evaluate", String.class);
            Object result = eval.invoke(shell, "1 + 2");
            String version = readGroovyVersion(cl);
            return "Groovy " + (version != null ? version : "unknown") + " (1 + 2 = " + result + ")";
        } finally {
            Thread.currentThread().setContextClassLoader(prevTccl);
        }
    }

    /**
     * Builds a composite parent {@link ClassLoader} for {@code GroovyShell} so DataGrip extractor
     * scripts can resolve both Groovy runtime classes and IDE plugin classes (notably
     * {@code com.intellij.database.*} from the Database Tools plugin and its v2 content modules)
     * without leaking IDE-bundled Groovy classes into a user-configured external Groovy runtime.
     */
    public static @NotNull ClassLoader createScriptParentClassLoader(@NotNull GroovyRuntimeInfo runtime) {
        ClassLoader groovyLoader = runtime.classLoader() != null
            ? runtime.classLoader()
            : GroovyRuntimeLocator.class.getClassLoader();
        boolean isolateGroovy = runtime.source() == RuntimeSource.MANUAL_PATH
            || runtime.source() == RuntimeSource.AUTO_DETECTED_LOCAL;
        List<ClassLoader> delegates = collectScriptDelegateClassLoaders(groovyLoader);
        return createCompositeClassLoader(groovyLoader, isolateGroovy, delegates);
    }

    static @NotNull ClassLoader createCompositeClassLoader(@NotNull ClassLoader groovyLoader,
                                                           boolean isolateGroovy,
                                                           @NotNull List<ClassLoader> delegates) {
        return new CompositeScriptClassLoader(groovyLoader, isolateGroovy, delegates);
    }

    private static @Nullable GroovyRuntimeInfo probeIdeBundledGroovy() {
        for (ClassLoader cl : collectIdeClassLoaders()) {
            try {
                Class.forName(GROOVY_SHELL_CLASS, false, cl);
                String version = readGroovyVersion(cl);
                return new GroovyRuntimeInfo(
                    RuntimeSource.IDE_BUNDLED, null, List.of(), cl, version, true,
                    "IDE bundled Groovy" + (version != null ? " " + version : "")
                );
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static @NotNull List<ClassLoader> collectScriptDelegateClassLoaders(@NotNull ClassLoader primary) {
        List<ClassLoader> loaders = new ArrayList<>();
        // Prioritize com.intellij.database (and its modular content descriptors / companion grid plugins)
        // so inline FQN references like com.intellij.database.util.DbSqlUtil resolve cleanly in DataGrip scripts.
        collectPluginClassLoaders("com.intellij.database", loaders);
        try {
            for (IdeaPluginDescriptor desc : PluginManagerCore.getLoadedPlugins()) {
                if (desc == null || !desc.isEnabled() || desc.getPluginId() == null) {
                    continue;
                }
                String id = desc.getPluginId().getIdString().toLowerCase(Locale.ROOT);
                if (id.contains("database") || id.contains("datagrip") || id.contains("grid")) {
                    addUnique(loaders, desc.getPluginClassLoader());
                    collectContentModuleClassLoaders(desc, loaders);
                }
            }
        } catch (Throwable ignored) {
        }
        addUnique(loaders, GroovyRuntimeLocator.class.getClassLoader());
        collectPluginClassLoaders("org.intellij.groovy", loaders);
        collectPluginClassLoaders("com.intellij.java", loaders);
        addUnique(loaders, Thread.currentThread().getContextClassLoader());
        addUnique(loaders, ClassLoader.getSystemClassLoader());
        loaders.remove(primary);
        return loaders;
    }

    private static @NotNull List<ClassLoader> collectIdeClassLoaders() {
        List<ClassLoader> loaders = new ArrayList<>();
        addUnique(loaders, GroovyRuntimeLocator.class.getClassLoader());
        addUnique(loaders, Thread.currentThread().getContextClassLoader());
        addUnique(loaders, ClassLoader.getSystemClassLoader());
        String[] pluginIds = {"com.intellij.database", "org.intellij.groovy", "com.intellij.java"};
        for (String pid : pluginIds) {
            collectPluginClassLoaders(pid, loaders);
        }
        return loaders;
    }

    private static void collectPluginClassLoaders(@NotNull String pluginId, @NotNull List<ClassLoader> target) {
        try {
            IdeaPluginDescriptor desc = PluginManagerCore.getPlugin(PluginId.getId(pluginId));
            if (desc != null && desc.isEnabled()) {
                addUnique(target, desc.getPluginClassLoader());
                collectContentModuleClassLoaders(desc, target);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void collectContentModuleClassLoaders(@NotNull IdeaPluginDescriptor desc,
                                                         @NotNull List<ClassLoader> target) {
        // IntelliJ Platform 2025.2+ content modules accessor
        Object contentModules = invokeNoArgMethod(desc, "getContentModules");
        addDescriptorsFromIterable(contentModules, target);

        // IntelliJ Platform 2022-2025.1: IdeaPluginDescriptorImpl.content.modules[*].descriptor
        Object content = readPublicFieldOrGetter(desc, "content", "getContent");
        if (content != null) {
            Object modules = readPublicFieldOrGetter(content, "modules", "getModules");
            addDescriptorsFromIterable(modules, target);
        }
    }

    private static void addDescriptorsFromIterable(@Nullable Object iterableObj,
                                                   @NotNull List<ClassLoader> target) {
        if (!(iterableObj instanceof Iterable<?> iterable)) {
            return;
        }
        for (Object item : iterable) {
            if (item == null) {
                continue;
            }
            if (item instanceof IdeaPluginDescriptor moduleDesc) {
                addUnique(target, moduleDesc.getPluginClassLoader());
                continue;
            }
            Object nested = readPublicFieldOrGetter(item, "descriptor", "getDescriptor");
            if (nested == null) {
                nested = invokeNoArgMethod(item, "requireDescriptor");
            }
            if (nested instanceof IdeaPluginDescriptor moduleDesc) {
                addUnique(target, moduleDesc.getPluginClassLoader());
            }
        }
    }

    private static @Nullable Object readPublicFieldOrGetter(@NotNull Object obj,
                                                            @NotNull String fieldName,
                                                            @NotNull String getterName) {
        Object viaMethod = invokeNoArgMethod(obj, getterName);
        if (viaMethod != null) {
            return viaMethod;
        }
        try {
            return obj.getClass().getField(fieldName).get(obj);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable Object invokeNoArgMethod(@NotNull Object obj, @NotNull String methodName) {
        try {
            Method m = obj.getClass().getMethod(methodName);
            return m.invoke(obj);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void addUnique(@NotNull List<ClassLoader> target, @Nullable ClassLoader loader) {
        if (loader != null && !(loader instanceof CompositeScriptClassLoader) && !target.contains(loader)) {
            target.add(loader);
        }
    }

    private static @Nullable GroovyRuntimeInfo probeLocalPath(@NotNull Path path, @NotNull RuntimeSource source) {
        if (!Files.exists(path)) {
            return null;
        }
        List<Path> jars = collectGroovyJars(path);
        if (jars.isEmpty()) {
            return null;
        }
        try {
            ClassLoader cl = getOrCreateIsolatedLoader(jars);
            Class.forName(GROOVY_SHELL_CLASS, true, cl);
            String version = readGroovyVersion(cl);
            return new GroovyRuntimeInfo(
                source, path, jars, cl, version, true,
                path.toAbsolutePath() + (version != null ? " (Groovy " + version + ")" : "")
            );
        } catch (Throwable ex) {
            return null;
        }
    }

    private static @NotNull List<Path> collectGroovyJars(@NotNull Path path) {
        List<Path> jars = new ArrayList<>();
        if (Files.isRegularFile(path)) {
            if (isJarFile(path)) {
                jars.add(path.toAbsolutePath());
            }
            return jars;
        }
        // Prefer <dir>/lib/*.jar (standard Groovy distribution layout)
        Path libDir = path.resolve("lib");
        Path scanDir = Files.isDirectory(libDir) ? libDir : path;
        if (Files.isDirectory(scanDir)) {
            try (Stream<Path> stream = Files.list(scanDir)) {
                stream.filter(GroovyRuntimeLocator::isJarFile)
                    .filter(p -> {
                        String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return lower.contains("groovy") || scanDir.equals(libDir);
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(jars::add);
            } catch (IOException ignored) {
            }
        }
        return jars;
    }

    private static boolean isJarFile(@NotNull Path p) {
        return Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    private static @NotNull List<Path> collectLocalCandidates() {
        Set<Path> candidates = new LinkedHashSet<>();
        addEnvDir(candidates, "GROOVY_HOME");
        String sdkman = System.getenv("SDKMAN_DIR");
        if (sdkman != null && !sdkman.isBlank()) {
            candidates.add(Path.of(sdkman, "candidates", "groovy", "current"));
        }
        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.isBlank()) {
            candidates.add(Path.of(userHome, ".sdkman", "candidates", "groovy", "current"));
            candidates.add(Path.of(userHome, ".groovy"));
        }
        candidates.add(Path.of("/usr/share/groovy"));
        candidates.add(Path.of("/opt/groovy"));
        candidates.add(Path.of("/usr/local/opt/groovy/libexec"));
        candidates.add(Path.of("/opt/homebrew/opt/groovy/libexec"));

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            addWinGroovyDirs(candidates, Path.of("C:\\Program Files\\Groovy"));
            addWinGroovyDirs(candidates, Path.of("C:\\groovy"));
            addWinGroovyDirs(candidates, Path.of("C:\\tools"));
        }

        // Probe PATH entries containing bin/groovy(.bat)
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null && !pathEnv.isBlank()) {
            String sep = System.getProperty("path.separator", ":");
            for (String entry : pathEnv.split(java.util.regex.Pattern.quote(sep))) {
                if (entry.isBlank()) continue;
                try {
                    Path dir = Path.of(entry.trim());
                    if (Files.isRegularFile(dir.resolve("groovy")) || Files.isRegularFile(dir.resolve("groovy.bat"))) {
                        Path parent = dir.getParent();
                        if (parent != null) {
                            candidates.add(parent);
                        }
                    }
                } catch (RuntimeException ignored) {
                }
            }
        }
        return new ArrayList<>(candidates);
    }

    private static void addEnvDir(@NotNull Set<Path> target, @NotNull String varName) {
        String val = System.getenv(varName);
        if (val != null && !val.isBlank()) {
            target.add(Path.of(val.trim()));
        }
    }

    private static void addWinGroovyDirs(@NotNull Set<Path> target, @NotNull Path root) {
        if (!Files.isDirectory(root)) {
            return;
        }
        target.add(root);
        try (Stream<Path> stream = Files.list(root)) {
            stream.filter(Files::isDirectory)
                .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).contains("groovy"))
                .forEach(target::add);
        } catch (IOException ignored) {
        }
    }

    private static @NotNull ClassLoader getOrCreateIsolatedLoader(@NotNull List<Path> jars) throws IOException {
        StringBuilder key = new StringBuilder();
        for (Path jar : jars) {
            key.append(jar.toAbsolutePath()).append(':').append(Files.getLastModifiedTime(jar).toMillis()).append(';');
        }
        String cacheKey = key.toString();
        ClassLoader cached = ISOLATED_LOADER_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < jars.size(); i++) {
            urls[i] = jars.get(i).toUri().toURL();
        }
        ClassLoader created = new ChildFirstGroovyClassLoader(urls, GroovyRuntimeLocator.class.getClassLoader());
        ClassLoader existing = ISOLATED_LOADER_CACHE.putIfAbsent(cacheKey, created);
        return existing != null ? existing : created;
    }

    private static @Nullable String readGroovyVersion(@NotNull ClassLoader cl) {
        try {
            Class<?> sys = Class.forName(GROOVY_SYSTEM_CLASS, true, cl);
            Object v = sys.getMethod("getVersion").invoke(null);
            return v != null ? String.valueOf(v) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isGroovyClass(@NotNull String name) {
        return name.startsWith("groovy.")
            || name.startsWith("org.codehaus.groovy.")
            || name.startsWith("org.apache.groovy.")
            || name.startsWith("groovyjarjar");
    }

    private static boolean isGroovyMetadataResource(@NotNull String name) {
        return name.startsWith("META-INF/groovy/")
            || name.startsWith("META-INF/services/org.codehaus.groovy.")
            || name.startsWith("META-INF/services/org.apache.groovy.")
            || name.startsWith("groovy/")
            || name.startsWith("org/codehaus/groovy/")
            || name.startsWith("org/apache/groovy/")
            || name.startsWith("groovyjarjar");
    }

    /**
     * Child-first classloader for user-specified local Groovy JARs so Groovy 3.x / 4.x does not
     * collide with IDEA's bundled Groovy classes while still sharing our public {@code compat}
     * shim classes directly.
     */
    private static final class ChildFirstGroovyClassLoader extends URLClassLoader {

        ChildFirstGroovyClassLoader(URL[] urls, ClassLoader parent) {
            super(urls, parent);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    if (resolve) resolveClass(loaded);
                    return loaded;
                }
                if (isGroovyClass(name)) {
                    try {
                        Class<?> found = findClass(name);
                        if (resolve) resolveClass(found);
                        return found;
                    } catch (ClassNotFoundException ignored) {
                    }
                }
                return super.loadClass(name, resolve);
            }
        }
    }

    /**
     * Composite parent classloader for {@code GroovyShell}'s {@code GroovyClassLoader}.
     * Delegates to the resolved Groovy runtime loader first, then searches IDE plugin
     * classloaders (including {@code com.intellij.database} and its content modules) so
     * DataGrip extractor scripts referencing {@code com.intellij.database.*} classes resolve
     * cleanly even when IDE-bundled Groovy lives on the core platform classloader.
     */
    private static final class CompositeScriptClassLoader extends ClassLoader {

        private final ClassLoader groovyLoader;
        private final boolean isolateGroovy;
        private final List<ClassLoader> delegates;

        CompositeScriptClassLoader(@NotNull ClassLoader groovyLoader,
                                   boolean isolateGroovy,
                                   @NotNull List<ClassLoader> delegates) {
            super(null);
            this.groovyLoader = groovyLoader;
            this.isolateGroovy = isolateGroovy;
            this.delegates = List.copyOf(delegates);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    if (resolve) resolveClass(loaded);
                    return loaded;
                }
                if (isolateGroovy && isGroovyClass(name)) {
                    Class<?> found = groovyLoader.loadClass(name);
                    if (resolve) resolveClass(found);
                    return found;
                }
                Class<?> found = tryLoad(groovyLoader, name);
                if (found == null) {
                    for (ClassLoader delegate : delegates) {
                        if (delegate == groovyLoader) {
                            continue;
                        }
                        found = tryLoad(delegate, name);
                        if (found != null) {
                            break;
                        }
                    }
                }
                if (found == null) {
                    throw new ClassNotFoundException(name);
                }
                if (resolve) {
                    resolveClass(found);
                }
                return found;
            }
        }

        @Override
        public @Nullable URL getResource(String name) {
            URL url = groovyLoader.getResource(name);
            if (url != null) {
                return url;
            }
            if (isolateGroovy && isGroovyMetadataResource(name)) {
                return null;
            }
            for (ClassLoader delegate : delegates) {
                if (delegate == groovyLoader) {
                    continue;
                }
                url = delegate.getResource(name);
                if (url != null) {
                    return url;
                }
            }
            return null;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            List<URL> urls = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            collectResources(groovyLoader, name, seen, urls);
            if (!(isolateGroovy && isGroovyMetadataResource(name))) {
                for (ClassLoader delegate : delegates) {
                    if (delegate == groovyLoader) {
                        continue;
                    }
                    collectResources(delegate, name, seen, urls);
                }
            }
            return Collections.enumeration(urls);
        }

        private static @Nullable Class<?> tryLoad(@NotNull ClassLoader loader, @NotNull String name) {
            try {
                return loader.loadClass(name);
            } catch (ClassNotFoundException | NoClassDefFoundError ignored) {
                return null;
            }
        }

        private static void collectResources(@NotNull ClassLoader loader,
                                             @NotNull String name,
                                             @NotNull Set<String> seen,
                                             @NotNull List<URL> out) {
            try {
                Enumeration<URL> en = loader.getResources(name);
                while (en != null && en.hasMoreElements()) {
                    URL url = en.nextElement();
                    if (url != null && seen.add(url.toExternalForm())) {
                        out.add(url);
                    }
                }
            } catch (IOException ignored) {
            }
        }
    }
}
