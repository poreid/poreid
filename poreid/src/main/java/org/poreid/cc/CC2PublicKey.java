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
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EllipticCurve;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import org.poreid.common.TLV;

/**
 * Descodifica a chave pública EC do Cartão de Cidadão 2.0 (objeto 7F49 do DG13,
 * com parâmetros explícitos da curva: 81 p, 82 a, 83 b, 84 G, 85 n, 86 Q, 87 cofator).
 * @author POReID
 */
final class CC2PublicKey {

    private CC2PublicKey() {
    }

    static PublicKey decode(TLV template) throws InvalidKeySpecException, NoSuchAlgorithmException {
        if (null == template) {
            throw new InvalidKeySpecException("Chave pública do cartão não encontrada no ficheiro de identificação");
        }

        BigInteger p = positive(template, 0x81);
        BigInteger a = positive(template, 0x82);
        BigInteger b = positive(template, 0x83);
        ECPoint g = point(value(template, 0x84));
        BigInteger n = positive(template, 0x85);
        ECPoint q = point(value(template, 0x86));
        TLV h = template.getChild(0x87);
        int cofactor = (null == h) ? 1 : new BigInteger(1, h.getValue()).intValue();

        final ECParameterSpec params = new ECParameterSpec(new EllipticCurve(new ECFieldFp(p), a, b), g, n, cofactor);
        final ECPublicKeySpec spec = new ECPublicKeySpec(q, params);

        try {
            return KeyFactory.getInstance("EC").generatePublic(spec);
        } catch (InvalidKeySpecException ex) {
            // a curva não é suportada pelo fornecedor JCA instalado (ex: brainpool em Java 16+)
            return new RawECPublicKey(spec);
        }
    }

    private static byte[] value(TLV template, int tag) throws InvalidKeySpecException {
        TLV t = template.getChild(tag);
        if (null == t) {
            throw new InvalidKeySpecException("Componente " + Integer.toHexString(tag) + " da chave pública em falta");
        }
        return t.getValue();
    }

    private static BigInteger positive(TLV template, int tag) throws InvalidKeySpecException {
        return new BigInteger(1, value(template, tag));
    }

    private static ECPoint point(byte[] encoded) throws InvalidKeySpecException {
        if (encoded.length < 3 || encoded[0] != 0x04 || (encoded.length - 1) % 2 != 0) {
            throw new InvalidKeySpecException("Ponto EC não está no formato não comprimido");
        }
        int len = (encoded.length - 1) / 2;
        return new ECPoint(new BigInteger(1, Arrays.copyOfRange(encoded, 1, 1 + len)),
                new BigInteger(1, Arrays.copyOfRange(encoded, 1 + len, encoded.length)));
    }

    /**
     * Chave pública EC sem codificação X.509, para curvas não suportadas pelo fornecedor JCA.
     */
    private static final class RawECPublicKey implements ECPublicKey {
        private static final long serialVersionUID = 1L;
        private final ECPublicKeySpec spec;

        RawECPublicKey(ECPublicKeySpec spec) {
            this.spec = spec;
        }

        @Override
        public ECPoint getW() {
            return spec.getW();
        }

        @Override
        public String getAlgorithm() {
            return "EC";
        }

        @Override
        public String getFormat() {
            return null;
        }

        @Override
        public byte[] getEncoded() {
            return null;
        }

        @Override
        public ECParameterSpec getParams() {
            return spec.getParams();
        }
    }
}
