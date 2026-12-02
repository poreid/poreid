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

import java.math.BigInteger;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;
import org.poreid.CacheStatus;
import org.poreid.cc.gemsafe.GemsafeCard;
import org.poreid.cc.ias5.CC2TestData;
import org.poreid.common.Util;
import org.poreid.json.JSONObject;

/**
 * Protocolo de leitura remota da morada do Cartão de Cidadão 1.0 (cartão e servidor simulados).
 */
public class RemoteAddressCC1Test {
    private static final byte[] PIN = SimulatedGemsafeCard.PIN.getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CHR = {0x50, 0x54, 0x53, 0x45, 0x52, 0x56, 0x30, 0x31};
    private static KeyPair cvcCA;
    private static KeyPair cardAuth;

    @BeforeClass
    public static void setUp() throws Exception {
        org.poreid.cc.ias5.RemoteAddressCC2Test.setExternalPinCache(true);
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(1024);
        cvcCA = kpg.generateKeyPair();
        do {
            cardAuth = kpg.generateKeyPair(); // módulo com o bit mais significativo a 1 (caso que falhava com BigInteger com sinal)
        } while (((RSAPublicKey) cardAuth.getPublic()).getModulus().toByteArray()[0] != 0);
    }

    @AfterClass
    public static void tearDown() throws Exception {
        org.poreid.cc.ias5.RemoteAddressCC2Test.setExternalPinCache(false);
    }

    @After
    public void resetTransport() {
        RemoteAddress.setTransport(null);
    }

    private static byte[] unsigned(BigInteger v, int size) {
        byte[] b = v.toByteArray();
        if (b.length > size) {
            return Arrays.copyOfRange(b, b.length - size, b.length);
        }
        byte[] out = new byte[size];
        System.arraycopy(b, 0, out, size - b.length, b.length);
        return out;
    }

    private static void put(byte[] file, int offset, String value) {
        byte[] v = value.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(v, 0, file, offset, v.length);
    }

    /* certificado CV do servidor: assinatura com recuperação de mensagem, CHR nos bytes 14..21 */
    private static byte[] serverCvc() {
        byte[] m = new byte[128];
        m[0] = 0x6A;
        System.arraycopy(CHR, 0, m, 14, 8);
        m[127] = (byte) 0xBC;
        RSAPrivateKey k = (RSAPrivateKey) cvcCA.getPrivate();
        byte[] sig = unsigned(new BigInteger(1, m).modPow(k.getPrivateExponent(), k.getModulus()), 128);
        return CC2TestData.concat(new byte[]{0x7F, 0x21, (byte) 0x81, (byte) 0xCE, 0x00}, new byte[]{0x5F, 0x37, (byte) 0x81, (byte) 0x80}, sig, new byte[]{0x5F, 0x38, 0x01, 0x00});
    }

    private static SimulatedGemsafeCard chip() throws Exception {
        RSAPublicKey ca = (RSAPublicKey) cvcCA.getPublic();
        SimulatedGemsafeCard chip = new SimulatedGemsafeCard(unsigned(ca.getModulus(), 128), unsigned(ca.getPublicExponent(), 3));

        byte[] id = new byte[1503 + 100];
        put(id, 0, "República Portuguesa");
        put(id, 40, "PRT");
        put(id, 120, "Cartão de Cidadão");
        put(id, 154, "00000000 0 ZZ0");
        put(id, 182, "0000000000000000");
        put(id, 214, "004.001.01");
        put(id, 330, "Teste");
        put(id, 450, "Cidadão");
        put(id, 570, "M");
        put(id, 1104, "999999990");
        RSAPublicKey pk = (RSAPublicKey) cardAuth.getPublic();
        System.arraycopy(unsigned(pk.getModulus(), 128), 0, id, 1372, 128);
        System.arraycopy(unsigned(pk.getPublicExponent(), 3), 0, id, 1500, 3);

        byte[] address = new byte[1146];
        put(address, 0, "N");
        put(address, 2, "PT");
        put(address, 6, "11");
        put(address, 10, "Lisboa");
        put(address, 450, "da Liberdade");
        put(address, 1070, "1250");
        put(address, 1078, "096");

        byte[] sod = new byte[300];
        sod[0] = 0x77;
        sod[1] = (byte) 0x82;
        sod[2] = 0x00;
        sod[3] = (byte) 200; // objeto de 204 bytes, seguido de enchimento

        byte[] tokenInfo = new byte[32];
        for (int i = 0; i < tokenInfo.length; i++) {
            tokenInfo[i] = (byte) i;
        }

        chip.putFile("EF02", id, false);
        chip.putFile("EF05", address, true);
        chip.putFile("EF06", sod, false);
        chip.putFile("EF09", CC2TestData.certificate().getEncoded(), false);
        chip.putFile("5032", tokenInfo, false);
        return chip;
    }

    private static GemsafeCard open(SimulatedGemsafeCard chip) {
        return new GemsafeCard(chip, chip.terminal(), new Locale("pt", "PT"), new CacheStatus(false), Proxy.NO_PROXY, new Date());
    }

    private static final String KIFD = repeat("cd", 128);

    private static FakeAddressServer server() {
        return new FakeAddressServer()
                .on("/readaddress/sendDHParams", 200, "{\"DHParamsResponse\":{\"kifd\":\"" + KIFD + "\",\"c_cv_ifd_aut\":\"" + Util.bytesToHex(serverCvc()) + "\"}}", "SESSION=xyz; Path=/")
                .on("/readaddress/signChallenge", "{\"ChallengeResponse\":{\"signedChallenge\":\"" + repeat("ef", 136)
                        + "\",\"SetSECommand\":\"0C2241A4038E0101\",\"InternalAuthenticateCommand\":\"0C880000038E0102\"}}")
                .on("/readaddress/readAddress", FakeAddressServer.nationalAddressResponse());
    }

    @Test
    public void readsAddressThroughRemoteService() throws Exception {
        SimulatedGemsafeCard chip = chip();
        FakeAddressServer server = server();
        RemoteAddress.setTransport(server);

        try (GemsafeCard card = open(chip)) {
            CitizenCardAddressAttributes address = card.getAddress(PIN);
            assertTrue(address.isRemote());
            assertEquals("da República", address.getStreetName()); // morada do servidor, não a do chip

            // morada do chip continua disponível
            CitizenCardAddressAttributes chipAddress = card.getAddressFromChip(PIN);
            assertFalse(chipAddress.isRemote());
            assertEquals("da Liberdade", chipAddress.getStreetName());
        }

        assertEquals(3, server.requests.size());
        assertEquals(RemoteAddress.DEFAULT_URL + "/readaddress/sendDHParams", server.requests.get(0).url);

        JSONObject dh = server.requests.get(0).json.getJSONObject("DHParams");
        assertEquals("8888888888888888", dh.getString("G"));
        assertEquals("8686868686868686", dh.getString("P"));
        assertEquals("8787878787878787", dh.getString("Q"));
        assertEquals(204 * 2, dh.getString("sod").length()); // sem o enchimento
        assertEquals(RemoteAddressReader.hex(CC2TestData.certificate().getEncoded()), dh.getString("auth_cert"));
        assertEquals(RemoteAddressReader.hex(cardAuth.getPublic().getEncoded()), dh.getString("card_auth_public_key"));
        assertEquals(RemoteAddressReader.hex(cvcCA.getPublic().getEncoded()), dh.getString("cvc_ca_public_key"));
        assertEquals("Cidadão", dh.getJSONObject("id").getString("Givenname"));
        assertEquals("Teste", dh.getJSONObject("id").getString("Surname"));
        assertEquals("República Portuguesa", dh.getJSONObject("id").getString("IssuingEntity"));
        assertEquals("999999990", dh.getJSONObject("id").getString("NIF"));
        assertEquals("da Liberdade", dh.getJSONObject("addr").getString("streetName"));
        assertEquals("1250", dh.getJSONObject("addr").getString("zip4"));
        assertFalse(dh.has("foreign_addr"));

        // protocolo com o cartão
        assertArrayEquals(Util.hexToBytes(KIFD), chip.kifd);
        assertArrayEquals(serverCvc(), chip.cvc);
        assertArrayEquals("CHR extraído do certificado CV", CHR, chip.chr);
        assertEquals(136, chip.signedChallenge.length);
        assertTrue(chip.getLog().contains("0C2241A4038E010100"));   // comandos do servidor + Le
        assertTrue(chip.getLog().contains("0C880000038E010200"));

        JSONObject challenge = server.requests.get(1).json.getJSONObject("Challenge");
        assertEquals("0102030405060708", challenge.getString("challenge"));
        assertEquals(RemoteAddressReader.hex(SimulatedGemsafeCard.KICC), challenge.getString("kicc"));
        assertEquals("SESSION=xyz; Path=/", server.requests.get(1).cookie);

        JSONObject read = server.requests.get(2).json.getJSONObject("ReadAddress");
        assertEquals("990290009000", read.getString("SetSEResponse"));
        assertEquals("7701559000", read.getString("InternalAuthenticateResponse"));
    }

    @Test
    public void serverRefusalIsReported() throws Exception {
        RemoteAddress.setTransport(server().on("/readaddress/sendDHParams", "{\"ErrorStatus\":{\"code\":1009,\"description\":\"expirado\"}}"));
        try (GemsafeCard card = open(chip())) {
            card.getAddress(PIN);
            fail();
        } catch (RemoteAddressException ex) {
            assertEquals(RemoteAddressException.Reason.EXPIRED, ex.getReason());
        }
    }

    @Test
    public void chrExtraction() throws Exception {
        RSAPublicKey ca = (RSAPublicKey) cvcCA.getPublic();
        assertArrayEquals(CHR, RemoteAddressReader.extractCHR(serverCvc(), ca.getModulus(), ca.getPublicExponent()));
    }

    @Test
    public void cardPublicKeyWithHighBitModulus() throws Exception {
        try (GemsafeCard card = open(chip())) {
            RSAPublicKey pk = (RSAPublicKey) card.getPublicKey();
            assertEquals(((RSAPublicKey) cardAuth.getPublic()).getModulus(), pk.getModulus());
        }
    }

    @Test
    public void jsonEscaping() {
        assertEquals("{\"a\":\"x\\\"y\\\\z\\n\\u0001ã\"}", new RemoteAddressReader.Json().put("a", "x\"y\\z\n\u0001ã").toString());
    }

    @Test
    public void cookiesFromHeaders() {
        java.util.Map<String, java.util.List<String>> h = new java.util.HashMap<>();
        h.put("set-cookie", Arrays.asList("JSESSIONID=1; Path=/; Secure; HttpOnly", "LB=a"));
        h.put(null, Arrays.asList("HTTP/1.1 200 OK"));
        assertEquals("JSESSIONID=1; LB=a", RemoteAddress.HttpTransport.cookies(h));
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }
}
