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

import java.nio.ByteBuffer;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.poreid.common.Util;
import org.poreid.pcscforjava.ATR;
import org.poreid.pcscforjava.Card;
import org.poreid.pcscforjava.CardChannel;
import org.poreid.pcscforjava.CardException;
import org.poreid.pcscforjava.CardTerminal;
import org.poreid.pcscforjava.CommandAPDU;
import org.poreid.pcscforjava.ResponseAPDU;

/**
 * Simulação do chip do Cartão de Cidadão 2.0 (interface com contacto), para testes sem hardware.
 * Implementa o subconjunto de comandos IAS v5 utilizado pelo POReID.
 */
public final class SimulatedIAS5Card extends Card {
    public static final String ATR_HEX = "3BFF9600008131FE4380318065B085050011120FFF829000E1";
    public static final String PIN = "1234";

    private final Map<String, byte[]> files = new HashMap<>();
    private final PrivateKey authKey;
    private final PrivateKey signKey;
    private final byte[] atr;
    private final List<String> log = new ArrayList<>();
    private final Channel channel = new Channel();

    private String application = "";
    private byte[] selectedFile;
    private final Map<Integer, Boolean> verified = new HashMap<>();
    private final Map<Integer, Integer> tries = new HashMap<>();
    private int mseAlgorithm = -1;
    private int mseKey = -1;
    private byte[] hash;
    private boolean secureMessaging;
    private byte[] kifd;
    public static final byte[] KICC = new byte[97];
    static {
        KICC[0] = 0x04;
        for (int i = 1; i < KICC.length; i++) {
            KICC[i] = (byte) (i * 3);
        }
    }

    public boolean isSecureMessaging() {
        return secureMessaging;
    }

    public byte[] getKifd() {
        return kifd;
    }

    public SimulatedIAS5Card(PrivateKey authKey, PrivateKey signKey, byte[] atr) {
        this.authKey = authKey;
        this.signKey = signKey;
        this.atr = atr;
        tries.put(0x81, 3);
        tries.put(0x82, 3);
        tries.put(0x83, 3);
    }

    public void putFile(String aid, String path, byte[] content) {
        files.put(aid + "/" + path.toUpperCase(), content);
    }

    /** APDUs recebidos (hex, sem o valor dos PINs) */
    public List<String> getLog() {
        return log;
    }

    public int getMseAlgorithm() {
        return mseAlgorithm;
    }

    public int getMseKey() {
        return mseKey;
    }

    public CardTerminal terminal() {
        return new SimulatedTerminal(this);
    }

    ResponseAPDU process(CommandAPDU c) {
        int ins = c.getINS(), p1 = c.getP1(), p2 = c.getP2();
        byte[] data = c.getData();
        log.add(ins == 0x20 && data.length > 0 ? String.format("%02X%02X%02X%02X <pin>", c.getCLA(), ins, p1, p2) : Util.bytesToHex(c.getBytes()));

        if (secureMessaging) {
            if ((c.getCLA() & 0x0C) == 0x0C) { // APDU protegido (preparado pelo servidor)
                return ins == 0x22 ? sw(0x9000) : ok(new byte[]{(byte) 0x99, 0x02, (byte) 0x90, 0x00, (byte) ins});
            }
            // um APDU em claro termina o secure messaging
            secureMessaging = false;
            return sw(0x6988);
        }

        switch (ins) {
            case 0xA4:
                return select(p1, p2, data);
            case 0xB0:
                return readBinary((p1 << 8) | p2, c.getNe());
            case 0xCA:
                if (p1 == 0x9F && p2 == 0x7F && application.equals(IAS5SpecificReferences.EID_AID)) {
                    return ok(CC2TestData.cplc());
                }
                return sw(0x6A88);
            case 0x84:
                return ok(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
            case 0x20:
                return verify(p1, p2, data);
            case 0x24:
                return changePin(p2, data);
            case 0xCB: // GET DATA - parâmetros ECDH: A6 { 83 01 32 } 7F49 { tag }
                if (application.equals(IAS5SpecificReferences.EID_AID) && data.length == 10 && (data[0] & 0xFF) == 0xA6) {
                    byte[] r = new byte[10 + 4];
                    r[0] = 0x7F;
                    r[1] = 0x49;
                    Arrays.fill(r, 10, r.length, data[8]);
                    return ok(r);
                }
                return sw(0x6A88);
            case 0x86: // GENERAL AUTHENTICATE (ECDH)
                if (data.length > 4 && (data[0] & 0xFF) == 0x7C && (data[2] & 0xFF) == 0x85) {
                    kifd = Arrays.copyOfRange(data, 4, 4 + (data[3] & 0xFF));
                    secureMessaging = true;
                    byte[] r = new byte[4 + KICC.length];
                    r[0] = 0x7C;
                    r[1] = (byte) (2 + KICC.length);
                    r[2] = (byte) 0x86;
                    r[3] = (byte) KICC.length;
                    System.arraycopy(KICC, 0, r, 4, KICC.length);
                    return ok(r);
                }
                return sw(0x6A80);
            case 0x22:
                if (p1 == 0x41 && p2 == 0xA4 && Arrays.equals(data, new byte[]{(byte) 0x83, 0x01, 0x32, (byte) 0x80, 0x01, 0x4F})) {
                    return sw(0x9000);
                }
                if (p1 == 0x41 && p2 == 0xB6 && data.length == 6) {
                    mseAlgorithm = data[2] & 0xFF;
                    mseKey = data[5] & 0xFF;
                    return sw(0x9000);
                }
                return sw(0x6A80);
            case 0x2A:
                return pso(p1, p2, data);
            default:
                return sw(0x6D00);
        }
    }

    private ResponseAPDU select(int p1, int p2, byte[] data) {
        if (p1 == 0x04) {
            String aid = Util.bytesToHex(data);
            if (aid.equals(IAS5SpecificReferences.EID_AID) || aid.equals(IAS5SpecificReferences.NATIONAL_DATA_AID)) {
                application = aid;
                selectedFile = null;
                return sw(0x9000);
            }
            return sw(0x6A82);
        }
        String key = application + "/" + (p1 == 0x08 ? "3F00" : "") + Util.bytesToHex(data);
        byte[] content = files.get(key);
        if (null == content) {
            return sw(0x6A82);
        }
        selectedFile = content;
        if (p2 == 0x0C) {
            return sw(0x9000);
        }
        // FCP: 62 L 80 02 <tamanho> 82 01 01
        byte[] fcp = new byte[]{0x62, 0x07, (byte) 0x80, 0x02, (byte) (content.length >> 8), (byte) content.length, (byte) 0x82, 0x01, 0x01};
        return ok(fcp);
    }

    private ResponseAPDU readBinary(int offset, int ne) {
        if (null == selectedFile) {
            return sw(0x6986);
        }
        if (offset >= selectedFile.length) {
            return sw(0x6B00);
        }
        int len = Math.min(ne == 0 ? 256 : ne, selectedFile.length - offset);
        return ok(Arrays.copyOfRange(selectedFile, offset, offset + len));
    }

    private ResponseAPDU verify(int p1, int ref, byte[] data) {
        if (!application.equals(IAS5SpecificReferences.EID_AID)) {
            return sw(0x6A88);
        }
        if (p1 == 0xFF) { // terminar sessão do PIN
            verified.remove(ref);
            return sw(0x9000);
        }
        if (!tries.containsKey(ref)) {
            return sw(0x6A88);
        }
        if (data.length == 0) {
            return Boolean.TRUE.equals(verified.get(ref)) ? sw(0x9000) : sw(0x63C0 | tries.get(ref));
        }
        if (tries.get(ref) == 0) {
            return sw(0x6983);
        }
        if (Arrays.equals(data, padded(PIN))) {
            tries.put(ref, 3);
            verified.put(ref, true);
            return sw(0x9000);
        }
        tries.put(ref, tries.get(ref) - 1);
        return sw(0x63C0 | tries.get(ref));
    }

    private ResponseAPDU changePin(int ref, byte[] data) {
        return data.length == 16 && Arrays.equals(Arrays.copyOf(data, 8), padded(PIN)) ? sw(0x9000) : sw(0x63C2);
    }

    private ResponseAPDU pso(int p1, int p2, byte[] data) {
        if (p1 == 0x90 && p2 == 0xA0) {
            if (data.length < 2 || (data[0] & 0xFF) != 0x90 || (data[1] & 0xFF) != data.length - 2) {
                return sw(0x6A80);
            }
            hash = Arrays.copyOfRange(data, 2, data.length);
            return sw(0x9000);
        }
        if (p1 == 0x9E && p2 == 0x9A) {
            int pinRef = (mseKey == 0x06) ? 0x81 : (mseKey == 0x08) ? 0x82 : -1;
            if (pinRef < 0 || !Boolean.TRUE.equals(verified.get(pinRef))) {
                return sw(0x6982);
            }
            if (null == hash) {
                return sw(0x6985);
            }
            int expectedLen = mseAlgorithm == 0x14 ? 20 : mseAlgorithm == 0x44 ? 32 : mseAlgorithm == 0x54 ? 48 : mseAlgorithm == 0x64 ? 64 : -1;
            if (expectedLen != hash.length) {
                return sw(0x6985);
            }
            try {
                Signature s = Signature.getInstance("NONEwithECDSAinP1363Format");
                s.initSign(mseKey == 0x06 ? authKey : signKey);
                s.update(hash);
                hash = null;
                return ok(s.sign());
            } catch (Exception ex) {
                return sw(0x6F00);
            }
        }
        return sw(0x6A86);
    }

    private static byte[] padded(String pin) {
        byte[] p = new byte[8];
        Arrays.fill(p, (byte) 0xFF);
        byte[] b = pin.getBytes();
        System.arraycopy(b, 0, p, 0, b.length);
        return p;
    }

    private static ResponseAPDU ok(byte[] data) {
        byte[] r = Arrays.copyOf(data, data.length + 2);
        r[data.length] = (byte) 0x90;
        return new ResponseAPDU(r);
    }

    private static ResponseAPDU sw(int sw) {
        return new ResponseAPDU(new byte[]{(byte) (sw >> 8), (byte) sw});
    }

    /* ---------------- implementação de Card ---------------- */

    @Override
    public ATR getATR() {
        return new ATR(atr);
    }

    @Override
    public String getProtocol() {
        return "T=1";
    }

    @Override
    public CardChannel getBasicChannel() {
        return channel;
    }

    @Override
    public CardChannel openLogicalChannel() throws CardException {
        throw new CardException("não suportado");
    }

    @Override
    public void beginExclusive() {
    }

    @Override
    public void endExclusive() {
    }

    @Override
    public byte[] transmitControlCommand(int controlCode, byte[] command) {
        return new byte[0]; // leitor sem pinpad
    }

    @Override
    public void reconnect(int iShareMode, int iInitialization) {
        application = "";
        selectedFile = null;
        verified.clear();
    }

    @Override
    public void disconnect(int iDisposition) {
    }

    @Override
    public byte[] getAttrib(int iAttribute) {
        return new byte[0];
    }

    @Override
    public void setAttrib(int iAttribute, byte[] pBCommand) {
    }

    @Override
    public int getSharingMode() {
        return 2;
    }

    @Override
    public boolean isValid() {
        return true;
    }

    private final class Channel extends CardChannel {
        @Override
        public Card getCard() {
            return SimulatedIAS5Card.this;
        }

        @Override
        public int getChannelNumber() {
            return 0;
        }

        @Override
        public ResponseAPDU transmit(CommandAPDU command, boolean bAutoGetResp, boolean bAutoReissue) {
            return process(command);
        }

        @Override
        public int transmit(ByteBuffer command, boolean bAutoGetResp, boolean bAutoReissue, ByteBuffer response) {
            byte[] cmd = new byte[command.remaining()];
            command.get(cmd);
            byte[] r = process(new CommandAPDU(cmd)).getBytes();
            response.put(r);
            return r.length;
        }

        @Override
        public void close() {
        }
    }

    private static final class SimulatedTerminal extends CardTerminal {
        private final Card card;

        SimulatedTerminal(Card card) {
            this.card = card;
        }

        @Override
        public String getName() {
            return "Simulated Reader 0";
        }

        @Override
        public Card connect(String protocol) {
            return card;
        }

        @Override
        public boolean isCardPresent() {
            return true;
        }

        @Override
        public boolean waitForCardPresent(long timeout) {
            return true;
        }

        @Override
        public boolean waitForCardAbsent(long timeout) {
            return false;
        }

        @Override
        public void cancelOperation() {
        }

        @Override
        public byte[][] getCardStatus() {
            return new byte[0][];
        }
    }
}
