package com.baomidou.plugin.idea.mybatisx.datasource;

import com.baomidou.plugin.idea.mybatisx.datasource.model.ProxyType;
import com.baomidou.plugin.idea.mybatisx.datasource.network.IdeProxyResolver.ResolvedProxy;
import com.baomidou.plugin.idea.mybatisx.datasource.network.LocalProxyRelay;
import org.junit.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * End-to-end loopback tests for {@link LocalProxyRelay} covering SOCKS5 (No-Auth &amp; RFC 1929
 * username/password auth) and HTTP CONNECT proxy tunneling without external network access.
 */
public class LocalProxyRelayTest {

    @Test
    public void testSocks5WithUsernamePasswordAuthentication() throws Exception {
        try (ServerSocket echoServer = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
             ServerSocket mockProxy = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            startEchoThread(echoServer);
            startMockSocks5Proxy(mockProxy, "proxyUser", "proxyPass");

            ResolvedProxy proxy = new ResolvedProxy(
                ProxyType.SOCKS5, "127.0.0.1", mockProxy.getLocalPort(), "proxyUser", "proxyPass"
            );
            try (LocalProxyRelay relay = new LocalProxyRelay(proxy, "127.0.0.1", echoServer.getLocalPort(), 3000)) {
                relay.verifyUpstreamReachable();
                String echoed = sendAndReceive("127.0.0.1", relay.getLocalPort(), "HELLO-SOCKS5\n");
                assertEquals("HELLO-SOCKS5\n", echoed);
            }
        }
    }

    @Test
    public void testSocks5RejectsWrongPassword() throws Exception {
        try (ServerSocket echoServer = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
             ServerSocket mockProxy = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            startEchoThread(echoServer);
            startMockSocks5Proxy(mockProxy, "proxyUser", "expectedPass");

            ResolvedProxy badProxy = new ResolvedProxy(
                ProxyType.SOCKS5, "127.0.0.1", mockProxy.getLocalPort(), "proxyUser", "wrongPass"
            );
            try (LocalProxyRelay relay = new LocalProxyRelay(badProxy, "127.0.0.1", echoServer.getLocalPort(), 3000)) {
                try {
                    relay.verifyUpstreamReachable();
                    fail("Expected SOCKS5 authentication failure");
                } catch (IOException expected) {
                    // expected
                }
            }
        }
    }

    @Test
    public void testHttpConnectProxyWithBasicAuth() throws Exception {
        try (ServerSocket echoServer = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
             ServerSocket mockProxy = new ServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            startEchoThread(echoServer);
            startMockHttpConnectProxy(mockProxy, "corpUser", "corpSecret");

            ResolvedProxy proxy = new ResolvedProxy(
                ProxyType.HTTP, "127.0.0.1", mockProxy.getLocalPort(), "corpUser", "corpSecret"
            );
            try (LocalProxyRelay relay = new LocalProxyRelay(proxy, "127.0.0.1", echoServer.getLocalPort(), 3000)) {
                relay.verifyUpstreamReachable();
                String echoed = sendAndReceive("127.0.0.1", relay.getLocalPort(), "HELLO-HTTP-CONNECT\n");
                assertEquals("HELLO-HTTP-CONNECT\n", echoed);
            }
        }
    }

    private static String sendAndReceive(String host, int port, String payload) throws IOException {
        try (Socket client = new Socket(host, port)) {
            client.setSoTimeout(3000);
            OutputStream out = client.getOutputStream();
            out.write(payload.getBytes(StandardCharsets.UTF_8));
            out.flush();
            client.shutdownOutput();
            return new String(client.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void startEchoThread(ServerSocket server) {
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Thread worker = new Thread(() -> {
                        try (Socket sock = s) {
                            byte[] buf = new byte[1024];
                            int n;
                            while ((n = sock.getInputStream().read(buf)) != -1) {
                                sock.getOutputStream().write(buf, 0, n);
                                sock.getOutputStream().flush();
                            }
                        } catch (IOException ignored) {
                        }
                    });
                    worker.setDaemon(true);
                    worker.start();
                } catch (IOException ignored) {
                    break;
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void startMockSocks5Proxy(ServerSocket proxyServer, String expectedUser, String expectedPass) {
        Thread t = new Thread(() -> {
            while (!proxyServer.isClosed()) {
                try {
                    Socket client = proxyServer.accept();
                    Thread worker = new Thread(() -> {
                        try (Socket c = client) {
                            DataInputStream in = new DataInputStream(c.getInputStream());
                            OutputStream out = c.getOutputStream();
                            int ver = in.readUnsignedByte();
                            int nMethods = in.readUnsignedByte();
                            in.readFully(new byte[nMethods]);
                            if (ver != 0x05) return;

                            // Require username/password auth (0x02)
                            out.write(new byte[]{0x05, 0x02});
                            out.flush();

                            int authVer = in.readUnsignedByte();
                            int ulen = in.readUnsignedByte();
                            byte[] uBytes = new byte[ulen];
                            in.readFully(uBytes);
                            int plen = in.readUnsignedByte();
                            byte[] pBytes = new byte[plen];
                            in.readFully(pBytes);
                            String u = new String(uBytes, StandardCharsets.UTF_8);
                            String p = new String(pBytes, StandardCharsets.UTF_8);
                            if (authVer != 0x01 || !expectedUser.equals(u) || !expectedPass.equals(p)) {
                                out.write(new byte[]{0x01, 0x01});
                                out.flush();
                                return;
                            }
                            out.write(new byte[]{0x01, 0x00});
                            out.flush();

                            // CONNECT request
                            in.readUnsignedByte(); // ver
                            in.readUnsignedByte(); // cmd
                            in.readUnsignedByte(); // rsv
                            int atyp = in.readUnsignedByte();
                            String targetHost;
                            if (atyp == 0x03) {
                                int len = in.readUnsignedByte();
                                byte[] h = new byte[len];
                                in.readFully(h);
                                targetHost = new String(h, StandardCharsets.UTF_8);
                            } else {
                                return;
                            }
                            int targetPort = in.readUnsignedShort();

                            try (Socket upstream = new Socket(targetHost, targetPort)) {
                                out.write(new byte[]{0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, 0, 0});
                                out.flush();
                                bridgeSockets(c, upstream);
                            }
                        } catch (IOException ignored) {
                        }
                    });
                    worker.setDaemon(true);
                    worker.start();
                } catch (IOException ignored) {
                    break;
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void startMockHttpConnectProxy(ServerSocket proxyServer, String expectedUser, String expectedPass) {
        String expectedAuth = "Basic " + Base64.getEncoder().encodeToString(
            (expectedUser + ":" + expectedPass).getBytes(StandardCharsets.UTF_8)
        );
        Thread t = new Thread(() -> {
            while (!proxyServer.isClosed()) {
                try {
                    Socket client = proxyServer.accept();
                    Thread worker = new Thread(() -> {
                        try (Socket c = client) {
                            InputStream in = c.getInputStream();
                            OutputStream out = c.getOutputStream();
                            String firstLine = readLine(in);
                            if (firstLine == null || !firstLine.startsWith("CONNECT ")) return;
                            String hostPort = firstLine.split("\\s+")[1];
                            int colon = hostPort.lastIndexOf(':');
                            String targetHost = hostPort.substring(0, colon);
                            int targetPort = Integer.parseInt(hostPort.substring(colon + 1));

                            String authHeader = null;
                            String line;
                            while ((line = readLine(in)) != null && !line.isEmpty()) {
                                if (line.toLowerCase().startsWith("proxy-authorization:")) {
                                    authHeader = line.substring("proxy-authorization:".length()).trim();
                                }
                            }
                            if (!expectedAuth.equals(authHeader)) {
                                out.write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                                out.flush();
                                return;
                            }
                            try (Socket upstream = new Socket(targetHost, targetPort)) {
                                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                                out.flush();
                                bridgeSockets(c, upstream);
                            }
                        } catch (IOException ignored) {
                        }
                    });
                    worker.setDaemon(true);
                    worker.start();
                } catch (IOException ignored) {
                    break;
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\r') {
                    sb.setLength(sb.length() - 1);
                }
                return sb.toString();
            }
            sb.append((char) b);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static void bridgeSockets(Socket a, Socket b) {
        Thread forward = new Thread(() -> pipeQuiet(a, b));
        forward.setDaemon(true);
        forward.start();
        pipeQuiet(b, a);
        try {
            forward.join(1000L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static void pipeQuiet(Socket from, Socket to) {
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = from.getInputStream().read(buf)) != -1) {
                to.getOutputStream().write(buf, 0, n);
                to.getOutputStream().flush();
            }
            to.shutdownOutput();
        } catch (IOException ignored) {
        }
    }
}
