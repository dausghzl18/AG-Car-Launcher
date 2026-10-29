package com.gathin.glasscar;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * HTTPS GETs for the map tiles that try the server's IPv4 addresses before its IPv6 ones. Car head units are often
 * on a phone's hotspot or a SIM that hands out IPv6 that goes nowhere: Android's own HttpURLConnection then waits on
 * the IPv6 address and fails, while Google Maps (and the IPv4-only weather server) work. The tile servers have both.
 *
 * Certificates are checked as any HTTPS connection's are, and the name on them with the system's own verifier. One
 * connection per download thread is kept open between tiles, so each tile is not a new handshake. Plain Java, so
 * the response reading is tested on the JVM.
 */
final class TileHttp {

    static final class Response {
        final int code;
        private final Map<String, String> headers;
        final byte[] body;

        Response(int code, Map<String, String> headers, byte[] body) {
            this.code = code;
            this.headers = headers;
            this.body = body;
        }

        /** A header's value, its name in any case; null if it isn't there. */
        String header(String name) {
            return headers.get(name.toLowerCase(Locale.US));
        }
    }

    /** No tile is anywhere near this; a bigger answer is not a tile. */
    private static final int MAX_BODY = 2 << 20;

    private final HostnameVerifier verifier;
    private final int connectMs, readMs;
    private final ThreadLocal<Conn> open = new ThreadLocal<>();
    private final Set<Conn> all = Collections.synchronizedSet(new HashSet<>());
    /** The address the last tile came from, for Map info. */
    private volatile String lastAddress = "";

    TileHttp(HostnameVerifier verifier, int connectMs, int readMs) {
        this.verifier = verifier;
        this.connectMs = connectMs;
        this.readMs = readMs;
    }

    String lastAddress() {
        return lastAddress;
    }

    Response get(String url, Map<String, String> headers) throws IOException {
        URI uri = URI.create(url);
        String host = uri.getHost();
        if (!"https".equals(uri.getScheme()) || host == null) throw new IOException("not an https address: " + url);
        int port = uri.getPort() < 0 ? 443 : uri.getPort();
        String path = uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        Conn c = open.get();
        if (c != null && !(c.host.equals(host) && c.port == port)) {
            drop(c);
            c = null;
        }
        if (c != null) {
            // An open connection the server may have closed while idle: once more on a new one if so.
            try {
                return exchange(c, host, path, headers);
            } catch (IOException e) {
                drop(c);
            }
        }
        c = connect(host, port);
        try {
            return exchange(c, host, path, headers);
        } catch (IOException e) {
            drop(c);
            throw e;
        }
    }

    /** Closes every open connection: the map has gone. */
    void closeAll() {
        synchronized (all) {
            for (Conn c : all) c.close();
            all.clear();
        }
    }

    private Response exchange(Conn c, String host, String path, Map<String, String> headers) throws IOException {
        StringBuilder req = new StringBuilder("GET ").append(path).append(" HTTP/1.1\r\nHost: ").append(host)
                .append("\r\nConnection: keep-alive\r\n");
        for (Map.Entry<String, String> h : headers.entrySet()) {
            req.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
        }
        req.append("\r\n");
        c.out.write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
        c.out.flush();
        Response r = read(c.in);
        String connection = r.header("Connection");
        if (connection != null && connection.toLowerCase(Locale.US).contains("close")) drop(c);
        else open.set(c);
        return r;
    }

    /** The server's addresses, IPv4 first, each tried in turn until one connects. */
    private Conn connect(String host, int port) throws IOException {
        List<InetAddress> addresses = ipv4First(InetAddress.getAllByName(host));
        StringBuilder failures = new StringBuilder();
        for (InetAddress a : addresses) {
            Socket raw = new Socket();
            try {
                raw.connect(new InetSocketAddress(a, port), connectMs);
                raw.setSoTimeout(readMs);
                SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(raw, host, port, true); // the host name is sent for SNI
                SSLParameters p = s.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                s.setSSLParameters(p);
                s.startHandshake();
                if (!verifier.verify(host, s.getSession())) {
                    s.close();
                    throw new SSLPeerUnverifiedException("certificate is not for " + host);
                }
                Conn c = new Conn(host, port, s);
                all.add(c);
                lastAddress = a.getHostAddress();
                return c;
            } catch (javax.net.ssl.SSLException e) {
                closeQuietly(raw);
                throw e; // reached the server, the connection itself is refused: another address won't do better
            } catch (IOException e) {
                closeQuietly(raw);
                if (failures.length() > 0) failures.append("; ");
                failures.append(a.getHostAddress()).append(": ").append(e.getClass().getSimpleName());
                if (e.getMessage() != null) failures.append(' ').append(e.getMessage());
            }
        }
        throw new ConnectException("could not connect to " + host + " (" + failures + ")");
    }

    static List<InetAddress> ipv4First(InetAddress[] found) {
        List<InetAddress> v4 = new ArrayList<>(), v6 = new ArrayList<>();
        for (InetAddress a : found) (a instanceof Inet4Address ? v4 : v6).add(a);
        v4.addAll(v6);
        return v4;
    }

    // ---- Reading a response ----

    static Response read(InputStream in) throws IOException {
        String status = line(in);
        if (status == null) throw new IOException("connection closed");
        String[] parts = status.split(" ", 3);
        if (parts.length < 2 || !parts[0].startsWith("HTTP/")) throw new IOException("not HTTP: " + status);
        int code;
        try {
            code = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            throw new IOException("not HTTP: " + status);
        }
        Map<String, String> headers = new HashMap<>();
        for (String h; (h = line(in)) != null && !h.isEmpty(); ) {
            int colon = h.indexOf(':');
            if (colon > 0) headers.put(h.substring(0, colon).trim().toLowerCase(Locale.US), h.substring(colon + 1).trim());
        }
        byte[] body;
        String length = headers.get("content-length");
        if (code / 100 == 1 || code == 204 || code == 304) {
            body = new byte[0];
        } else if ("chunked".equalsIgnoreCase(headers.get("transfer-encoding"))) {
            body = chunked(in);
        } else if (length != null) {
            long n;
            try {
                n = Long.parseLong(length);
            } catch (NumberFormatException e) {
                throw new IOException("bad Content-Length: " + length);
            }
            if (n < 0 || n > MAX_BODY) throw new IOException("answer too big: " + n);
            body = exactly(in, (int) n);
        } else {
            body = toEnd(in);
            headers.put("connection", "close"); // its end was the connection's
        }
        return new Response(code, headers, body);
    }

    private static byte[] chunked(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            String size = line(in);
            if (size == null) throw new IOException("connection closed in a chunk");
            int semi = size.indexOf(';');
            int n;
            try {
                n = Integer.parseInt((semi < 0 ? size : size.substring(0, semi)).trim(), 16);
            } catch (NumberFormatException e) {
                throw new IOException("bad chunk size: " + size);
            }
            if (n < 0 || out.size() + n > MAX_BODY) throw new IOException("answer too big");
            if (n == 0) break;
            out.write(exactly(in, n));
            line(in); // the CRLF after each chunk
        }
        for (String t; (t = line(in)) != null && !t.isEmpty(); ) {
            // trailers: none are used
        }
        return out.toByteArray();
    }

    private static byte[] exactly(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        for (int at = 0; at < n; ) {
            int r = in.read(b, at, n - at);
            if (r < 0) throw new IOException("connection closed after " + at + " of " + n + " bytes");
            at += r;
        }
        return b;
    }

    private static byte[] toEnd(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int r; (r = in.read(buf)) > 0; ) {
            out.write(buf, 0, r);
            if (out.size() > MAX_BODY) throw new IOException("answer too big");
        }
        return out.toByteArray();
    }

    /** A line without its CRLF, or null at the end of the stream. */
    private static String line(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        for (int b; (b = in.read()) >= 0; ) {
            if (b == '\n') {
                int end = s.length();
                if (end > 0 && s.charAt(end - 1) == '\r') s.setLength(end - 1);
                return s.toString();
            }
            if (s.length() > 8192) throw new IOException("header line too long");
            s.append((char) b);
        }
        return s.length() == 0 ? null : s.toString();
    }

    private void drop(Conn c) {
        if (open.get() == c) open.remove();
        all.remove(c);
        c.close();
    }

    private static void closeQuietly(Closeable c) {
        try {
            c.close();
        } catch (IOException e) {
            // closing what failed: nothing more to do
        }
    }

    private static final class Conn {
        final String host;
        final int port;
        final SSLSocket socket;
        final InputStream in;
        final OutputStream out;

        Conn(String host, int port, SSLSocket socket) throws IOException {
            this.host = host;
            this.port = port;
            this.socket = socket;
            in = new BufferedInputStream(socket.getInputStream(), 16 * 1024);
            out = socket.getOutputStream();
        }

        void close() {
            closeQuietly(socket);
        }
    }
}
