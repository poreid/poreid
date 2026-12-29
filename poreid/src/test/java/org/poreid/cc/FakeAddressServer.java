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
