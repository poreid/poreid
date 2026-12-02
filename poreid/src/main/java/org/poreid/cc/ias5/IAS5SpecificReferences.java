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

import org.poreid.pcscforjava.Card;
import org.poreid.pcscforjava.CardTerminal;
import java.net.Proxy;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import org.poreid.DigestPrefixes;
import org.poreid.Pin;
import org.poreid.PkAlias;
import org.poreid.RSAPaddingSchemes;
import org.poreid.cc.CardSpecificReferences;
import org.poreid.cc.CitizenCard;
import org.poreid.cc.CCConfig;

/**
 * Referências específicas do Cartão de Cidadão 2.0 (IAS v5, chaves de curva elíptica).
 * Valores obtidos do middleware oficial (autenticacao.gov): cardlayer/PKCS15.cpp, cardlayer/PteidCard.cpp
 * @author POReID
 */
public final class IAS5SpecificReferences implements CardSpecificReferences {
    /** Aplicação eID (PKI: certificados, chaves e PINs) */
    public static final String EID_AID = "604632FF000004";
    /** Aplicação de dados nacionais (estrutura ICAO LDS: DG1, DG2, DG13, SOD) */
    public static final String NATIONAL_DATA_AID = "604632FF000005";
    private static final String SELECT_AID = "00A4040C07" + EID_AID;
    private static final String SELECT_EMV_AID = "00A4040007604632FF000001";
    private static final String CDOL1 = "0000000000000000000000000000800000000000000000000000000000";
    private static final byte TAMANHO_MIN_PIN = 4;
    private static final byte TAMANHO_MAX_PIN = 8;
    private static final byte PAD_CHAR = (byte) 0xFF;
    private static final byte AUTH_PIN_REF = (byte) 0x81;
    private static final byte SIGN_PIN_REF = (byte) 0x82;
    private static final byte ADDRESS_PIN_REF = (byte) 0x83;
    private static final byte AUTH_KEY_REF = (byte) 0x06;
    private static final byte SIGN_KEY_REF = (byte) 0x08;
    private final Date date;
    private final ResourceBundle bundle;
    private final Card card;
    private final CardTerminal terminal;
    private final String cardReaderName;
    private final Locale locale;
    private final Map<PkAlias, Pin> pinInfo;
    private final Map<String, DigestPrefixes> digestsMap;
    private final Map<String, Byte> algorithmID;
    private final Proxy proxy;

    public IAS5SpecificReferences(Card card, CardTerminal terminal, Locale locale, Proxy proxy, Date date) {
        this.card = card;
        this.terminal = terminal;
        this.cardReaderName = terminal.getName();
        this.locale = locale;
        this.proxy = proxy;
        this.date = date;
        bundle = CCConfig.getBundle(CitizenCard.class.getSimpleName(), locale);

        pinInfo = new HashMap<>();
        pinInfo.put(PkAlias.AUTENTICACAO,
                new Pin(bundle.getString("authentication.pin"),
                        TAMANHO_MIN_PIN,
                        TAMANHO_MAX_PIN,
                        CCConfig.IMAGE_AUTHENTICATION_LOCATION,
                        CCConfig.BACKGROUND_AUTHENTICATION_LOCATION,
                        CCConfig.BACKGROUND_SMALL_AUTHENTICATION_LOCATION,
                        AUTH_PIN_REF,
                        AUTH_KEY_REF,
                        SELECT_AID,
                        PAD_CHAR));
        pinInfo.put(PkAlias.ASSINATURA,
                new Pin(bundle.getString("signature.pin"),
                        TAMANHO_MIN_PIN,
                        TAMANHO_MAX_PIN,
                        CCConfig.IMAGE_SIGNATURE_LOCATION,
                        CCConfig.BACKGROUND_SIGNATURE_LOCATION,
                        CCConfig.BACKGROUND_SMALL_SIGNATURE_LOCATION,
                        SIGN_PIN_REF,
                        SIGN_KEY_REF,
                        SELECT_AID,
                        PAD_CHAR));

        /* ECDSA: o cartão recebe apenas o resumo, sem prefixo DigestInfo */
        digestsMap = new HashMap<>();
        digestsMap.put("SHA-1", DigestPrefixes.NONE);
        digestsMap.put("SHA-256", DigestPrefixes.NONE);
        digestsMap.put("SHA-384", DigestPrefixes.NONE);
        digestsMap.put("SHA-512", DigestPrefixes.NONE);
        digestsMap.put("NONE", DigestPrefixes.NONE);

        /* MSE SET: 80 01 <algoritmo> - ECDSA com resumo calculado externamente */
        algorithmID = new HashMap<>();
        algorithmID.put("SHA-1", (byte) 0x14);
        algorithmID.put("SHA-256", (byte) 0x44);
        algorithmID.put("SHA-384", (byte) 0x54);
        algorithmID.put("SHA-512", (byte) 0x64);
    }

    /**
     * Identificador de algoritmo (MSE SET) em função do tamanho do resumo, para assinaturas sem algoritmo de resumo indicado.
     * @param hashLength tamanho do resumo em bytes
     * @return identificador do algoritmo ou null se não suportado
     */
    public static Byte getAlgorithmIDForHashLength(int hashLength) {
        switch (hashLength) {
            case 20:
                return (byte) 0x14;
            case 32:
                return (byte) 0x44;
            case 48:
                return (byte) 0x54;
            case 64:
                return (byte) 0x64;
            default:
                return null;
        }
    }

    @Override
    public Pin getCryptoReferences(PkAlias pkAlias) {
        return pinInfo.get(pkAlias);
    }

    @Override
    public Pin getAddressPin() {
        return new Pin(bundle.getString("address.pin"),
                TAMANHO_MIN_PIN,
                TAMANHO_MAX_PIN,
                CCConfig.IMAGE_ADDRESS_LOCATION,
                CCConfig.BACKGROUND_ADDRESS_LOCATION,
                CCConfig.BACKGROUND_SMALL_ADDRESS_LOCATION,
                ADDRESS_PIN_REF,
                SELECT_AID,
                PAD_CHAR);
    }

    @Override
    public String getAID() {
        return SELECT_AID;
    }

    @Override
    public String getEmvAID() {
        return SELECT_EMV_AID;
    }

    @Override
    public String getCDOL1() {
        return CDOL1;
    }

    @Override
    public Card getCard() {
        return this.card;
    }

    @Override
    public Byte getAlgorithmID(String digest, RSAPaddingSchemes scheme) {
        return algorithmID.get(digest);
    }

    @Override
    public String getCardReaderName() {
        return cardReaderName;
    }

    @Override
    public Locale getLocale() {
        return locale;
    }

    @Override
    public DigestPrefixes getDigestPrefix(String prefix) {
        return digestsMap.get(prefix);
    }

    @Override
    @Deprecated
    public boolean isEMVCAPPin(Pin pin) {
        return false;
    }

    @Override
    public CardTerminal getTerminal() {
        return terminal;
    }

    @Override
    public Proxy getProxy() {
        return this.proxy;
    }

    @Override
    public Date getStartTime() {
        return this.date;
    }
}
