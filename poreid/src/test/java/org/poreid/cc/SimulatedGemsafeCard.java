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

import java.nio.ByteBuffer;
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
 * Simulação do chip do Cartão de Cidadão 1.0 (IAS v4 / Gemsafe), limitada ao necessário para a leitura remota da morada.
 */
public final class SimulatedGemsafeCard extends Card {
    public static final String ATR_HEX = "3BFF9600008131FE4380318065B085040120120FFF829000D0";
    public static final String AID = "604632FF000002";
    public static final String PIN = "1234";
    public static final byte[] CHALLENGE = {1, 2, 3, 4, 5, 6, 7, 8};
    public static final byte[] KICC = new byte[128];

    static {
        for (int i = 0; i < 128; i++) {
            KICC[i] = (byte) (0x40 + i);
        }
    }

    private final Map<String, byte[]> files = new HashMap<>();
    private final Map<String, Boolean> protectedFiles = new HashMap<>();
    private final byte[] caModulus;
    private final byte[] caExponent;
    private final List<String> log = new ArrayList<>();
    private final Channel channel = new Channel();
    private boolean selected;
    private byte[] current;
    private String currentFid;
    private boolean addressPinVerified;
    private boolean secureMessaging;
    public byte[] kifd;
    public byte[] cvc;
    public byte[] chr;
    public byte[] signedChallenge;

    public SimulatedGemsafeCard(byte[] caModulus, byte[] caExponent) {
        this.caModulus = caModulus;
        this.caExponent = caExponent;
    }

    public void putFile(String fid, byte[] content, boolean addressPinProtected) {
        files.put(fid, content);
        protectedFiles.put(fid, addressPinProtected);
    }

    public List<String> getLog() {
        return log;
    }

    public boolean isSecureMessaging() {
        return secureMessaging;
    }

    public CardTerminal terminal() {
        return new Terminal(this);
    }

    ResponseAPDU process(CommandAPDU c) {
        int cla = c.getCLA(), ins = c.getINS(), p1 = c.getP1(), p2 = c.getP2();
        byte[] d = c.getData();
        log.add(ins == 0x20 && d.length > 0 ? String.format("%02X%02X%02X%02X <pin>", cla, ins, p1, p2) : Util.bytesToHex(c.getBytes()));

        if (secureMessaging && (cla & 0x0C) == 0x0C) {
            return ins == 0x22 ? ok(new byte[]{(byte) 0x99, 0x02, (byte) 0x90, 0x00}) : ok(new byte[]{0x77, 0x01, 0x55});
        }
        switch (ins) {
            case 0xA4:
                if (p1 == 0x04) {
                    selected = Util.bytesToHex(d).equals(AID);
                    return selected ? sw(0x9000) : sw(0x6A82);
                }
                String fid = Util.bytesToHex(d);
                if (!selected || !files.containsKey(fid)) {
                    return sw(0x6A82);
                }
                current = files.get(fid);
                currentFid = fid;
                return ok(new byte[]{0x6F, 0x04, (byte) 0x81, 0x02, (byte) (current.length >> 8), (byte) current.length});
            case 0xB0: {
                if (Boolean.TRUE.equals(protectedFiles.get(currentFid)) && !addressPinVerified) {
                    return sw(0x6982);
                }
                int off = (p1 << 8) | p2;
                if (off >= current.length) {
                    return sw(0x6B00);
                }
                int ne = c.getNe() == 0 ? 256 : c.getNe();
                return ok(Arrays.copyOfRange(current, off, Math.min(current.length, off + ne)));
            }
            case 0x20:
                if (p2 != 0x83) {
                    return sw(0x6A88);
                }
                if (d.length == 0) {
                    return addressPinVerified ? sw(0x9000) : sw(0x63C3);
                }
                byte[] pin = new byte[8];
                Arrays.fill(pin, (byte) 0xFF);
                System.arraycopy(PIN.getBytes(), 0, pin, 0, PIN.length());
                addressPinVerified = Arrays.equals(pin, d);
                return addressPinVerified ? sw(0x9000) : sw(0x63C2);
            case 0xCB:
                return getData(d);
            case 0x22:
                if (p2 == 0xA6 && d.length == 9 + 128) {
                    kifd = Arrays.copyOfRange(d, 9, d.length);
                    return sw(0x9000);
                }
                if (p2 == 0xB6 && Arrays.equals(d, Util.hexToBytes("830144950180"))) {
                    return sw(0x9000);
                }
                if (p2 == 0xA4 && d.length == 13) {
                    chr = Arrays.copyOfRange(d, 5, 13);
                    return sw(0x9000);
                }
                return sw(0x6A80);
            case 0x2A:
                if (p1 == 0x00 && p2 == 0xBE) {
                    cvc = d;
                    return sw(0x9000);
                }
                return sw(0x6A86);
            case 0x84:
                return ok(CHALLENGE);
            case 0x82:
                signedChallenge = d;
                secureMessaging = true;
                return sw(0x9000);
            default:
                return sw(0x6D00);
        }
    }

    private ResponseAPDU getData(byte[] d) {
        String q = Util.bytesToHex(d);
        if (q.startsWith("A603830132") && d.length == 10) { // parâmetros DH
            int tag = d[8] & 0xFF;
            int header = tag == 0x87 ? 10 : 12;
            byte[] r = new byte[header + 8];
            Arrays.fill(r, header, r.length, (byte) tag);
            return ok(r);
        }
        if (q.equals("B6038301447F4902810000".substring(0, 20))) {
            byte[] r = new byte[14 + 128];
            System.arraycopy(caModulus, 0, r, 14, 128);
            return ok(r);
        }
        if (q.equals("B6038301447F4902820000".substring(0, 20))) {
            byte[] r = new byte[13 + 3];
            System.arraycopy(caExponent, 0, r, 13, 3);
            return ok(r);
        }
        if (q.equals("A6029100")) {
            byte[] r = new byte[6 + 128];
            System.arraycopy(KICC, 0, r, 6, 128);
            return ok(r);
        }
        return sw(0x6A88);
    }

    private static ResponseAPDU ok(byte[] data) {
        byte[] r = Arrays.copyOf(data, data.length + 2);
        r[data.length] = (byte) 0x90;
        return new ResponseAPDU(r);
    }

    private static ResponseAPDU sw(int sw) {
        return new ResponseAPDU(new byte[]{(byte) (sw >> 8), (byte) sw});
    }

    @Override
    public ATR getATR() {
        return new ATR(Util.hexToBytes(ATR_HEX));
    }

    @Override
    public String getProtocol() {
        return "T=0";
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
        return new byte[0];
    }

    @Override
    public void reconnect(int iShareMode, int iInitialization) {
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
            return SimulatedGemsafeCard.this;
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

    private static final class Terminal extends CardTerminal {
        private final Card card;

        Terminal(Card card) {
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
