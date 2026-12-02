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
package org.poreid.crypto;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.SignatureException;
import java.util.Arrays;

/**
 * Conversão de assinaturas ECDSA entre o formato devolvido pelo cartão (r||s, "plain" / IEEE P1363)
 * e a codificação DER utilizada pela JCA (SEQUENCE { INTEGER r, INTEGER s }).
 * @author POReID
 */
public final class ECDSASignatureEncoding {

    private ECDSASignatureEncoding() {
    }

    /**
     * Converte uma assinatura r||s para DER.
     * @param plain assinatura r||s (r e s com o mesmo tamanho)
     * @return assinatura codificada em DER
     * @throws SignatureException se o formato não for válido
     */
    public static byte[] toDER(byte[] plain) throws SignatureException {
        if (null != plain && plain.length > 0 && plain[0] == 0x30 && isDER(plain)) {
            return plain; // já se encontra em DER
        }
        if (null == plain || plain.length == 0 || plain.length % 2 != 0) {
            throw new SignatureException("Assinatura ECDSA com tamanho inválido");
        }
        int half = plain.length / 2;
        byte[] r = new BigInteger(1, Arrays.copyOfRange(plain, 0, half)).toByteArray();
        byte[] s = new BigInteger(1, Arrays.copyOfRange(plain, half, plain.length)).toByteArray();

        ByteArrayOutputStream seq = new ByteArrayOutputStream();
        writeTLV(seq, 0x02, r);
        writeTLV(seq, 0x02, s);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeTLV(out, 0x30, seq.toByteArray());
        return out.toByteArray();
    }

    /**
     * Converte uma assinatura DER para r||s.
     * @param der assinatura em DER
     * @param fieldSize tamanho em bytes de r e de s (ex: 32 para P-256, 48 para P-384)
     * @return assinatura r||s
     * @throws SignatureException se o formato não for válido
     */
    public static byte[] toPlain(byte[] der, int fieldSize) throws SignatureException {
        try {
            int[] pos = {0};
            if ((der[pos[0]++] & 0xFF) != 0x30) {
                throw new SignatureException("Não é uma SEQUENCE");
            }
            readLength(der, pos);
            byte[] r = readInteger(der, pos);
            byte[] s = readInteger(der, pos);
            byte[] out = new byte[2 * fieldSize];
            copyUnsigned(r, out, 0, fieldSize);
            copyUnsigned(s, out, fieldSize, fieldSize);
            return out;
        } catch (ArrayIndexOutOfBoundsException ex) {
            throw new SignatureException("Assinatura DER inválida", ex);
        }
    }

    private static boolean isDER(byte[] data) {
        try {
            int[] pos = {1};
            int len = readLength(data, pos);
            if (pos[0] + len != data.length) {
                return false;
            }
            readInteger(data, pos);
            readInteger(data, pos);
            return pos[0] == data.length;
        } catch (SignatureException | ArrayIndexOutOfBoundsException ex) {
            return false;
        }
    }

    private static void copyUnsigned(byte[] value, byte[] out, int offset, int size) throws SignatureException {
        int start = 0;
        while (start < value.length - 1 && value[start] == 0) {
            start++;
        }
        int len = value.length - start;
        if (len > size) {
            throw new SignatureException("Valor excede o tamanho do campo");
        }
        System.arraycopy(value, start, out, offset + size - len, len);
    }

    private static byte[] readInteger(byte[] der, int[] pos) throws SignatureException {
        if ((der[pos[0]++] & 0xFF) != 0x02) {
            throw new SignatureException("INTEGER esperado");
        }
        int len = readLength(der, pos);
        byte[] v = Arrays.copyOfRange(der, pos[0], pos[0] + len);
        if (v.length != len) {
            throw new SignatureException("INTEGER truncado");
        }
        pos[0] += len;
        return v;
    }

    private static int readLength(byte[] der, int[] pos) throws SignatureException {
        int len = der[pos[0]++] & 0xFF;
        if (len < 0x80) {
            return len;
        }
        int n = len & 0x7F;
        if (n == 0 || n > 2) {
            throw new SignatureException("Comprimento DER inválido");
        }
        len = 0;
        for (int i = 0; i < n; i++) {
            len = (len << 8) | (der[pos[0]++] & 0xFF);
        }
        return len;
    }

    private static void writeTLV(ByteArrayOutputStream out, int tag, byte[] value) {
        out.write(tag);
        if (value.length < 0x80) {
            out.write(value.length);
        } else if (value.length < 0x100) {
            out.write(0x81);
            out.write(value.length);
        } else {
            out.write(0x82);
            out.write(value.length >> 8);
            out.write(value.length & 0xFF);
        }
        out.write(value, 0, value.length);
    }
}
