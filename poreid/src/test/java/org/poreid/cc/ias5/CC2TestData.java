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

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.util.Arrays;

/**
 * Dados de teste com a estrutura dos ficheiros do Cartão de Cidadão 2.0 (valores fictícios).
 */
public final class CC2TestData {

    public static final String MRZ = "I<PRT000000000<ZZ00<<<<<<<<<<<"
                                   + "9001011M3001012PRT<<<<<<<<<<<6"
                                   + "TESTE<<CIDADAO<FICTICIO<<<<<<<";
    public static final byte[] JP2_IMAGE = concat(new byte[]{0x00, 0x00, 0x00, 0x0C, 0x6A, 0x50, 0x20, 0x20, 0x0D, 0x0A, (byte) 0x87, 0x0A}, filler(600));

    private static KeyStore keyStore;

    private CC2TestData() {
    }

    public static synchronized KeyStore keyStore() throws Exception {
        if (null == keyStore) {
            keyStore = KeyStore.getInstance("PKCS12");
            try (InputStream in = CC2TestData.class.getResourceAsStream("test-ec.p12")) {
                keyStore.load(in, "poreid".toCharArray());
            }
        }
        return keyStore;
    }

    public static X509Certificate certificate() throws Exception {
        return (X509Certificate) keyStore().getCertificate("test");
    }

    public static PrivateKey privateKey() throws Exception {
        return (PrivateKey) keyStore().getKey("test", "poreid".toCharArray());
    }

    /** DG13 - ficheiro de identificação */
    public static byte[] dg13() throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(tlv(0xC0, "República Portuguesa"));
        b.write(tlv(0xC1, "PRT"));
        b.write(tlv(0xC2, "Cartão de Cidadão"));
        b.write(tlv(0xC3, "000000000 0 ZZ0"));
        b.write(tlv(0xC4, "005.001.01"));
        b.write(tlv(0xC5, "01 01 2025"));
        b.write(tlv(0xC6, "Lisboa"));
        b.write(tlv(0xC7, "01 01 2035"));
        b.write(tlv(0xC8, "Fictício Teste"));
        b.write(tlv(0xC9, "Cidadão"));
        b.write(tlv(0xCA, "M"));
        b.write(tlv(0xCB, "PRT"));
        b.write(tlv(0xCC, "01 01 1990"));
        b.write(tlv(0xCD, "1,80"));
        b.write(tlv(0xD0, "00000000"));
        b.write(tlv(0xD1, "Teste"));
        b.write(tlv(0xD2, "Pai"));
        b.write(tlv(0xD3, "Teste"));
        b.write(tlv(0xD4, "Mãe"));
        b.write(tlv(0xD5, "999999990"));
        b.write(tlv(0xD6, "11111111111"));
        b.write(tlv(0xD7, "222222222"));
        // 0xD8 (indicações eventuais) é opcional e não é incluído
        b.write(publicKeyTemplate((ECPublicKey) certificate().getPublicKey()));
        return tlv(0x6D, b.toByteArray());
    }

    /** 7F49 - chave pública EC com parâmetros explícitos */
    public static byte[] publicKeyTemplate(ECPublicKey key) throws Exception {
        ECParameterSpec p = key.getParams();
        int size = (p.getCurve().getField().getFieldSize() + 7) / 8;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        // OID id-ecPublicKey 1.2.840.10045.2.1
        b.write(new byte[]{0x06, 0x07, 0x2A, (byte) 0x86, 0x48, (byte) 0xCE, 0x3D, 0x02, 0x01});
        b.write(tlv(0x81, unsigned(((ECFieldFp) p.getCurve().getField()).getP(), size)));
        b.write(tlv(0x82, unsigned(p.getCurve().getA(), size)));
        b.write(tlv(0x83, unsigned(p.getCurve().getB(), size)));
        b.write(tlv(0x84, point(p.getGenerator(), size)));
        b.write(tlv(0x85, unsigned(p.getOrder(), size)));
        b.write(tlv(0x86, point(key.getW(), size)));
        b.write(tlv(0x87, new byte[]{(byte) p.getCofactor()}));
        return tlv(0x7F49, b.toByteArray());
    }

    /** DG1 - MRZ */
    public static byte[] dg1() throws Exception {
        return tlv(0x61, tlv(0x5F1F, MRZ));
    }

    /** DG2 - fotografia (ICAO 9303 / ISO 19794-5) */
    public static byte[] dg2() throws Exception {
        ByteArrayOutputStream iso = new ByteArrayOutputStream();
        // cabeçalho (14): "FAC\0", versão "010\0", comprimento do registo (4), nº de imagens (2)
        iso.write(new byte[]{'F', 'A', 'C', 0, '0', '1', '0', 0});
        int recordLength = 14 + 20 + 12 + JP2_IMAGE.length;
        iso.write(new byte[]{(byte) (recordLength >> 24), (byte) (recordLength >> 16), (byte) (recordLength >> 8), (byte) recordLength, 0, 1});
        // informação facial (20): comprimento do bloco (4), nº pontos característicos (2) = 0, restantes 14 bytes
        int blockLength = 20 + 12 + JP2_IMAGE.length;
        iso.write(new byte[]{(byte) (blockLength >> 24), (byte) (blockLength >> 16), (byte) (blockLength >> 8), (byte) blockLength, 0, 0});
        iso.write(new byte[]{1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        // informação da imagem (12): tipo, tipo de dados (01 = jpeg2000), largura, altura, ...
        iso.write(new byte[]{1, 1, 0x01, (byte) 0xA4, 0x02, 0x0B, 0, 0, 0, 0, 0, 0});
        iso.write(JP2_IMAGE);

        byte[] bht = tlv(0xA1, concat(new byte[]{(byte) 0x81, 1, 2, (byte) 0x82, 1, 0, (byte) 0x87, 2, 1, 1, (byte) 0x88, 2, 5, 1}));
        byte[] bit = tlv(0x7F60, concat(bht, tlv(0x5F2E, iso.toByteArray())));
        byte[] group = tlv(0x7F61, concat(new byte[]{0x02, 0x01, 0x01}, bit));
        return tlv(0x75, group);
    }

    /** EF.SOD (apenas um objeto CMS com conteúdo fictício) */
    public static byte[] sod() throws Exception {
        return tlv(0x77, tlv(0x30, filler(300)));
    }

    /** Dados CPLC devolvidos por GET DATA 9F7F */
    public static byte[] cplc() {
        byte[] data = new byte[45];
        data[0] = (byte) 0x9F;
        data[1] = 0x7F;
        data[2] = 0x2A;
        for (int i = 0; i < 8; i++) {
            data[13 + i] = (byte) (0xA0 + i);
        }
        return data;
    }

    public static byte[] tlv(int tag, String value) throws Exception {
        return tlv(tag, value.getBytes(StandardCharsets.UTF_8));
    }

    public static byte[] tlv(int tag, byte[] value) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (tag > 0xFF) {
            b.write(tag >> 8);
        }
        b.write(tag & 0xFF);
        int len = value.length;
        if (len < 0x80) {
            b.write(len);
        } else if (len < 0x100) {
            b.write(0x81);
            b.write(len);
        } else {
            b.write(0x82);
            b.write(len >> 8);
            b.write(len & 0xFF);
        }
        b.write(value);
        return b.toByteArray();
    }

    public static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            b.write(p, 0, p.length);
        }
        return b.toByteArray();
    }

    private static byte[] filler(int n) {
        byte[] f = new byte[n];
        for (int i = 0; i < n; i++) {
            f[i] = (byte) (i * 7 + 3);
        }
        return f;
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

    private static byte[] point(ECPoint p, int size) {
        return concat(new byte[]{0x04}, unsigned(p.getAffineX(), size), unsigned(p.getAffineY(), size));
    }
}
