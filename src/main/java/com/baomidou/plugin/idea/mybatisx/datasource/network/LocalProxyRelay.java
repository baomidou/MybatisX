package com.baomidou.plugin.idea.mybatisx.datasource.network;

import com.baomidou.plugin.idea.mybatisx.datasource.model.ProxyType;
import com.baomidou.plugin.idea.mybatisx.datasource.network.IdeProxyResolver.ResolvedProxy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight, driver-agnostic local TCP relay ({@code 127.0.0.1:<ephemeralPort>}) that tunnels
 * JDBC traffic through a SOCKS5 (RFC 1928 / RFC 1929) or HTTP CONNECT proxy without mutating
 * any global JVM proxy system properties or {@code java.net.Authenticator}.
 */
public final class LocalProxyRelay implements AutoCloseable {

    private static final int BUFFER_SIZE = 16 * 1024;

    private final ResolvedProxy proxy;
    private final String targetHost;
    private final int targetPort;
    private final int connectTimeoutMs;
    private final ServerSocket serverSocket;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Set<Socket> activeSockets = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Thread acceptThread;

    public LocalProxyRelay(@NotNull ResolvedProxy proxy,
                           @NotNull String targetHost,
                           int targetPort,
                           int connectTimeoutMs) throws IOException {
        if (proxy.protocol() != ProxyType.SOCKS5 && proxy.protocol() != ProxyType.HTTP) {
            throw new IllegalArgumentException("Unsupported proxy protocol: " + proxy.protocol());
        }
        this.proxy = proxy;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.connectTimeoutMs = Math.max(1000, connectTimeoutMs);
        this.serverSocket = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
        this.acceptThread = new Thread(this::acceptLoop, "MyBatisX-ProxyRelay-" + serverSocket.getLocalPort());
        this.acceptThread.setDaemon(true);
        this.acceptThread.start();
    }

    public int getLocalPort() {
        return serverSocket.getLocalPort();
    }

    public @NotNull String getLocalHost() {
        return "127.0.0.1";
    }

    /**
     * Performs a fast pre-flight handshake check through the proxy to verify reachability
     * before returning the relay endpoint.
     */
    public void verifyUpstreamReachable() throws IOException {
        try (Socket upstream = openUpstreamThroughProxy()) {
            // Handshake succeeded and remote TCP connection established
        }
    }

    private void acceptLoop() {
        while (!closed.get()) {
            try {
                Socket client = serverSocket.accept();
                if (closed.get()) {
                    closeQuietly(client);
                    break;
                }
                client.setTcpNoDelay(true);
                activeSockets.add(client);
                Thread handler = new Thread(() -> handleClient(client), "MyBatisX-ProxyConn-" + client.getPort());
                handler.setDaemon(true);
                handler.start();
            } catch (IOException ex) {
                if (closed.get()) {
                    break;
                }
            }
        }
    }

    private void handleClient(@NotNull Socket client) {
        Socket upstream = null;
        try {
            upstream = openUpstreamThroughProxy();
            upstream.setTcpNoDelay(true);
            activeSockets.add(upstream);

            final Socket upRef = upstream;
            Thread upToClient = new Thread(() -> pipe(upRef, client), "MyBatisX-ProxyPipe-In-" + client.getPort());
            upToClient.setDaemon(true);
            upToClient.start();

            pipe(client, upRef);
            try {
                upToClient.join(2000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        } catch (IOException ignored) {
            // Client JDBC driver will observe connection reset/close
        } finally {
            activeSockets.remove(client);
            closeQuietly(client);
            if (upstream != null) {
                activeSockets.remove(upstream);
                closeQuietly(upstream);
            }
        }
    }

    private @NotNull Socket openUpstreamThroughProxy() throws IOException {
        Socket sock = new Socket();
        boolean ok = false;
        try {
            sock.connect(new InetSocketAddress(proxy.host(), proxy.port()), connectTimeoutMs);
            sock.setSoTimeout(connectTimeoutMs);
            if (proxy.protocol() == ProxyType.SOCKS5) {
                performSocks5Handshake(sock, targetHost, targetPort, proxy.username(), proxy.password());
            } else {
                performHttpConnectHandshake(sock, targetHost, targetPort, proxy.username(), proxy.password());
            }
            sock.setSoTimeout(0);
            ok = true;
            return sock;
        } finally {
            if (!ok) {
                closeQuietly(sock);
            }
        }
    }

    private static void performSocks5Handshake(@NotNull Socket sock,
                                               @NotNull String targetHost,
                                               int targetPort,
                                               @Nullable String username,
                                               @Nullable String password) throws IOException {
        InputStream in = sock.getInputStream();
        OutputStream out = sock.getOutputStream();
        DataInputStream dis = new DataInputStream(in);

        boolean hasAuth = username != null && !username.isEmpty();
        if (hasAuth) {
            out.write(new byte[]{0x05, 0x02, 0x00, 0x02});
        } else {
            out.write(new byte[]{0x05, 0x01, 0x00});
        }
        out.flush();

        int ver = dis.readUnsignedByte();
        int method = dis.readUnsignedByte();
        if (ver != 0x05) {
            throw new IOException("Invalid SOCKS5 server version: " + ver);
        }
        if (method == 0xFF) {
            throw new IOException("SOCKS5 proxy rejected authentication methods");
        }
        if (method == 0x02) {
            if (!hasAuth) {
                throw new IOException("SOCKS5 proxy requires username/password authentication");
            }
            byte[] userBytes = username.getBytes(StandardCharsets.UTF_8);
            byte[] passBytes = (password == null ? "" : password).getBytes(StandardCharsets.UTF_8);
            if (userBytes.length > 255 || passBytes.length > 255) {
                throw new IOException("SOCKS5 credentials exceed 255-byte protocol limit");
            }
            ByteArrayOutputStream authBuf = new ByteArrayOutputStream(3 + userBytes.length + passBytes.length);
            authBuf.write(0x01);
            authBuf.write(userBytes.length);
            authBuf.write(userBytes);
            authBuf.write(passBytes.length);
            authBuf.write(passBytes);
            out.write(authBuf.toByteArray());
            out.flush();

            int authVer = dis.readUnsignedByte();
            int authStatus = dis.readUnsignedByte();
            if (authVer != 0x01 || authStatus != 0x00) {
                throw new IOException("SOCKS5 proxy authentication failed (status=" + authStatus + ")");
            }
        } else if (method != 0x00) {
            throw new IOException("Unsupported SOCKS5 authentication method: " + method);
        }

        // CONNECT request with remote domain name resolution (ATYP = 0x03)
        byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
        if (hostBytes.length == 0 || hostBytes.length > 255) {
            throw new IOException("Invalid target host for SOCKS5 CONNECT: " + targetHost);
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream(7 + hostBytes.length);
        req.write(0x05); // VER
        req.write(0x01); // CMD = CONNECT
        req.write(0x00); // RSV
        req.write(0x03); // ATYP = DOMAINNAME
        req.write(hostBytes.length);
        req.write(hostBytes);
        req.write((targetPort >> 8) & 0xFF);
        req.write(targetPort & 0xFF);
        out.write(req.toByteArray());
        out.flush();

        int repVer = dis.readUnsignedByte();
        int repCode = dis.readUnsignedByte();
        dis.readUnsignedByte(); // RSV
        int atyp = dis.readUnsignedByte();
        if (repVer != 0x05) {
            throw new IOException("Invalid SOCKS5 reply version: " + repVer);
        }
        if (repCode != 0x00) {
            throw new IOException("SOCKS5 CONNECT failed: " + describeSocks5Error(repCode));
        }
        // Drain BND.ADDR + BND.PORT
        switch (atyp) {
            case 0x01 -> dis.readFully(new byte[4]);
            case 0x03 -> {
                int len = dis.readUnsignedByte();
                dis.readFully(new byte[len]);
            }
            case 0x04 -> dis.readFully(new byte[16]);
            default -> throw new IOException("Unknown SOCKS5 reply address type: " + atyp);
        }
        dis.readFully(new byte[2]);
    }

    private static @NotNull String describeSocks5Error(int code) {
        return switch (code) {
            case 0x01 -> "General SOCKS server failure";
            case 0x02 -> "Connection not allowed by ruleset";
            case 0x03 -> "Network unreachable";
            case 0x04 -> "Host unreachable";
            case 0x05 -> "Connection refused";
            case 0x06 -> "TTL expired";
            case 0x07 -> "Command not supported";
            case 0x08 -> "Address type not supported";
            default -> "Error code 0x" + Integer.toHexString(code);
        };
    }

    private static void performHttpConnectHandshake(@NotNull Socket sock,
                                                    @NotNull String targetHost,
                                                    int targetPort,
                                                    @Nullable String username,
                                                    @Nullable String password) throws IOException {
        OutputStream out = sock.getOutputStream();
        String hostPort = targetHost.contains(":") && !targetHost.startsWith("[")
            ? "[" + targetHost + "]:" + targetPort
            : targetHost + ":" + targetPort;
        StringBuilder req = new StringBuilder();
        req.append("CONNECT ").append(hostPort).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(hostPort).append("\r\n");
        req.append("Proxy-Connection: Keep-Alive\r\n");
        if (username != null && !username.isEmpty()) {
            String token = Base64.getEncoder().encodeToString(
                (username + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8)
            );
            req.append("Proxy-Authorization: Basic ").append(token).append("\r\n");
        }
        req.append("\r\n");
        out.write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.flush();

        // Read HTTP response headers byte-by-byte without over-reading binary DB traffic
        InputStream in = sock.getInputStream();
        String statusLine = readHeaderLine(in);
        if (statusLine == null || statusLine.isEmpty()) {
            throw new IOException("HTTP proxy closed connection without response");
        }
        String[] parts = statusLine.split("\\s+", 3);
        int statusCode = -1;
        if (parts.length >= 2) {
            try {
                statusCode = Integer.parseInt(parts[1]);
            } catch (NumberFormatException ignored) {
            }
        }
        // Drain remaining headers until empty line
        String line;
        int headerCount = 0;
        while ((line = readHeaderLine(in)) != null && !line.isEmpty()) {
            if (++headerCount > 128) {
                throw new IOException("HTTP proxy sent too many response headers");
            }
        }
        if (statusCode < 200 || statusCode >= 300) {
            throw new IOException("HTTP proxy CONNECT failed: " + statusLine);
        }
    }

    private static @Nullable String readHeaderLine(@NotNull InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(64);
        int prev = -1;
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                byte[] bytes = buf.toByteArray();
                int len = bytes.length;
                if (len > 0 && prev == '\r') {
                    len--;
                }
                return new String(bytes, 0, len, StandardCharsets.ISO_8859_1);
            }
            buf.write(b);
            prev = b;
            if (buf.size() > 8192) {
                throw new IOException("HTTP proxy response header line too long");
            }
        }
        if (buf.size() == 0) {
            return null;
        }
        return buf.toString(StandardCharsets.ISO_8859_1);
    }

    private static void pipe(@NotNull Socket source, @NotNull Socket dest) {
        byte[] buffer = new byte[BUFFER_SIZE];
        try {
            InputStream in = new BufferedInputStream(source.getInputStream(), BUFFER_SIZE);
            OutputStream out = dest.getOutputStream();
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                out.flush();
            }
            try {
                dest.shutdownOutput();
            } catch (IOException ignored) {
            }
        } catch (IOException ignored) {
        }
    }

    private static void closeQuietly(@Nullable Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            serverSocket.close();
        } catch (IOException ignored) {
        }
        for (Socket s : activeSockets) {
            closeQuietly(s);
        }
        activeSockets.clear();
        acceptThread.interrupt();
    }
}
