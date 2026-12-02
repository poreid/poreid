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
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

/**
 * Configuração da leitura remota da morada.
 * <p>
 * Desde 2023 a morada deixou de estar disponível (atualizada) no chip: o middleware oficial
 * (autenticacao.gov) obtém-na através de um serviço do Estado, com autenticação mútua entre o cartão
 * e o servidor. O POReID implementa o mesmo protocolo:
 * <ul>
 * <li>Cartão de Cidadão 1.0 (IAS v4): {@code https://morada.cartaodecidadao.pt/readaddress/...}</li>
 * <li>Cartão de Cidadão 2.0 (IAS v5): {@code https://morada2.cartaodecidadao.pt/readaddressCC2/...}</li>
 * </ul>
 * Os endereços podem ser alterados com as propriedades de sistema {@code poreid.remoteaddress.url} e
 * {@code poreid.remoteaddress.cc2.url} ou com {@link #setBaseURLs(String, String)}
 * (ex: ambiente de testes {@code https://morada2.teste.cartaodecidadao.pt}).
 * @author POReID
 */
public final class RemoteAddress {
    /** Serviço para o Cartão de Cidadão 1.0 */
    public static final String DEFAULT_URL = "https://morada.cartaodecidadao.pt";
    /** Serviço para o Cartão de Cidadão 2.0 */
    public static final String DEFAULT_CC2_URL = "https://morada2.cartaodecidadao.pt";
    /** Serviço de testes (ambos os protocolos) */
    public static final String TEST_URL = "https://morada2.teste.cartaodecidadao.pt";
    /** User-Agent do middleware oficial */
    static final String USER_AGENT = "PTeID Middleware v3";
    static final int TIMEOUT_MILLIS = 30000;

    /** Transporte por omissão (HttpURLConnection, certificados de confiança do Java) */
    public static final RemoteAddressTransport DEFAULT_TRANSPORT = new HttpTransport();

    private static volatile String baseURL = System.getProperty("poreid.remoteaddress.url", DEFAULT_URL);
    private static volatile String cc2BaseURL = System.getProperty("poreid.remoteaddress.cc2.url", DEFAULT_CC2_URL);
    private static volatile RemoteAddressTransport transport = DEFAULT_TRANSPORT;

    private RemoteAddress() {
    }

    /**
     * Altera os endereços dos serviços de leitura remota da morada.
     * @param cc1BaseURL endereço para o Cartão de Cidadão 1.0 (null mantém o atual)
     * @param cc2URL endereço para o Cartão de Cidadão 2.0 (null mantém o atual)
     */
    public static void setBaseURLs(String cc1BaseURL, String cc2URL) {
        if (null != cc1BaseURL) {
            baseURL = stripSlash(cc1BaseURL);
        }
        if (null != cc2URL) {
            cc2BaseURL = stripSlash(cc2URL);
        }
    }

    /**
     * Substitui o transporte HTTP (ex: para utilizar um SSLContext específico).
     * @param t transporte; null repõe o transporte por omissão
     */
    public static void setTransport(RemoteAddressTransport t) {
        transport = (null == t) ? DEFAULT_TRANSPORT : t;
    }

    static String getBaseURL() {
        return stripSlash(baseURL);
    }

    static String getCC2BaseURL() {
        return stripSlash(cc2BaseURL);
    }

    static RemoteAddressTransport getTransport() {
        return transport;
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /**
     * Transporte por omissão
     */
    static final class HttpTransport implements RemoteAddressTransport {

        @Override
        public Response post(String url, String json, String cookie, Proxy proxy) throws RemoteAddressException {
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL(url).openConnection(null == proxy ? Proxy.NO_PROXY : proxy);
                con.setRequestMethod("POST");
                con.setConnectTimeout(TIMEOUT_MILLIS);
                con.setReadTimeout(TIMEOUT_MILLIS);
                con.setUseCaches(false);
                con.setInstanceFollowRedirects(false);
                con.setDoOutput(true);
                con.setRequestProperty("Content-Type", "application/json");
                con.setRequestProperty("Accept", "application/json");
                con.setRequestProperty("User-Agent", USER_AGENT);
                if (null != cookie && !cookie.isEmpty()) {
                    con.setRequestProperty("Cookie", cookie);
                }
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                con.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = con.getOutputStream()) {
                    out.write(body);
                }

                int code = con.getResponseCode();
                InputStream in = code < 400 ? con.getInputStream() : con.getErrorStream();
                String response = null == in ? "" : read(in);
                return new Response(code, response, cookies(con.getHeaderFields()));
            } catch (SocketTimeoutException ex) {
                throw new RemoteAddressException(RemoteAddressException.Reason.CONNECTION_TIMEOUT, "Tempo limite excedido na ligação a " + url, ex);
            } catch (SSLPeerUnverifiedException ex) {
                throw new RemoteAddressException(RemoteAddressException.Reason.CERTIFICATE_ERROR, "Certificado do servidor não validado: " + url, ex);
            } catch (SSLHandshakeException ex) {
                throw new RemoteAddressException(RemoteAddressException.Reason.CERTIFICATE_ERROR, "Erro TLS na ligação a " + url + " (verifique os certificados de confiança do Java)", ex);
            } catch (IOException ex) {
                throw new RemoteAddressException(RemoteAddressException.Reason.CONNECTION_ERROR, "Não foi possível comunicar com " + url, ex);
            } finally {
                if (null != con) {
                    con.disconnect();
                }
            }
        }

        private static String read(InputStream in) throws IOException {
            try (InputStream is = in) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }

        /* Set-Cookie: nome=valor; Path=/; ... -> "nome=valor; outro=valor" */
        static String cookies(Map<String, List<String>> headers) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (null == e.getKey() || !e.getKey().equalsIgnoreCase("Set-Cookie")) {
                    continue;
                }
                for (String v : e.getValue()) {
                    String pair = v.split(";", 2)[0].trim();
                    if (!pair.isEmpty()) {
                        if (sb.length() > 0) {
                            sb.append("; ");
                        }
                        sb.append(pair);
                    }
                }
            }
            return sb.length() == 0 ? null : sb.toString();
        }
    }
}
