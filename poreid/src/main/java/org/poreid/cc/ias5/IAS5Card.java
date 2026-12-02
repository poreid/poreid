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
import org.poreid.pcscforjava.CardChannel;
import org.poreid.pcscforjava.CardException;
import org.poreid.pcscforjava.CardTerminal;
import org.poreid.pcscforjava.CommandAPDU;
import org.poreid.pcscforjava.ResponseAPDU;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Proxy;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import org.poreid.CacheStatus;
import org.poreid.POReIDException;
import org.poreid.Pin;
import org.poreid.PkAlias;
import org.poreid.RSAPaddingSchemes;
import org.poreid.SecurityStatusNotSatisfiedException;
import org.poreid.cc.CardSpecificReferences;
import org.poreid.cc.CitizenCard;
import org.poreid.cc.CCConfig;
import org.poreid.common.TLV;
import org.poreid.common.Util;
import org.poreid.dialogs.pindialogs.PinBlockedException;
import org.poreid.dialogs.pindialogs.PinEntryCancelledException;
import org.poreid.dialogs.pindialogs.PinTimeoutException;

/**
 * Cartão de Cidadão 2.0 (applet IAS v5), emitido a partir de 2024.
 * <p>
 * Diferenças relativamente às versões anteriores:
 * <ul>
 * <li>duas aplicações: eID (certificados, chaves, PINs) e dados nacionais (estrutura ICAO LDS);</li>
 * <li>dados de identificação em ASN.1 (DG13), MRZ no DG1 e fotografia no DG2;</li>
 * <li>chaves de curva elíptica - a assinatura devolvida pelo método {@link #sign} é o par r||s (formato "plain"/P1363);
 *     o fornecedor JCA POReID converte-a para DER nos algoritmos "SHAxxxwithECDSA";</li>
 * <li>a morada não está no cartão e não existem notas pessoais.</li>
 * </ul>
 * Apenas é suportada a interface com contacto (a interface sem contacto requer PACE).
 * @author POReID
 */
public final class IAS5Card extends CitizenCard {
    private static final String SOD_FILE = IAS5SpecificReferences.NATIONAL_DATA_AID + "/011D";
    private final CardChannel channel;

    public IAS5Card(Card card, CardTerminal terminal, Locale locale, CacheStatus cacheStatus, Proxy proxy, Date date) {
        super(new IAS5SpecificReferences(card, terminal, locale, proxy, date), cacheStatus, true);
        this.channel = card.getBasicChannel();
    }

    /**
     * Seleciona uma aplicação pelo AID
     * @param aid AID em hexadecimal
     * @throws POReIDException se a aplicação não puder ser selecionada
     */
    private void selectApplication(String aid) throws POReIDException {
        try {
            ResponseAPDU response = channel.transmit(new CommandAPDU(0x00, 0xA4, 0x04, 0x0C, Util.hexToBytes(aid)), true, true);
            int sw = response.getSW();
            if (0x9000 == sw || 0x61 == response.getSW1()) {
                return;
            }
            if (0x6982 == sw) {
                throw new POReIDException("Aplicação " + aid + " requer autenticação PACE (interface sem contacto não suportada)");
            }
            throw new POReIDException("Aplicação " + aid + " não foi selecionada. Código de estado: " + Integer.toHexString(sw));
        } catch (CardException ex) {
            throw new POReIDException(ex);
        }
    }

    /**
     * Seleciona um ficheiro. O identificador tem o formato "AID/caminho" (ex: 604632FF000005/010D);
     * sem AID é utilizada a aplicação eID.
     * @param fileId identificador do ficheiro
     * @return tamanho do ficheiro, ou NO_FCI se o cartão não o indicar
     * @throws POReIDException erro na seleção
     */
    @Override
    protected int selectFile(String fileId) throws POReIDException {
        String aid = IAS5SpecificReferences.EID_AID;
        String path = fileId;
        int sep = fileId.indexOf('/');
        if (sep > 0) {
            aid = fileId.substring(0, sep);
            path = fileId.substring(sep + 1);
        }
        if (path.length() > 4 && path.toUpperCase(Locale.ROOT).startsWith("3F00")) {
            path = path.substring(4);
        }

        selectApplication(aid);

        byte[] fid = Util.hexToBytes(path);
        int p1 = (fid.length > 2) ? 0x08 : 0x02;
        try {
            ResponseAPDU response = channel.transmit(new CommandAPDU(0x00, 0xA4, p1, 0x00, fid, 256), true, true);
            if (0x9000 == response.getSW()) {
                return parseFCI(response.getData());
            }
            // alguns cartões não devolvem FCI - tentar sem resposta
            response = channel.transmit(new CommandAPDU(0x00, 0xA4, p1, 0x0C, fid), true, true);
            if (0x9000 != response.getSW()) {
                throw new POReIDException("Ficheiro " + fileId + " não foi selecionado. Código de estado: " + Integer.toHexString(response.getSW()));
            }
            return NO_FCI;
        } catch (CardException ex) {
            throw new POReIDException(ex);
        }
    }

    /* FCI/FCP (62 ou 6F): tamanho do ficheiro na etiqueta 80 (ou 81) */
    private int parseFCI(byte[] fci) {
        try {
            if (null == fci || fci.length < 2) {
                return NO_FCI;
            }
            TLV size = TLV.find(fci, 0x80);
            if (null == size) {
                size = TLV.find(fci, 0x81);
            }
            if (null == size || size.getValue().length == 0 || size.getValue().length > 4) {
                return NO_FCI;
            }
            int len = 0;
            for (byte b : size.getValue()) {
                len = (len << 8) | (b & 0xFF);
            }
            return len;
        } catch (IllegalArgumentException ex) {
            return NO_FCI;
        }
    }

    /**
     * Número de série do chip (dados CPLC), utilizado como prefixo da cache.
     */
    @Override
    protected String readCardSerialNumber() throws POReIDException, IOException, SecurityStatusNotSatisfiedException {
        selectApplication(IAS5SpecificReferences.EID_AID);
        try {
            ResponseAPDU response = channel.transmit(new CommandAPDU(0x00, 0xCA, 0x9F, 0x7F, 0x2D), true, true);
            byte[] data = response.getData();
            if (0x9000 == response.getSW() && data.length >= 21) {
                return Util.extractFromASN1(data, 13, 8);
            }
        } catch (CardException ex) {
            throw new POReIDException(ex);
        }
        // alternativa: resumo do SOD
        return Util.extractFromASN1(readCacheKeyMaterial(), 0, 8);
    }

    /**
     * Resumo SHA-256 do EF.SOD - muda sempre que os dados do cartão mudam.
     */
    @Override
    protected byte[] readCacheKeyMaterial() throws POReIDException, IOException, SecurityStatusNotSatisfiedException {
        try {
            byte[] sod = readBinary(0, selectFile(SOD_FILE));
            return MessageDigest.getInstance("SHA-256").digest(sod);
        } catch (NoSuchAlgorithmException ex) {
            throw new POReIDException(ex);
        }
    }

    @Override
    public final byte[] getChallenge() throws POReIDException {
        try {
            selectApplication(IAS5SpecificReferences.EID_AID);
            ResponseAPDU response = this.channel.transmit(new CommandAPDU(0x00, 0x84, 0x00, 0x00, 0x08), true, true);
            if (response.getSW() != 0x9000) {
                throw new POReIDException("Código de estado não esperado: " + Integer.toHexString(response.getSW()));
            }
            return response.getData();
        } catch (CardException ex) {
            throw new POReIDException(ex);
        }
    }

    /**
     * Assinatura ECDSA de um resumo.
     * @param hash resumo a assinar (20, 32, 48 ou 64 bytes)
     * @param pinCode PIN (apenas utilizado se a cache externa de PIN estiver permitida)
     * @param digestAlgo algoritmo de resumo (SHA-1, SHA-256, SHA-384, SHA-512 ou NONE)
     * @param pkAlias chave a utilizar
     * @param sch ignorado (apenas para RSA)
     * @return assinatura no formato r||s
     */
    @Override
    public byte[] sign(byte hash[], byte[] pinCode, String digestAlgo, PkAlias pkAlias, RSAPaddingSchemes... sch) throws PinTimeoutException, PinEntryCancelledException, PinBlockedException, POReIDException {
        ResponseAPDU responseApdu;
        CardSpecificReferences csr = getCardSpecificReferences();
        Pin pin = csr.getCryptoReferences(pkAlias);

        if (null == pin) {
            throw new POReIDException("Chave desconhecida - " + pkAlias);
        }
        if (null == csr.getDigestPrefix(digestAlgo)) {
            throw new POReIDException("Algoritmo de resumo desconhecido - " + digestAlgo);
        }

        Byte algorithm = csr.getAlgorithmID(digestAlgo, null);
        if (null == algorithm) {
            algorithm = IAS5SpecificReferences.getAlgorithmIDForHashLength(hash.length);
        }
        if (null == algorithm) {
            throw new POReIDException("Tamanho de resumo não suportado: " + hash.length + " bytes");
        }

        try {
            if (!CCConfig.isExternalPinCachePermitted() && !isOTPPinChanging()) {
                pinCode = null;
            }

            selectApplication(IAS5SpecificReferences.EID_AID);
            verifyPin(pin, pinCode);

            // MSE SET - DST
            responseApdu = channel.transmit(new CommandAPDU(0x00, 0x22, 0x41, 0xB6, new byte[]{(byte) 0x80, (byte) 0x01, algorithm, (byte) 0x84, (byte) 0x01, pin.getKeyReference()}), true, true);
            if (0x9000 != responseApdu.getSW()) {
                throw new POReIDException("Erro na definição do ambiente de segurança. Código de estado: " + Integer.toHexString(responseApdu.getSW()));
            }

            // PSO: HASH (resumo calculado externamente)
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            baos.write(0x90);
            baos.write(hash.length);
            baos.write(hash, 0, hash.length);
            responseApdu = channel.transmit(new CommandAPDU(0x00, 0x2A, 0x90, 0xA0, baos.toByteArray()), true, true);
            if (0x9000 != responseApdu.getSW()) {
                throw new POReIDException("Erro no envio do resumo. Código de estado: " + Integer.toHexString(responseApdu.getSW()));
            }

            // PSO: COMPUTE DIGITAL SIGNATURE
            responseApdu = channel.transmit(new CommandAPDU(0x00, 0x2A, 0x9E, 0x9A, 256), true, true);
            if (0x9000 != responseApdu.getSW()) {
                throw new POReIDException("Erro durante a computação da assinatura digital: " + Integer.toHexString(responseApdu.getSW()));
            }
            byte[] signature = responseApdu.getData();

            return signature;
        } catch (CardException | IllegalStateException ex) {
            throw new POReIDException(ex);
        } finally {
            resetSecurityStatus(pin);
        }
    }

    /* O middleware oficial termina a sessão do PIN após cada assinatura (VERIFY com P1=FF) */
    private void resetSecurityStatus(Pin pin) {
        try {
            channel.transmit(new CommandAPDU(0x00, 0x20, 0xFF, pin.getReference() & 0xFF), true, true);
        } catch (CardException | IllegalStateException ignore) {
        }
    }

    @Override
    protected byte[] getNFillModifyPinAPDU(Pin pin, byte[][] pins) {
        byte[] apdu = getModifyPinAPDU(pin);
        System.arraycopy(pins[0], 0, apdu, 5, Math.min(8, pins[0].length));
        System.arraycopy(pins[1], 0, apdu, 13, Math.min(8, pins[1].length));
        return apdu;
    }

    @Override
    protected byte[] getModifyPinAPDU(Pin pin) {
        byte pad = pin.getPadChar();
        byte[] apdu = new byte[5 + 16];
        apdu[0] = 0x00;
        apdu[1] = 0x24;
        apdu[2] = 0x00;
        apdu[3] = pin.getReference();
        apdu[4] = 0x10;
        Arrays.fill(apdu, 5, apdu.length, pad);
        return apdu;
    }

    @Override
    protected boolean verifyToModify() {
        return false;
    }
    
    
    /* leitura remota da morada (protocolo do middleware oficial) */
    @Override
    protected boolean supportsRemoteAddress() {
        return true;
    }
}
