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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.poreid.json.JSONObject;

/**
 * Servidor de morada simulado: respostas configuradas por endpoint, pedidos registados.
 */
public final class FakeAddressServer implements RemoteAddressTransport {

    public static final class Request {
        public final String url;
        public final JSONObject json;
        public final String cookie;

        Request(String url, String json, String cookie) {
            this.url = url;
            this.json = new JSONObject(json);
            this.cookie = cookie;
        }
    }

    private final Map<String, Response> responses = new LinkedHashMap<>();
    public final List<Request> requests = new ArrayList<>();

    public FakeAddressServer on(String endpoint, int httpCode, String body, String cookie) {
        responses.put(endpoint, new Response(httpCode, body, cookie));
        return this;
    }

    public FakeAddressServer on(String endpoint, String body) {
        return on(endpoint, 200, body, null);
    }

    public Request request(String endpoint) {
        for (Request r : requests) {
            if (r.url.endsWith(endpoint)) {
                return r;
            }
        }
        return null;
    }

    @Override
    public Response post(String url, String json, String cookie, Proxy proxy) throws RemoteAddressException {
        requests.add(new Request(url, json, cookie));
        for (Map.Entry<String, Response> e : responses.entrySet()) {
            if (url.endsWith(e.getKey())) {
                return e.getValue();
            }
        }
        throw new RemoteAddressException(RemoteAddressException.Reason.CONNECTION_ERROR, "endpoint não simulado: " + url);
    }

    public static String nationalAddressResponse() {
        return "{\"readAddressResponse\":{\"addr\":{"
                + "\"countryCode\":\"PT\",\"districtCode\":\"11\",\"district\":\"Lisboa\",\"municipalityCode\":\"1106\",\"municipality\":\"Lisboa\","
                + "\"parishCode\":\"110658\",\"parish\":\"Avenidas Novas\",\"abbrStreetType\":\"AV\",\"streetType\":\"Avenida\","
                + "\"streetName\":\"da República\",\"abbrBuildingType\":\"\",\"buildingType\":\"\",\"doorNo\":\"10\",\"floor\":\"3\","
                + "\"side\":\"Esq\",\"place\":\"\",\"locality\":\"Lisboa\",\"zip4\":\"1050\",\"zip3\":\"191\",\"postalLocality\":\"LISBOA\","
                + "\"generatedAddressCode\":\"123456789012\"}}}";
    }
}
