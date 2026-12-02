/*
 * The MIT License
 *
 * Copyright 2014, 2015, 2016 Rui Martinho (rmartinho@gmail.com), António Braz (antoniocbraz@gmail.com)
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.poreid.cc;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Transporte HTTP por omissão contra um servidor HTTP local.
 */
public class RemoteAddressHttpTransportTest {

    @Test
    public void postsJsonAndReturnsCookie() throws Exception {
        final AtomicReference<String> body = new AtomicReference<>();
        final AtomicReference<String> headers = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/readaddressCC2/ecdh1", ex -> {
            try (InputStream in = ex.getRequestBody()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    b.write(buf, 0, n);
                }
                body.set(new String(b.toByteArray(), StandardCharsets.UTF_8));
            }
            headers.set(ex.getRequestMethod() + "|" + ex.getRequestHeaders().getFirst("Content-Type") + "|"
                    + ex.getRequestHeaders().getFirst("User-Agent") + "|" + ex.getRequestHeaders().getFirst("Cookie"));
            byte[] resp = "{\"ecdh_kifd\":\"04ab\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Set-Cookie", "JSESSIONID=s1; Path=/; Secure");
            ex.sendResponseHeaders(200, resp.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(resp);
            }
        });
        server.createContext("/erro", ex -> {
            byte[] resp = "{\"code\":1015}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(400, resp.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(resp);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            RemoteAddressTransport.Response r = RemoteAddress.DEFAULT_TRANSPORT.post(base + "/readaddressCC2/ecdh1", "{\"a\":\"ção\"}", "X=1", Proxy.NO_PROXY);
            assertEquals(200, r.getHttpCode());
            assertEquals("{\"ecdh_kifd\":\"04ab\"}", r.getBody());
            assertEquals("JSESSIONID=s1", r.getCookie());
            assertEquals("{\"a\":\"ção\"}", body.get());
            assertEquals("POST|application/json|PTeID Middleware v3|X=1", headers.get());

            RemoteAddressTransport.Response err = RemoteAddress.DEFAULT_TRANSPORT.post(base + "/erro", "{}", null, Proxy.NO_PROXY);
            assertEquals(400, err.getHttpCode());
            assertEquals("{\"code\":1015}", err.getBody());
            try {
                RemoteAddressReader.checkHttpError(err.getHttpCode(), err.getBody());
                fail();
            } catch (RemoteAddressException ex) {
                assertEquals(RemoteAddressException.Reason.INVALID_STATE, ex.getReason());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void connectionErrorIsReported() {
        try {
            RemoteAddress.DEFAULT_TRANSPORT.post("http://127.0.0.1:1/x", "{}", null, Proxy.NO_PROXY);
            fail();
        } catch (RemoteAddressException ex) {
            assertEquals(RemoteAddressException.Reason.CONNECTION_ERROR, ex.getReason());
        }
    }
}
