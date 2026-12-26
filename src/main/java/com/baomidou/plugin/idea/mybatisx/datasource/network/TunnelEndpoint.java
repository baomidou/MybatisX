package com.baomidou.plugin.idea.mybatisx.datasource.network;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Represents an active network endpoint for a JDBC connection — either direct,
 * through an SSH local port-forwarding tunnel, or through a local SOCKS5/HTTP proxy relay.
 */
public final class TunnelEndpoint implements AutoCloseable {

    private final String effectiveHost;
    private final int effectivePort;
    private final boolean tunneled;
    private final @Nullable Runnable closeAction;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private TunnelEndpoint(@NotNull String effectiveHost,
                           int effectivePort,
                           boolean tunneled,
                           @Nullable Runnable closeAction) {
        this.effectiveHost = effectiveHost;
        this.effectivePort = effectivePort;
        this.tunneled = tunneled;
        this.closeAction = closeAction;
    }

    public static @NotNull TunnelEndpoint direct(@NotNull String host, int port) {
        return new TunnelEndpoint(host, port, false, null);
    }

    public static @NotNull TunnelEndpoint tunneled(@NotNull String localHost,
                                                   int localPort,
                                                   @Nullable Runnable closeAction) {
        return new TunnelEndpoint(localHost, localPort, true, closeAction);
    }

    public @NotNull String getEffectiveHost() {
        return effectiveHost;
    }

    public int getEffectivePort() {
        return effectivePort;
    }

    public boolean isTunneled() {
        return tunneled;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && closeAction != null) {
            closeAction.run();
        }
    }
}
