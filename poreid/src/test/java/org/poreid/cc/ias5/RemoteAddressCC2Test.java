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
package org.poreid.cc.ias5;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Locale;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;
import org.poreid.CacheStatus;
import org.poreid.cc.CitizenCardAddressAttributes;
import org.poreid.cc.FakeAddressServer;
import org.poreid.cc.RemoteAddress;
import org.poreid.cc.RemoteAddressException;
import org.poreid.common.Util;
import org.poreid.config.POReIDConfig;
import org.poreid.json.JSONArray;

/**
 * Protocolo de leitura remota da morada do Cartão de Cidadão 2.0 (cartão e servidor simulados).
 */
public class RemoteAddressCC2Test {
    private static final byte[] PIN = SimulatedIAS5Card.PIN.getBytes(StandardCharsets.US_ASCII);
    private static final String KIFD = "04" + repeat("ab", 96);

    @BeforeClass
    public static void enablePinCache() throws Exception {
        setExternalPinCache(true);
    }

    @AfterClass
    public static void disablePinCache() throws Exception {
        setExternalPinCache(false);
    }

    @After
    public void resetTransport() {
        RemoteAddress.setTransport(null);
    }

    public static void setExternalPinCache(boolean status) throws Exception {
        Field f = POReIDConfig.class.getDeclaredField("config");
        f.setAccessible(true);
        Object config = f.get(null);
        Method m = config.getClass().getDeclaredMethod("setExternalPinCache", boolean.class);
        m.setAccessible(true);
        m.invoke(config, status);
    }

    private static SimulatedIAS5Card chip() throws Exception {
        SimulatedIAS5Card chip = new SimulatedIAS5Card(CC2TestData.privateKey(), CC2TestData.privateKey(), Util.hexToBytes(SimulatedIAS5Card.ATR_HEX));
        String nd = IAS5SpecificReferences.NATIONAL_DATA_AID;
        String eid = IAS5SpecificReferences.EID_AID;
        chip.putFile(nd, "0101", CC2TestData.dg1());
        chip.putFile(nd, "0102", CC2TestData.dg2());
        chip.putFile(nd, "010D", CC2TestData.dg13());
        // SOD com enchimento no final do ficheiro (é enviado apenas o objeto TLV)
        chip.putFile(nd, "011D", CC2TestData.concat(CC2TestData.sod(), new byte[40]));
        chip.putFile(eid, "3F005F00EF02", CC2TestData.certificate().getEncoded());
        chip.putFile(eid, "3F005F00EF04", CC2TestData.certificate().getEncoded());
        return chip;
    }

    private static IAS5Card open(SimulatedIAS5Card chip) {
        return new IAS5Card(chip, chip.terminal(), new Locale("pt", "PT"), new CacheStatus(false), Proxy.NO_PROXY, new Date());
    }

    private static FakeAddressServer server() {
        return new FakeAddressServer()
                .on("/readaddressCC2/ecdh1", 200, "{\"ecdh_kifd\":\"" + KIFD + "\"}", "JSESSIONID=abc123")
                .on("/readaddressCC2/ecdh2", "{\"external_auth_apdus\":[\"0C2241A40F\",\"0C820000\"]}")
                .on("/readaddressCC2/mutualauth1", "{\"internal_auth_commands\":[\"0C220000\",\"0C880000\"],"
                        + "\"signed_challenge_command\":\"0C820001\",\"pin_status_command\":\"0C200083\"}")
                .on("/readaddressCC2/mutualauth2", FakeAddressServer.nationalAddressResponse());
    }

    @Test
    public void readsAddressThroughRemoteService() throws Exception {
        SimulatedIAS5Card chip = chip();
        FakeAddressServer server = server();
        RemoteAddress.setTransport(server);

        try (IAS5Card card = open(chip)) {
            CitizenCardAddressAttributes address = card.getAddress(PIN);

            assertTrue(address.isRemote());
            assertTrue(address.isAddressNational());
            assertEquals("da República", address.getStreetName());
            assertEquals("Avenidas Novas", address.getCivilParish());
            assertEquals("110658", address.getCivilParishCode());
            assertEquals("1050", address.getZip4());
            assertEquals("191", address.getZip3());
            assertEquals("LISBOA", address.getPostalLocality());
            assertEquals("123456789012", address.getGenAddressNo());
            assertEquals("PT", address.getCountry());
            assertEquals(32, address.generateDigest().length);
            assertSame("a morada é lida apenas uma vez", address, card.getAddress(PIN));
        }

        // endpoints na ordem do protocolo, no servidor do CC 2.0
        assertEquals(4, server.requests.size());
        assertEquals(RemoteAddress.DEFAULT_CC2_URL + "/readaddressCC2/ecdh1", server.requests.get(0).url);
        assertTrue(server.requests.get(3).url.endsWith("/readaddressCC2/mutualauth2"));

        // 1º pedido: dados do cartão
        FakeAddressServer.Request ecdh1 = server.requests.get(0);
        assertNull(ecdh1.cookie);
        assertEquals("A0A1A2A3A4A5A6A7", ecdh1.json.getString("icc_serial"));
        assertEquals(org.poreid.cc.RemoteAddressReaderAccess.hex(CC2TestData.sod()), ecdh1.json.getString("sod"));
        assertEquals(org.poreid.cc.RemoteAddressReaderAccess.hex(CC2TestData.dg13()), ecdh1.json.getString("id_dg13"));
        assertEquals(org.poreid.cc.RemoteAddressReaderAccess.hex(CC2TestData.certificate().getEncoded()), ecdh1.json.getString("auth_cert"));
        // parâmetros ECDH: 5 objetos (81..85) com 4 bytes cada no cartão simulado
        assertEquals("81818181828282828383838384848484" + "85858585", ecdh1.json.getString("ecdh_params"));

        // sessão mantida com o cookie
        for (int i = 1; i < 4; i++) {
            assertEquals("JSESSIONID=abc123", server.requests.get(i).cookie);
        }

        // chave efémera trocada com o cartão
        assertArrayEquals(Util.hexToBytes(KIFD), chip.getKifd());
        assertEquals(org.poreid.cc.RemoteAddressReaderAccess.hex(SimulatedIAS5Card.KICC), server.requests.get(1).json.getString("ecdh_kicc"));

        // respostas: apenas as que têm dados (MSE devolve só SW)
        JSONArray external = server.requests.get(2).json.getJSONArray("external_auth_responses");
        assertEquals(1, external.length());
        assertEquals("9902900082" + "9000", external.getString(0));
        JSONArray internal = server.requests.get(3).json.getJSONArray("internal_auth_responses");
        assertEquals(3, internal.length()); // signed challenge, internal auth (0C88), pin status
        assertEquals("9902900082" + "9000", internal.getString(0));
        assertEquals("9902900088" + "9000", internal.getString(1));
        assertEquals("9902900020" + "9000", internal.getString(2));

        // PIN de morada verificado e secure messaging terminado
        assertTrue(chip.getLog().contains("00200083 <pin>"));
        assertFalse(chip.isSecureMessaging());
        assertTrue(chip.getLog().contains("00A4020002ABCD"));
    }

    @Test
    public void invalidStateIsReported() throws Exception {
        FakeAddressServer server = server().on("/readaddressCC2/mutualauth2",
                "{\"readAddressResponse\":{\"ErrorStatus\":{\"code\":1015,\"description\":\"Alteração de morada em curso\"}}}");
        RemoteAddress.setTransport(server);
        SimulatedIAS5Card chip = chip();
        try (IAS5Card card = open(chip)) {
            card.getAddress(PIN);
            fail();
        } catch (RemoteAddressException ex) {
            assertEquals(RemoteAddressException.Reason.INVALID_STATE, ex.getReason());
        }
        assertFalse("secure messaging terminado mesmo em erro", chip.isSecureMessaging());
    }

    @Test
    public void httpErrorsAreMapped() throws Exception {
        Object[][] cases = {
            {400, "{\"code\":1009}", RemoteAddressException.Reason.EXPIRED},
            {400, "{\"code\":1006}", RemoteAddressException.Reason.EXPIRED},
            {403, "{\"code\":1007}", RemoteAddressException.Reason.REVOKED},
            {400, "{\"code\":1015}", RemoteAddressException.Reason.INVALID_STATE},
            {400, "{\"code\":1234}", RemoteAddressException.Reason.UNKNOWN_ERROR},
            {503, "", RemoteAddressException.Reason.SERVER_ERROR},
            {200, "not json", RemoteAddressException.Reason.SERVER_ERROR},
            {200, "{}", RemoteAddressException.Reason.SERVER_ERROR}};
        for (Object[] c : cases) {
            RemoteAddress.setTransport(server().on("/readaddressCC2/ecdh1", (Integer) c[0], (String) c[1], null));
            try (IAS5Card card = open(chip())) {
                card.getAddress(PIN);
                fail("esperada exceção para " + c[0] + " " + c[1]);
            } catch (RemoteAddressException ex) {
                assertEquals(c[0] + " " + c[1], c[2], ex.getReason());
            }
        }
    }

    @Test
    public void baseUrlCanBeChanged() throws Exception {
        FakeAddressServer server = server();
        RemoteAddress.setTransport(server);
        RemoteAddress.setBaseURLs(null, RemoteAddress.TEST_URL + "/");
        try (IAS5Card card = open(chip())) {
            card.getAddress(PIN);
        } finally {
            RemoteAddress.setBaseURLs(null, RemoteAddress.DEFAULT_CC2_URL);
        }
        assertEquals(RemoteAddress.TEST_URL + "/readaddressCC2/ecdh1", server.requests.get(0).url);
    }

    @Test(expected = org.poreid.POReIDException.class)
    public void noAddressOnChip() throws Exception {
        try (IAS5Card card = open(chip())) {
            card.getAddressFromChip(PIN);
        }
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }
}
