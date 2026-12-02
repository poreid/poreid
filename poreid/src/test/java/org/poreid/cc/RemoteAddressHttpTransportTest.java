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

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Transporte HTTP por omissão contra um servidor HTTP local mínimo (apenas API standard do Java).
 */
public class RemoteAddressHttpTransportTest {

    /** Servidor HTTP/1.1 mínimo: responde a um pedido por ligação e regista o último pedido */
    private static final class MiniHttpServer implements AutoCloseable {
        private final ServerSocket socket;
        private final Thread thread;
        volatile String method;
        volatile String path;
        volatile String body;
        final Map<String, String> headers = new HashMap<>();

        MiniHttpServer() throws Exception {
            socket = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
            thread = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (Socket s = socket.accept()) {
                        handle(s);
                    } catch (Exception ignore) {
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();
        }

        String base() {
            return "http://127.0.0.1:" + socket.getLocalPort();
        }

        private static String readLine(InputStream in) throws Exception {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int c;
            while ((c = in.read()) != -1 && c != '\n') {
                if (c != '\r') {
                    b.write(c);
                }
            }
            return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
        }

        private void handle(Socket s) throws Exception {
            InputStream in = s.getInputStream();
            String[] request = readLine(in).split(" ");
            synchronized (headers) {
                headers.clear();
                String line;
                while (!(line = readLine(in)).isEmpty()) {
                    int i = line.indexOf(':');
                    headers.put(line.substring(0, i).trim().toLowerCase(Locale.ROOT), line.substring(i + 1).trim());
                }
            }
            int len = Integer.parseInt(headers.getOrDefault("content-length", "0"));
            byte[] data = new byte[len];
            int read = 0;
            while (read < len) {
                int n = in.read(data, read, len - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            method = request[0];
            path = request[1];
            body = new String(data, StandardCharsets.UTF_8);

            int status;
            String reply;
            String extra = "";
            if (path.equals("/readaddressCC2/ecdh1")) {
                status = 200;
                reply = "{\"ecdh_kifd\":\"04ab\"}";
                extra = "Set-Cookie: JSESSIONID=s1; Path=/; Secure\r\n";
            } else {
                status = 400;
                reply = "{\"code\":1015}";
            }
            byte[] r = reply.getBytes(StandardCharsets.UTF_8);
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 " + status + (status == 200 ? " OK" : " Bad Request") + "\r\n"
                    + "Content-Type: application/json\r\n" + extra
                    + "Content-Length: " + r.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.write(r);
            out.flush();
        }

        @Override
        public void close() throws Exception {
            socket.close();
        }
    }

    @Test
    public void postsJsonAndReturnsCookie() throws Exception {
        try (MiniHttpServer server = new MiniHttpServer()) {
            RemoteAddressTransport.Response r = RemoteAddress.DEFAULT_TRANSPORT.post(server.base() + "/readaddressCC2/ecdh1", "{\"a\":\"ção\"}", "X=1", Proxy.NO_PROXY);
            assertEquals(200, r.getHttpCode());
            assertEquals("{\"ecdh_kifd\":\"04ab\"}", r.getBody());
            assertEquals("JSESSIONID=s1", r.getCookie());
            assertEquals("POST", server.method);
            assertEquals("{\"a\":\"ção\"}", server.body);
            synchronized (server.headers) {
                assertEquals("application/json", server.headers.get("content-type"));
                assertEquals("PTeID Middleware v3", server.headers.get("user-agent"));
                assertEquals("X=1", server.headers.get("cookie"));
            }

            RemoteAddressTransport.Response err = RemoteAddress.DEFAULT_TRANSPORT.post(server.base() + "/erro", "{}", null, Proxy.NO_PROXY);
            assertEquals(400, err.getHttpCode());
            assertEquals("{\"code\":1015}", err.getBody());
            try {
                RemoteAddressReader.checkHttpError(err.getHttpCode(), err.getBody());
                fail();
            } catch (RemoteAddressException ex) {
                assertEquals(RemoteAddressException.Reason.INVALID_STATE, ex.getReason());
            }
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
