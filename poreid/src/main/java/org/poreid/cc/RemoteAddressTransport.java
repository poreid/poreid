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
