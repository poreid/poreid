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
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.poreid.POReIDException;
import org.poreid.common.TLV;
import org.poreid.common.Util;
import org.poreid.dialogs.pindialogs.PinBlockedException;
import org.poreid.dialogs.pindialogs.PinEntryCancelledException;
import org.poreid.dialogs.pindialogs.PinTimeoutException;
import org.poreid.json.JSONArray;
import org.poreid.json.JSONException;
import org.poreid.json.JSONObject;

/**
 * Leitura remota da morada - porte do protocolo do middleware oficial autenticacao.gov
 * (applayer/APLCardPteid.cpp: loadRemoteAddress / loadRemoteAddress_CC2, applayer/MutualAuthentication.cpp,
 * applayer/RemoteAddress.cpp, applayer/RemoteAddressRequest.cpp).
 * <p>
 * O cartão estabelece um canal seguro (Diffie-Hellman / ECDH + certificados verificáveis pelo cartão) com o servidor;
 * a morada é devolvida pelo servidor em JSON.
 * @author POReID
 */
final class RemoteAddressReader {
    private static final Logger LOGGER = Logger.getLogger(RemoteAddressReader.class.getName());

    static final String CC1_DH_PARAMS = "/readaddress/sendDHParams";
    static final String CC1_SIGN_CHALLENGE = "/readaddress/signChallenge";
    static final String CC1_READ_ADDRESS = "/readaddress/readAddress";
    static final String CC2_ECDH1 = "/readaddressCC2/ecdh1";
    static final String CC2_ECDH2 = "/readaddressCC2/ecdh2";
    static final String CC2_MUTUAL_AUTH1 = "/readaddressCC2/mutualauth1";
    static final String CC2_MUTUAL_AUTH2 = "/readaddressCC2/mutualauth2";

    /* códigos de erro do serviço (RemoteAddressRequest.cpp) */
    private static final int EXPIRED_DOCUMENT_ERR = 1006;
    private static final int REVOKED_CERT_ERR = 1007;
    private static final int EXPIRED_CERT_ERR = 1009;
    private static final int INVALID_STATE_ERR = 1015;

    private static final String EID_AID = "604632FF000004";

    private final CitizenCard card;
    private final RemoteAddressTransport transport;
    private final Proxy proxy;
    private String cookie;

    RemoteAddressReader(CitizenCard card) {
        this.card = card;
        this.transport = RemoteAddress.getTransport();
        Proxy p = card.getCardSpecificReferences().getProxy();
        this.proxy = null == p ? Proxy.NO_PROXY : p;
    }

    /* =========================================================================================
     * Cartão de Cidadão 2.0 (IAS v5) - ECDH + autenticação mútua com APDUs preparados pelo servidor
     * ========================================================================================= */
    CitizenCardAddressAttributes readCC2(byte[] addressPin) throws POReIDException, PinBlockedException, PinEntryCancelledException, PinTimeoutException {
        final Files files = card.getFileDescription();
        final String base = RemoteAddress.getCC2BaseURL();

        byte[] sod = encodedTLV(card.readFile(files.SOD));
        byte[] dg13 = card.readFile(files.ID);
        // número de série do chip (dados CPLC da aplicação eID), em hexadecimal maiúsculo
        checkSW(transmit(Util.hexToBytes("00A4040C07" + EID_AID)), "SELECT eID");
        byte[] cplc = checkSW(transmit(Util.hexToBytes("00CA9F7F2D")), "GET DATA (CPLC)");
        if (cplc.length < 13 + 8 + 2) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SMARTCARD_ERROR, "Dados CPLC inválidos");
        }
        String serial = Util.bytesToHex(Arrays.copyOfRange(cplc, 13, 21));
        byte[] ecdhParams = concat(getDHParam(0x81, 10), getDHParam(0x82, 10), getDHParam(0x83, 10), getDHParam(0x84, 10), getDHParam(0x85, 10));
        byte[] authCert = card.readFile(files.AuthenticationCertificate);

        verifyAddressPin(addressPin);

        Json ecdh1 = new Json()
                .put("ecdh_params", hex(ecdhParams))
                .put("sod", hex(sod))
                .put("auth_cert", hex(authCert))
                .put("id_dg13", hex(dg13))
                .put("icc_serial", serial);
        JSONObject r1 = post(base + CC2_ECDH1, ecdh1.toString());
        String kifd = r1.optString("ecdh_kifd", "");
        if (kifd.isEmpty()) {
            throw serverError("Resposta inválida do serviço (ecdh1)", r1);
        }

        boolean secureMessaging = false;
        try {
            String kicc = generalAuthenticate(kifd);
            secureMessaging = true;

            JSONObject r2 = post(base + CC2_ECDH2, new Json().put("ecdh_kicc", kicc).toString());
            List<String> externalAuth = strings(r2, "external_auth_apdus");
            if (externalAuth.isEmpty()) {
                throw serverError("Resposta inválida do serviço (ecdh2)", r2);
            }
            List<String> externalAuthResponses = sendPrebuiltAPDUs(externalAuth);

            JSONObject r3 = post(base + CC2_MUTUAL_AUTH1, new Json().putArray("external_auth_responses", externalAuthResponses).toString());
            JSONArray internalAuthArray = r3.optJSONArray("internal_auth_commands");
            String signedChallenge = r3.optString("signed_challenge_command", "");
            String pinStatus = r3.optString("pin_status_command", "");
            List<String> internalAuth = strings(r3, "internal_auth_commands");
            if (null == internalAuthArray || internalAuth.isEmpty() || internalAuth.get(0).isEmpty() || signedChallenge.isEmpty() || pinStatus.isEmpty()) {
                throw serverError("Resposta inválida do serviço (mutualauth1)", r3);
            }

            List<String> internalAuthResponses = new ArrayList<>();
            internalAuthResponses.add(hex(transmit(Util.hexToBytes(signedChallenge))));
            internalAuthResponses.addAll(sendPrebuiltAPDUs(internalAuth));
            internalAuthResponses.add(hex(transmit(Util.hexToBytes(pinStatus))));

            String r4 = postRaw(base + CC2_MUTUAL_AUTH2, new Json().putArray("internal_auth_responses", internalAuthResponses).toString());
            return parseAddress(r4);
        } finally {
            if (secureMessaging) {
                breakSecureMessaging();
            }
        }
    }

    /* MSE SET (ECDH) + GENERAL AUTHENTICATE com a chave pública efémera do servidor; devolve a chave efémera do cartão */
    private String generalAuthenticate(String kifdHex) throws POReIDException {
        byte[] kifd = Util.hexToBytes(kifdHex);
        byte[] mse = Util.hexToBytes("002241A40683013280014F");
        checkSW(transmit(mse), "MSE SET ECDH");

        byte[] inner = concat(new byte[]{(byte) 0x85}, berLength(kifd.length), kifd);
        byte[] data = concat(new byte[]{0x7C}, berLength(inner.length), inner);
        if (data.length > 255) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SERVER_ERROR, "Chave ECDH do servidor com tamanho inválido");
        }
        byte[] ga = concat(new byte[]{0x00, (byte) 0x86, 0x00, 0x00, (byte) data.length}, data);
        byte[] resp = checkSW(transmit(ga), "GENERAL AUTHENTICATE");

        byte[] body = Arrays.copyOf(resp, resp.length - 2);
        byte[] kicc = null;
        try {
            TLV t = TLV.find(body, 0x86);
            if (null != t) {
                kicc = t.getValue();
            }
        } catch (IllegalArgumentException ignore) {
        }
        if (null == kicc) { // formato fixo utilizado pelo middleware oficial: 7C L 86 L <kicc>
            if (body.length < 4 + kifd.length) {
                throw new RemoteAddressException(RemoteAddressException.Reason.SMARTCARD_ERROR, "Resposta inválida ao GENERAL AUTHENTICATE");
            }
            kicc = Arrays.copyOfRange(body, 4, 4 + kifd.length);
        }
        return hex(kicc);
    }

    /* Envia APDUs preparados pelo servidor (em secure messaging); devolve as respostas com dados (hex, incluindo SW) */
    private List<String> sendPrebuiltAPDUs(List<String> apdus) throws POReIDException {
        List<String> responses = new ArrayList<>();
        for (String apdu : apdus) {
            byte[] r = transmit(Util.hexToBytes(apdu));
            if (sw(r) != 0x9000) {
                LOGGER.log(Level.WARNING, "APDU preparado pelo servidor devolveu SW {0}", Integer.toHexString(sw(r)));
            }
            if (r.length > 2) {
                responses.add(hex(r));
            }
        }
        return responses;
    }

    /* Repõe o modo sem secure messaging (interface com contacto) e reseleciona a aplicação eID */
    private void breakSecureMessaging() {
        try {
            transmit(Util.hexToBytes("00A4020002ABCD"));
            transmit(Util.hexToBytes("00A4040007" + EID_AID));
        } catch (POReIDException | RuntimeException ex) {
            LOGGER.log(Level.FINE, "Erro ao terminar secure messaging", ex);
        }
    }

    private void verifyAddressPin(byte[] addressPin) throws POReIDException, PinBlockedException, PinEntryCancelledException, PinTimeoutException {
        if (!card.verifyPin(card.getCardSpecificReferences().getAddressPin(), addressPin)) {
            throw new POReIDException("PIN de morada incorreto");
        }
    }

    /* =========================================================================================
     * Cartão de Cidadão 1.0 (IAS v4 / Gemsafe) - Diffie-Hellman + CVC + challenge/response
     * ========================================================================================= */
    CitizenCardAddressAttributes readCC1(byte[] addressPin) throws POReIDException, PinBlockedException, PinEntryCancelledException, PinTimeoutException {
        final Files files = card.getFileDescription();
        final String base = RemoteAddress.getBaseURL();

        byte[] sod = encodedTLV(card.readFile(files.SOD));
        byte[] authCert;
        try {
            authCert = card.getAuthenticationCertificate().getEncoded();
        } catch (org.poreid.CertificateNotFound | java.security.cert.CertificateEncodingException ex) {
            throw new POReIDException("Certificado de autenticação não encontrado", ex);
        }
        byte[] idFile = card.readFile(files.ID);
        byte[] addressFile = card.readFile(files.ADDRESS, addressPin); // requer o PIN de morada

        String dhG = hex(getDHParam(0x88, 12));
        String dhP = hex(getDHParam(0x86, 12));
        String dhQ = hex(getDHParam(0x87, 10));

        // chave pública RSA da EC de CVC (verificação do certificado do servidor)
        byte[] cvcMod = checkSW(transmit(Util.hexToBytes("00CB00FF0AB6038301447F4902810000")), "GET DATA (CVC CA)");
        byte[] cvcExp = checkSW(transmit(Util.hexToBytes("00CB00FF0AB6038301447F4902820000")), "GET DATA (CVC CA)");
        BigInteger caModulus = new BigInteger(1, Arrays.copyOfRange(cvcMod, 14, 14 + 128));
        BigInteger caExponent = new BigInteger(1, Arrays.copyOfRange(cvcExp, 13, 13 + 3));
        String cvcCaPublicKey = hex(rsaSubjectPublicKeyInfo(caModulus, caExponent));

        // chave pública de autenticação do cartão (ficheiro de identificação)
        byte[] pk = card.readFile(files.PUBLIC_KEY);
        String cardAuthPublicKey = hex(rsaSubjectPublicKeyInfo(new BigInteger(1, Arrays.copyOf(pk, 128)), new BigInteger(1, Arrays.copyOfRange(pk, 128, Math.min(pk.length, 131)))));

        Json dh = new Json()
                .put("P", dhP)
                .put("Q", dhQ)
                .put("G", dhG)
                .put("sod", hex(sod))
                .put("auth_cert", hex(authCert))
                .put("card_auth_public_key", cardAuthPublicKey)
                .put("cvc_ca_public_key", cvcCaPublicKey)
                .putRaw("id", idObject(idFile));
        if (isForeignAddress(addressFile)) {
            dh.putRaw("foreign_addr", foreignAddressObject(addressFile));
        } else {
            dh.putRaw("addr", nationalAddressObject(addressFile));
        }

        JSONObject r1 = post(base + CC1_DH_PARAMS, new Json().putRaw("DHParams", dh.toString()).toString());
        JSONObject dhResp = r1.optJSONObject("DHParamsResponse");
        if (null == dhResp) {
            throw serverError("O serviço recusou o pedido (sendDHParams)", r1);
        }
        String kifd = dhResp.optString("kifd", "");
        String cvIfdCert = dhResp.optString("c_cv_ifd_aut", "");
        if (kifd.isEmpty() || cvIfdCert.isEmpty()) {
            throw serverError("Resposta inválida do serviço (sendDHParams)", r1);
        }

        // chave DH do servidor
        checkSW(transmit(concat(Util.hexToBytes("002241A689830132950180918180"), Util.hexToBytes(kifd))), "MSE SET KIFD");
        // chave DH do cartão
        byte[] kiccResp = checkSW(transmit(Util.hexToBytes("00CB00FF04A602910000")), "GET DATA KICC");
        if (kiccResp.length < 6 + 128 + 2) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SMARTCARD_ERROR, "Resposta inválida ao GET DATA KICC");
        }
        String kicc = hex(Arrays.copyOfRange(kiccResp, 6, 6 + 128));

        // certificado CV do servidor
        byte[] cvc = Util.hexToBytes(cvIfdCert);
        checkSW(transmit(Util.hexToBytes("002241B606830144950180")), "MSE SET (verificação CVC)");
        checkSW(transmit(concat(new byte[]{0x00, 0x2A, 0x00, (byte) 0xBE, (byte) cvc.length}, cvc)), "PSO VERIFY CERTIFICATE");

        byte[] chr = extractCHR(cvc, caModulus, caExponent);

        // challenge para o servidor
        transmit(concat(Util.hexToBytes("002241A40D9501808308"), chr));
        byte[] challengeResp = checkSW(transmit(Util.hexToBytes("8084000008")), "GET CHALLENGE");
        String challenge = hex(Arrays.copyOf(challengeResp, 8));

        JSONObject r2 = post(base + CC1_SIGN_CHALLENGE, new Json().putRaw("Challenge", new Json().put("challenge", challenge).put("kicc", kicc).toString()).toString());
        JSONObject chResp = r2.optJSONObject("ChallengeResponse");
        if (null == chResp) {
            throw serverError("O serviço recusou o pedido (signChallenge)", r2);
        }
        String signedChallenge = chResp.optString("signedChallenge", "");
        String setSE = chResp.optString("SetSECommand", "");
        String internalAuth = chResp.optString("InternalAuthenticateCommand", "");
        if (signedChallenge.isEmpty() || setSE.isEmpty() || internalAuth.isEmpty()) {
            throw serverError("Resposta inválida do serviço (signChallenge)", r2);
        }

        // EXTERNAL AUTHENTICATE
        byte[] signed = Util.hexToBytes(signedChallenge);
        checkSW(transmit(concat(new byte[]{(byte) 0x80, (byte) 0x82, 0x00, 0x00, (byte) signed.length}, signed)), "EXTERNAL AUTHENTICATE");

        // a partir daqui em secure messaging: comandos preparados pelo servidor (+ Le 00)
        byte[] setSEResp = checkSW(transmit(concat(Util.hexToBytes(setSE), new byte[]{0x00})), "MSE SET INTERNAL AUTH");
        byte[] internalAuthResp = checkSW(transmit(concat(Util.hexToBytes(internalAuth), new byte[]{0x00})), "INTERNAL AUTHENTICATE");

        Json read = new Json().put("SetSEResponse", hex(setSEResp)).put("InternalAuthenticateResponse", hex(internalAuthResp));
        String r3 = postRaw(base + CC1_READ_ADDRESS, new Json().putRaw("ReadAddress", read.toString()).toString());
        return parseAddress(r3);
    }

    /* CHR (identificação da chave pública do servidor) obtido do certificado CV: assinatura 5F37 com recuperação de mensagem */
    static byte[] extractCHR(byte[] cvc, BigInteger caModulus, BigInteger caExponent) throws RemoteAddressException {
        int idx = indexOf(cvc, new byte[]{0x5F, 0x37, (byte) 0x81, (byte) 0x80});
        if (idx < 0 || idx + 4 + 128 > cvc.length) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SERVER_ERROR, "Certificado CV do servidor inválido (assinatura não encontrada)");
        }
        byte[] signature = Arrays.copyOfRange(cvc, idx + 4, idx + 4 + 128);
        byte[] decrypted = unsigned(new BigInteger(1, signature).modPow(caExponent, caModulus), 128);
        return Arrays.copyOfRange(decrypted, 14, 14 + 8);
    }

    private static boolean isForeignAddress(byte[] address) {
        return "I".equals(field(address, 0, 2));
    }

    /* campos do ficheiro de identificação (CardPteidDef.h) */
    static String idObject(byte[] id) {
        return new Json()
                .put("Surname", field(id, 330, 120))
                .put("Givenname", field(id, 450, 120))
                .put("Sex", field(id, 570, 2))
                .put("Height", field(id, 598, 8))
                .put("Country", field(id, 40, 80))
                .put("Birthdate", field(id, 578, 20))
                .put("GivenNameFather", field(id, 984, 120))
                .put("SurnameFather", field(id, 864, 120))
                .put("GivenNameMother", field(id, 744, 120))
                .put("SurnameMother", field(id, 624, 120))
                .put("Documenttype", field(id, 120, 34))
                .put("Documentnum", field(id, 154, 28))
                .put("CivilianIdNumber", field(id, 606, 18))
                .put("Documentversion", field(id, 214, 16))
                .put("DocumentPAN", field(id, 182, 16))
                .put("Nationality", field(id, 572, 6))
                .put("Validityenddate", field(id, 310, 20))
                .put("Validitybegindate", field(id, 230, 20))
                .put("PlaceOfRequest", field(id, 250, 60))
                .put("IssuingEntity", field(id, 0, 40))
                .put("NISS", field(id, 1122, 22))
                .put("NSNS", field(id, 1144, 18))
                .put("NIF", field(id, 1104, 18))
                .put("AccidentalIndications", field(id, 1162, 120))
                .toString();
    }

    /* campos do ficheiro de morada (CardPteidAddr.h) */
    static String nationalAddressObject(byte[] a) {
        return new Json()
                .put("countryCode", field(a, 2, 4))
                .put("district", field(a, 10, 100))
                .put("districtCode", field(a, 6, 4))
                .put("municipality", field(a, 118, 100))
                .put("municipalityCode", field(a, 110, 8))
                .put("parish", field(a, 230, 100))
                .put("parishCode", field(a, 218, 12))
                .put("streetType", field(a, 350, 100))
                .put("abbrStreetType", field(a, 330, 20))
                .put("streetName", field(a, 450, 200))
                .put("buildingType", field(a, 670, 100))
                .put("abbrBuildingType", field(a, 650, 20))
                .put("doorNo", field(a, 770, 20))
                .put("floor", field(a, 790, 40))
                .put("place", field(a, 870, 100))
                .put("side", field(a, 830, 40))
                .put("locality", field(a, 970, 100))
                .put("zip4", field(a, 1070, 8))
                .put("zip3", field(a, 1078, 6))
                .put("postalLocality", field(a, 1084, 50))
                .put("generatedAddressCode", field(a, 1134, 12))
                .toString();
    }

    static String foreignAddressObject(byte[] a) {
        return new Json()
                .put("countryCode", field(a, 2, 4))
                .put("foreignCountry", field(a, 6, 100))
                .put("foreignGenericAddress", field(a, 106, 300))
                .put("foreignCity", field(a, 406, 100))
                .put("foreignRegion", field(a, 506, 100))
                .put("foreignLocality", field(a, 606, 100))
                .put("foreignPostalCode", field(a, 706, 100))
                .put("generatedAddressCode", field(a, 806, 12))
                .toString();
    }

    /* campo de tamanho fixo, sem os NUL finais (como o middleware oficial: TrimRight('\0')) */
    static String field(byte[] data, int offset, int length) {
        if (offset >= data.length) {
            return "";
        }
        int end = Math.min(data.length, offset + length);
        while (end > offset && data[end - 1] == 0) {
            end--;
        }
        return new String(data, offset, end - offset, StandardCharsets.UTF_8);
    }

    /* =========================================================================================
     * Resposta com a morada
     * ========================================================================================= */
    static CitizenCardAddressAttributes parseAddress(String body) throws RemoteAddressException {
        JSONObject json = parse(body);
        JSONObject resp = json.optJSONObject("readAddressResponse");
        if (null != resp) {
            JSONObject addr = resp.optJSONObject("addr");
            boolean national = true;
            if (null == addr) {
                addr = resp.optJSONObject("foreign_addr");
                national = false;
            }
            if (null != addr) {
                Map<String, String> fields = new HashMap<>();
                Iterator<String> keys = addr.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    Object v = addr.opt(k);
                    if (v instanceof String) {
                        fields.put(k, (String) v);
                    }
                }
                return new CitizenCardAddressAttributes(fields, national, body.getBytes(StandardCharsets.UTF_8));
            }
            json = resp;
        }
        JSONObject error = json.optJSONObject("ErrorStatus");
        int code = null == error ? -1 : error.optInt("code", -1);
        if (INVALID_STATE_ERR == code) {
            throw new RemoteAddressException(RemoteAddressException.Reason.INVALID_STATE, "O cartão não se encontra num estado que permita a leitura da morada" + description(error));
        }
        throw new RemoteAddressException(RemoteAddressException.Reason.SERVER_ERROR, "Resposta inesperada do serviço de morada" + (code == -1 ? "" : " (código " + code + ")") + description(error));
    }

    /* =========================================================================================
     * HTTP
     * ========================================================================================= */
    private JSONObject post(String url, String json) throws RemoteAddressException {
        return parse(postRaw(url, json));
    }

    private String postRaw(String url, String json) throws RemoteAddressException {
        LOGGER.log(Level.FINE, "Leitura remota da morada: POST {0}", url);
        RemoteAddressTransport.Response r = transport.post(url, json, cookie, proxy);
        if (null == cookie && null != r.getCookie()) {
            cookie = r.getCookie();
        }
        checkHttpError(r.getHttpCode(), r.getBody());
        return null == r.getBody() ? "" : r.getBody();
    }

    static void checkHttpError(int httpCode, String body) throws RemoteAddressException {
        if (httpCode >= 400 && httpCode < 500) {
            int code = -1;
            try {
                code = new JSONObject(body).optInt("code", -1);
            } catch (JSONException | NullPointerException ignore) {
            }
            switch (code) {
                case EXPIRED_CERT_ERR:
                case EXPIRED_DOCUMENT_ERR:
                    throw new RemoteAddressException(RemoteAddressException.Reason.EXPIRED, "Documento ou certificado expirado (código " + code + ")");
                case REVOKED_CERT_ERR:
                    throw new RemoteAddressException(RemoteAddressException.Reason.REVOKED, "Certificado revogado (código " + code + ")");
                case INVALID_STATE_ERR:
                    throw new RemoteAddressException(RemoteAddressException.Reason.INVALID_STATE, "O cartão não se encontra num estado que permita a leitura da morada (código " + code + ")");
                case -1:
                    break; // sem estrutura de erro: a resposta é analisada a seguir
                default:
                    throw new RemoteAddressException(RemoteAddressException.Reason.UNKNOWN_ERROR, "Erro do serviço de morada: HTTP " + httpCode + ", código " + code);
            }
        } else if (httpCode >= 500) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SERVER_ERROR, "Erro do serviço de morada: HTTP " + httpCode);
        }
    }

    private static JSONObject parse(String body) throws RemoteAddressException {
        try {
            return new JSONObject(null == body ? "" : body);
        } catch (JSONException ex) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SERVER_ERROR, "Resposta do serviço de morada não é JSON válido", ex);
        }
    }

    private static RemoteAddressException serverError(String message, JSONObject response) {
        JSONObject error = response.optJSONObject("ErrorStatus");
        if (null != error) {
            int code = error.optInt("code", -1);
            RemoteAddressException.Reason reason = RemoteAddressException.Reason.SERVER_ERROR;
            if (code == EXPIRED_CERT_ERR || code == EXPIRED_DOCUMENT_ERR) {
                reason = RemoteAddressException.Reason.EXPIRED;
            } else if (code == REVOKED_CERT_ERR) {
                reason = RemoteAddressException.Reason.REVOKED;
            } else if (code == INVALID_STATE_ERR) {
                reason = RemoteAddressException.Reason.INVALID_STATE;
            }
            return new RemoteAddressException(reason, message + " - código " + code + description(error));
        }
        return new RemoteAddressException(RemoteAddressException.Reason.SERVER_ERROR, message);
    }

    private static String description(JSONObject error) {
        if (null == error) {
            return "";
        }
        String d = error.optString("description", "");
        return d.isEmpty() ? "" : ": " + d;
    }

    private static List<String> strings(JSONObject obj, String name) {
        List<String> list = new ArrayList<>();
        JSONArray array = obj.optJSONArray(name);
        if (null != array) {
            for (int i = 0; i < array.length(); i++) {
                Object o = array.opt(i);
                if (o instanceof String) {
                    list.add((String) o);
                }
            }
        }
        return list;
    }

    /* =========================================================================================
     * Cartão
     * ========================================================================================= */
    private byte[] transmit(byte[] apdu) throws POReIDException {
        return card.transmitRaw(apdu);
    }

    /* GET DATA dos parâmetros DH/ECDH: A6 { 83 01 32 } 7F49 { <tag> } */
    private byte[] getDHParam(int tag, int offset) throws POReIDException {
        byte[] apdu = Util.hexToBytes("00CB00FF0AA6038301327F4902000000");
        apdu[13] = (byte) tag;
        byte[] resp = checkSW(transmit(apdu), "GET DATA (parâmetros DH " + Integer.toHexString(tag) + ")");
        if (resp.length - 2 < offset) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SMARTCARD_ERROR, "Resposta inválida ao GET DATA (parâmetros DH)");
        }
        return Arrays.copyOfRange(resp, offset, resp.length - 2);
    }

    private static byte[] checkSW(byte[] resp, String command) throws RemoteAddressException {
        if (sw(resp) != 0x9000) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SMARTCARD_ERROR, "O cartão rejeitou o comando " + command + " (SW " + Integer.toHexString(sw(resp)) + ")");
        }
        return resp;
    }

    private static int sw(byte[] resp) {
        if (null == resp || resp.length < 2) {
            return -1;
        }
        return ((resp[resp.length - 2] & 0xFF) << 8) | (resp[resp.length - 1] & 0xFF);
    }

    /* =========================================================================================
     * Utilitários
     * ========================================================================================= */
    /* devolve apenas o objeto TLV (remove enchimento no final do ficheiro) */
    static byte[] encodedTLV(byte[] data) {
        try {
            int len = TLV.parse(data, 0).getEncodedLength();
            return Arrays.copyOf(data, len);
        } catch (IllegalArgumentException ex) {
            return data;
        }
    }

    private static byte[] rsaSubjectPublicKeyInfo(BigInteger modulus, BigInteger exponent) throws RemoteAddressException {
        try {
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent));
            return key.getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new RemoteAddressException(RemoteAddressException.Reason.SMARTCARD_ERROR, "Chave pública RSA inválida", ex);
        }
    }

    static String hex(byte[] b) {
        return Util.bytesToHex(b).toLowerCase(Locale.ROOT);
    }

    private static byte[] berLength(int len) {
        if (len < 0x80) {
            return new byte[]{(byte) len};
        }
        if (len < 0x100) {
            return new byte[]{(byte) 0x81, (byte) len};
        }
        return new byte[]{(byte) 0x82, (byte) (len >> 8), (byte) len};
    }

    private static byte[] unsigned(BigInteger v, int size) {
        byte[] b = v.toByteArray();
        if (b.length == size) {
            return b;
        }
        if (b.length > size) {
            return Arrays.copyOfRange(b, b.length - size, b.length);
        }
        byte[] out = new byte[size];
        System.arraycopy(b, 0, out, size - b.length, b.length);
        return out;
    }

    private static int indexOf(byte[] data, byte[] pattern) {
        outer:
        for (int i = 0; i + pattern.length <= data.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    static byte[] concat(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) {
            len += p.length;
        }
        byte[] out = new byte[len];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    /**
     * Construção de JSON com a ordem dos campos preservada (como o cJSON do middleware oficial).
     */
    static final class Json {
        private final StringBuilder sb = new StringBuilder("{");

        Json put(String key, String value) {
            return putRaw(key, quote(value));
        }

        Json putArray(String key, List<String> values) {
            StringBuilder a = new StringBuilder("[");
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    a.append(',');
                }
                a.append(quote(values.get(i)));
            }
            return putRaw(key, a.append(']').toString());
        }

        Json putRaw(String key, String json) {
            if (sb.length() > 1) {
                sb.append(',');
            }
            sb.append(quote(key)).append(':').append(json);
            return this;
        }

        @Override
        public String toString() {
            return sb.toString() + "}";
        }

        static String quote(String s) {
            StringBuilder q = new StringBuilder(s.length() + 2).append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"':
                        q.append("\\\"");
                        break;
                    case '\\':
                        q.append("\\\\");
                        break;
                    case '\b':
                        q.append("\\b");
                        break;
                    case '\f':
                        q.append("\\f");
                        break;
                    case '\n':
                        q.append("\\n");
                        break;
                    case '\r':
                        q.append("\\r");
                        break;
                    case '\t':
                        q.append("\\t");
                        break;
                    default:
                        if (c < 0x20) {
                            q.append(String.format("\\u%04x", (int) c));
                        } else {
                            q.append(c);
                        }
                }
            }
            return q.append('"').toString();
        }
    }
}
