package com.gathin.glasscar;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.Test;

public class TileHttpTest {

    private static InputStream stream(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    public void readsBodyByContentLength() throws IOException {
        InputStream in = stream("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nETag: \"abc\"\r\nContent-Length: 4\r\n\r\nPNG!"
                + "HTTP/1.1 304 Not Modified\r\nETag: \"abc\"\r\n\r\n");
        TileHttp.Response r = TileHttp.read(in);
        assertEquals(200, r.code);
        assertEquals("\"abc\"", r.header("etag"));
        assertArrayEquals("PNG!".getBytes(StandardCharsets.ISO_8859_1), r.body);
        // The same connection carries on: the next answer starts right after the body.
        TileHttp.Response next = TileHttp.read(in);
        assertEquals(304, next.code);
        assertEquals(0, next.body.length);
    }

    @Test
    public void readsChunkedBody() throws IOException {
        TileHttp.Response r = TileHttp.read(stream(
                "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n2;x=y\r\nde\r\n0\r\n\r\n"));
        assertArrayEquals("abcde".getBytes(StandardCharsets.ISO_8859_1), r.body);
    }

    @Test
    public void blockedHeaderIsSeen() throws IOException {
        TileHttp.Response r = TileHttp.read(stream(
                "HTTP/1.1 200 OK\r\nX-Blocked: Access denied.\r\nContent-Length: 0\r\n\r\n"));
        assertEquals("Access denied.", r.header("X-Blocked"));
        assertNull(r.header("ETag"));
    }

    @Test
    public void bodyToTheEndClosesTheConnection() throws IOException {
        TileHttp.Response r = TileHttp.read(stream("HTTP/1.0 200 OK\r\n\r\nall of it"));
        assertEquals("close", r.header("Connection"));
        assertEquals(9, r.body.length);
    }

    @Test(expected = IOException.class)
    public void cutShortIsAnError() throws IOException {
        TileHttp.read(stream("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nshort"));
    }

    @Test(expected = IOException.class)
    public void notHttpIsAnError() throws IOException {
        TileHttp.read(stream("SSH-2.0-OpenSSH\r\n\r\n"));
    }

    @Test
    public void ipv4ComesFirst() throws IOException {
        InetAddress v6a = InetAddress.getByName("2a04:4e42:200::347");
        InetAddress v4a = InetAddress.getByName("151.101.129.91");
        InetAddress v6b = InetAddress.getByName("2a04:4e42:600::347");
        InetAddress v4b = InetAddress.getByName("151.101.65.91");
        List<InetAddress> order = TileHttp.ipv4First(new InetAddress[] {v6a, v4a, v6b, v4b});
        assertEquals(List.of(v4a, v4b, v6a, v6b), order);
        assertTrue(order.get(0) instanceof Inet4Address);
    }
}
