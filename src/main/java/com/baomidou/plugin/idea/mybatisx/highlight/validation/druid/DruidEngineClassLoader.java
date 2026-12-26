package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Enumeration;

/**
 * Child-first {@link URLClassLoader} that pairs an external {@code druid-*.jar} with freshly
 * redefined bridge classes from {@value #IMPL_PACKAGE_PREFIX}.
 * <p>
 * Loading rules:
 * <ul>
 *   <li>{@code com.alibaba.druid.*}: loaded child-first from the external Druid JAR so the
 *       plugin's bundled Druid classes are never leaked into the external runtime.</li>
 *   <li>{@value #IMPL_PACKAGE_PREFIX}*: bytecode is read from the parent plugin classloader and
 *       redefined inside this loader so those classes bind directly against the external Druid
 *       AST classes without reflection.</li>
 *   <li>Everything else ({@link DruidEngine}, DTOs, {@code SqlDialect}, {@code SqlValidationRuleSet},
 *       JDK classes, logging facades): delegated to the parent classloader so types are identical
 *       across the classloader boundary.</li>
 * </ul>
 */
public final class DruidEngineClassLoader extends URLClassLoader {

    public static final String DRUID_PACKAGE_PREFIX = "com.alibaba.druid.";
    public static final String IMPL_PACKAGE_PREFIX =
        "com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl.";
    public static final String ENGINE_IMPL_CLASS = IMPL_PACKAGE_PREFIX + "DruidEngineImpl";

    private static final String DRUID_RESOURCE_PREFIX = "com/alibaba/druid/";
    private static final String DRUID_META_PREFIX = "META-INF/maven/com.alibaba/druid/";

    private final ClassLoader parentLoader;

    public DruidEngineClassLoader(@NotNull Path druidJar, @NotNull ClassLoader parentLoader) throws IOException {
        super(new URL[]{druidJar.toAbsolutePath().normalize().toUri().toURL()}, parentLoader);
        this.parentLoader = parentLoader;
    }

    /**
     * Instantiates an isolated {@link DruidEngine} backed by {@code druidJar} and verifies it
     * via {@link DruidEngine#smokeTest()}. On any failure, closes the created classloader before
     * rethrowing.
     */
    public static @NotNull LoadedExternalEngine loadAndVerify(@NotNull Path druidJar,
                                                              @NotNull ClassLoader parentLoader) throws Throwable {
        DruidEngineClassLoader loader = new DruidEngineClassLoader(druidJar, parentLoader);
        try {
            Class<?> implClass = Class.forName(ENGINE_IMPL_CLASS, true, loader);
            Object instance = implClass.getDeclaredConstructor().newInstance();
            if (!(instance instanceof DruidEngine engine)) {
                throw new IllegalStateException(
                    "Loaded DruidEngineImpl does not implement parent DruidEngine interface"
                );
            }
            engine.smokeTest();
            return new LoadedExternalEngine(engine, loader);
        } catch (Throwable ex) {
            try {
                loader.close();
            } catch (IOException ignored) {
            }
            throw ex;
        }
    }

    public record LoadedExternalEngine(@NotNull DruidEngine engine, @NotNull DruidEngineClassLoader classLoader) {
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }

            // 1. External Druid classes: strictly child-first, never fall back to bundled Druid
            if (name.startsWith(DRUID_PACKAGE_PREFIX)) {
                Class<?> found = findClass(name);
                if (resolve) {
                    resolveClass(found);
                }
                return found;
            }

            // 2. Bridge implementation classes: redefine parent bytecode inside this loader
            if (name.startsWith(IMPL_PACKAGE_PREFIX)) {
                Class<?> defined = defineBridgeClass(name);
                if (resolve) {
                    resolveClass(defined);
                }
                return defined;
            }

            // 3. Shared API, DTOs, JDK, and optional logging dependencies: delegate to parent
            return super.loadClass(name, resolve);
        }
    }

    @Override
    public URL getResource(String name) {
        if (isIsolatedResource(name)) {
            return findResource(name);
        }
        URL local = findResource(name);
        return local != null ? local : parentLoader.getResource(name);
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        if (isIsolatedResource(name)) {
            return findResources(name);
        }
        return super.getResources(name);
    }

    private static boolean isIsolatedResource(String name) {
        return name != null && (name.startsWith(DRUID_RESOURCE_PREFIX) || name.startsWith(DRUID_META_PREFIX));
    }

    private Class<?> defineBridgeClass(@NotNull String binaryName) throws ClassNotFoundException {
        String resourcePath = binaryName.replace('.', '/') + ".class";
        byte[] bytes;
        try (InputStream in = parentLoader.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new ClassNotFoundException("Bridge class resource not found: " + resourcePath);
            }
            bytes = readAllBytes(in);
        } catch (IOException ex) {
            throw new ClassNotFoundException("Failed to read bridge class resource: " + resourcePath, ex);
        }
        return defineClass(binaryName, bytes, 0, bytes.length);
    }

    private static byte[] readAllBytes(@NotNull InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
