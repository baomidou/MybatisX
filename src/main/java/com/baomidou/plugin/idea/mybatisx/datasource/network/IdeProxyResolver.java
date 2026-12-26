package com.baomidou.plugin.idea.mybatisx.datasource.network;

import com.baomidou.plugin.idea.mybatisx.datasource.model.NetworkProxyConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.ProxyType;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * Resolves effective network proxy settings (SOCKS5, HTTP CONNECT, or IntelliJ IDE Proxy).
 * <p>
 * Uses IntelliJ's modern {@code ProxySettings} / {@code ProxyConfiguration} / {@code ProxyCredentialStore}
 * API via safe reflection (avoiding deprecated {@code HttpConfigurable}) with {@link ProxySelector} fallback.
 */
public final class IdeProxyResolver {

    private static final Logger LOG = Logger.getInstance(IdeProxyResolver.class);

    private IdeProxyResolver() {
    }

    public record ResolvedProxy(@NotNull ProxyType protocol,
                                @NotNull String host,
                                int port,
                                @Nullable String username,
                                @Nullable String password) {
        public boolean hasAuth() {
            return username != null && !username.isBlank();
        }
    }

    /**
     * Resolves the effective proxy for connecting to {@code targetHost:targetPort},
     * or returns {@code null} for a direct connection.
     */
    public static @Nullable ResolvedProxy resolve(@NotNull NetworkProxyConfig config,
                                                  @NotNull String targetHost,
                                                  int targetPort,
                                                  @Nullable String resolvedCustomPassword) {
        ProxyType type = config.getTypeOption();
        if (type == ProxyType.NONE) {
            return null;
        }
        if (type == ProxyType.SOCKS5 || type == ProxyType.HTTP) {
            String host = config.getHost();
            if (host.isBlank()) {
                return null;
            }
            String user = config.isAuthEnabled() && !config.getUsername().isBlank() ? config.getUsername() : null;
            String pass = config.isAuthEnabled() ? resolvedCustomPassword : null;
            return new ResolvedProxy(type, host, config.getPort(), user, pass);
        }
        if (type == ProxyType.IDE_PROXY) {
            return resolveIdeProxy(targetHost, targetPort);
        }
        return null;
    }

    private static @Nullable ResolvedProxy resolveIdeProxy(@NotNull String targetHost, int targetPort) {
        // 1. Try modern IntelliJ Platform 2024.2+ ProxySettings API
        try {
            Class<?> settingsClass = Class.forName("com.intellij.util.net.ProxySettings");
            Object settings = settingsClass.getMethod("getInstance").invoke(null);
            if (settings != null) {
                Object proxyConfig = settingsClass.getMethod("getProxyConfiguration").invoke(settings);
                if (proxyConfig != null && isStaticProxyConfig(proxyConfig)) {
                    String host = invokeString(proxyConfig, "getHost");
                    Integer port = invokeInt(proxyConfig, "getPort");
                    String exceptions = invokeString(proxyConfig, "getExceptions");
                    Object protocolObj = invokeObject(proxyConfig, "getProtocol");
                    if (host != null && !host.isBlank() && port != null && port > 0) {
                        if (matchesExceptions(targetHost, exceptions)) {
                            return null;
                        }
                        ProxyType proto = protocolObj != null
                            && protocolObj.toString().toUpperCase(Locale.ROOT).contains("SOCKS")
                            ? ProxyType.SOCKS5
                            : ProxyType.HTTP;
                        String[] creds = readIdeProxyCredentials(host, port);
                        return new ResolvedProxy(proto, host.trim(), port, creds[0], creds[1]);
                    }
                    return null;
                }
            }
        } catch (Throwable ex) {
            LOG.debug("Modern ProxySettings lookup skipped, falling back to ProxySelector", ex);
        }

        // 2. Fallback to JVM / IDE default ProxySelector (handles PAC & system proxy)
        try {
            ProxySelector selector = ProxySelector.getDefault();
            if (selector != null) {
                URI uri = URI.create("socket://" + targetHost + ":" + Math.max(1, targetPort));
                List<Proxy> proxies = selector.select(uri);
                if (proxies != null) {
                    for (Proxy p : proxies) {
                        if (p == null || p.type() == Proxy.Type.DIRECT) {
                            continue;
                        }
                        if (p.address() instanceof InetSocketAddress addr) {
                            String host = addr.getHostString();
                            int port = addr.getPort();
                            if (host != null && !host.isBlank() && port > 0) {
                                ProxyType proto = p.type() == Proxy.Type.SOCKS ? ProxyType.SOCKS5 : ProxyType.HTTP;
                                String[] creds = readIdeProxyCredentials(host, port);
                                return new ResolvedProxy(proto, host, port, creds[0], creds[1]);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ex) {
            LOG.debug("ProxySelector lookup failed", ex);
        }
        return null;
    }

    private static boolean isStaticProxyConfig(@NotNull Object proxyConfig) {
        String name = proxyConfig.getClass().getName();
        if (name.contains("StaticProxyConfiguration")) {
            return true;
        }
        for (Class<?> iface : proxyConfig.getClass().getInterfaces()) {
            if (iface.getName().contains("StaticProxyConfiguration")) {
                return true;
            }
        }
        return false;
    }

    private static String @NotNull [] readIdeProxyCredentials(@NotNull String host, int port) {
        try {
            Class<?> storeClass = Class.forName("com.intellij.util.net.ProxyCredentialStore");
            Object store = storeClass.getMethod("getInstance").invoke(null);
            if (store == null) {
                return new String[]{null, null};
            }
            Object creds = storeClass.getMethod("getCredentials", String.class, int.class).invoke(store, host, port);
            if (creds == null) {
                return new String[]{null, null};
            }
            String user = invokeString(creds, "getUserName");
            String pass = invokeString(creds, "getPasswordAsString");
            if (pass == null) {
                Object rawPass = invokeObject(creds, "getPassword");
                if (rawPass instanceof char[] chars) {
                    pass = new String(chars);
                } else if (rawPass instanceof CharSequence seq) {
                    pass = seq.toString();
                }
            }
            return new String[]{
                (user == null || user.isBlank()) ? null : user,
                (pass == null || pass.isEmpty()) ? null : pass
            };
        } catch (Throwable ignored) {
            return new String[]{null, null};
        }
    }

    static boolean matchesExceptions(@NotNull String targetHost, @Nullable String exceptions) {
        if (exceptions == null || exceptions.isBlank()) {
            return false;
        }
        String host = targetHost.trim().toLowerCase(Locale.ROOT);
        for (String rawPattern : exceptions.split("[,;|\\s]+")) {
            String pattern = rawPattern.trim().toLowerCase(Locale.ROOT);
            if (pattern.isEmpty()) {
                continue;
            }
            if (pattern.equals(host)) {
                return true;
            }
            if (pattern.startsWith("*.")) {
                String suffix = pattern.substring(1);
                if (host.endsWith(suffix) || host.equals(pattern.substring(2))) {
                    return true;
                }
            } else if (pattern.contains("*")) {
                String regex = pattern
                    .replace(".", "\\.")
                    .replace("*", ".*");
                if (host.matches(regex)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @Nullable Object invokeObject(@NotNull Object target, @NotNull String methodName) {
        try {
            Method m = target.getClass().getMethod(methodName);
            m.setAccessible(true);
            return m.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable String invokeString(@NotNull Object target, @NotNull String methodName) {
        Object val = invokeObject(target, methodName);
        return val instanceof String s ? s : null;
    }

    private static @Nullable Integer invokeInt(@NotNull Object target, @NotNull String methodName) {
        Object val = invokeObject(target, methodName);
        return val instanceof Number n ? n.intValue() : null;
    }
}
