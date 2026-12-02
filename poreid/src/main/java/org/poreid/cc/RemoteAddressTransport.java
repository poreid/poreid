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

import java.net.Proxy;

/**
 * Transporte HTTP utilizado na leitura remota da morada. A implementação por omissão
 * ({@link RemoteAddress#DEFAULT_TRANSPORT}) utiliza HttpURLConnection; pode ser substituída
 * com {@link RemoteAddress#setTransport(RemoteAddressTransport)} (ex: TLS ou proxy específicos).
 * @author POReID
 */
public interface RemoteAddressTransport {

    /**
     * Resposta de um pedido POST
     */
    final class Response {
        private final int httpCode;
        private final String body;
        private final String cookie;

        /**
         * @param httpCode código HTTP
         * @param body corpo da resposta (JSON)
         * @param cookie cookies de sessão recebidos (formato do cabeçalho "Cookie", ex: "a=1; b=2"), ou null
         */
        public Response(int httpCode, String body, String cookie) {
            this.httpCode = httpCode;
            this.body = body;
            this.cookie = cookie;
        }

        public int getHttpCode() {
            return httpCode;
        }

        public String getBody() {
            return body;
        }

        public String getCookie() {
            return cookie;
        }
    }

    /**
     * Envia um pedido POST com conteúdo JSON.
     * @param url endereço
     * @param json conteúdo
     * @param cookie cabeçalho Cookie a enviar (pode ser null)
     * @param proxy proxy a utilizar (Proxy.NO_PROXY para ligação direta)
     * @return resposta
     * @throws RemoteAddressException erro de comunicação
     */
    Response post(String url, String json, String cookie, Proxy proxy) throws RemoteAddressException;
}
