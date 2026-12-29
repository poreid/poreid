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

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * Metadados e foto do cidadão
 * @author POReID
 */
public final class CitizenCardPhotoAttributes {
    private boolean isdataLoaded = false;
    private FaceImageRecordFormat firf;
    private byte[] photo;
    private final byte[] data;
    private byte[] digest;
    private final boolean cc2;
    private int imageOffset = 80; // posição da imagem jpeg2000 dentro de "photo"
    
    
    protected CitizenCardPhotoAttributes(byte[] data){
        this(data, false);
    }
    
    /**
     * @param data dados lidos do cartão
     * @param cc2 true se os dados são o DG2 (ICAO LDS) de um Cartão de Cidadão 2.0
     */
    protected CitizenCardPhotoAttributes(byte[] data, boolean cc2){
        this.data = data;
        this.cc2 = cc2;
    }
    
    /**
     * Retorna metadados da imagem do cidadão - descritos na ISO/IEC 19794-5
     * @return metadados da imagem do cidadão
     */
    public FaceImageRecordFormat getFaceImageRecordFormat() {
        checkNLoad();
        return firf;
    }
    
    /**
     * Retorna a o foto do cidadão em formato jpeg2000
     * @return foto do cidadão
     */
    public byte[] getPhoto() {
        checkNLoad();        
        return Arrays.copyOfRange(photo, imageOffset, photo.length);
    }
    
    /**
     * Retorna a o foto do cidadão em formato jpeg2000 prefixada pelo header CBEFF
     * @return foto do cidadão prefixada pelo header CBEFF
     */
    public byte[] getPhotoAndCBEFF(){
        checkNLoad();        
        return Arrays.copyOf(photo, photo.length);
    }
    
    /**
     * Retorna atributos e foto do cidadão tal como lidos do cartão
     * @return atributos e foto do cidadão
     */
    public byte[] getRawData(){
        return Arrays.copyOf(data, data.length);
    }
    
    
    /**
     * Retorna o resumo criptográfico da fotografia do cidadão
     * @return resumo criptográfico SHA-256
     * @throws java.security.NoSuchAlgorithmException
     */
    public byte[] generateDigest() throws NoSuchAlgorithmException {
        checkNLoad();

        if (null == digest) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(firf.getCbeff());
            md.update(firf.getFacialRecordHeader());
            md.update(firf.getFacialRecordData());
            md.update(Arrays.copyOfRange(photo,imageOffset,photo.length));
            
            digest = md.digest();
        }
        
        return digest;
    }
    
          
    private void checkNLoad(){
        if (!isdataLoaded){
            if (cc2) {
                parseCC2(data);
            } else {
                parse(data);
            }
        }
    }
    
    
    /*
     * CC 2.0: DG2 (ICAO 9303) 75 -> 7F61 -> 02 / 7F60 -> A1 (BHT) / 5F2E (bloco de dados biométricos)
     * O bloco 5F2E contém o registo ISO/IEC 19794-5: cabeçalho (14 bytes), informação facial (20 + 8 * nº pontos)
     * e informação da imagem (12 bytes), seguidos da imagem jpeg2000.
     */
    private void parseCC2(byte[] data) {
        final int HEADER_LEN = 14;
        final int FACIAL_INFO_LEN = 20;
        final int FEATURE_POINT_LEN = 8;
        final int IMAGE_INFO_LEN = 12;
        int cbeffStart = 0;
        int tagOffset = -1;
        
        for (int i = 0; i + 1 < data.length; i++) {
            if (0x7F == (data[i] & 0xff) && 0x61 == (data[i + 1] & 0xff)) {
                cbeffStart = i;
                break;
            }
        }
        for (int i = cbeffStart; i + 2 < data.length; i++) {
            if (0x5F == (data[i] & 0xff) && 0x2E == (data[i + 1] & 0xff)) {
                tagOffset = i;
                break;
            }
        }
        if (tagOffset < 0) {
            throw new IllegalArgumentException("Bloco de dados biométricos (5F2E) não encontrado");
        }
        
        int lenByte = data[tagOffset + 2] & 0xff;
        int valueStart, valueLen;
        if (lenByte < 0x80) {
            valueLen = lenByte;
            valueStart = tagOffset + 3;
        } else {
            int n = lenByte & 0x7f;
            valueLen = 0;
            for (int k = 0; k < n; k++) {
                valueLen = (valueLen << 8) | (data[tagOffset + 3 + k] & 0xff);
            }
            valueStart = tagOffset + 3 + n;
        }
        int valueEnd = Math.min(data.length, valueStart + valueLen);
        
        int featurePoints = ((data[valueStart + HEADER_LEN + 4] & 0xff) << 8) | (data[valueStart + HEADER_LEN + 5] & 0xff);
        int facialDataLen = FACIAL_INFO_LEN + FEATURE_POINT_LEN * featurePoints + IMAGE_INFO_LEN;
        
        firf = new FaceImageRecordFormat(Arrays.copyOfRange(data, cbeffStart, valueStart),
                Arrays.copyOfRange(data, valueStart, valueStart + HEADER_LEN),
                Arrays.copyOfRange(data, valueStart + HEADER_LEN, valueStart + HEADER_LEN + facialDataLen));
        
        photo = Arrays.copyOfRange(data, cbeffStart, valueEnd);
        imageOffset = valueStart - cbeffStart + HEADER_LEN + facialDataLen;
        isdataLoaded = true;
    }
    
    /* CBEFF - Para futura referência - NISTIR 6529-A pag. 26, iso/iec 7816-11 pag. 20
    TAG                                                                     Length                  Value
    7f61    - Biometric Information Group Template                          (base 256)              BIT group template   
    02      - Número de BITs no grupo                                       1                       1
    7f60    - Biometric Information Template #1                             (base 256)              Biometric Information Template
    A1      - Biometric Header Template (BHT) in compliance with CBEFF      tamanho do header       BHT
    81      - Biometric type                                                1-3                     02      (Facial features)
    82      - Biometric subtype                                             1                       0       (No information given)
    87      - Format owner of the biometric verification data www.ibia.org  2                       0101    (ISO/IEC JTC 1 SC 37-Biometrics)
    88      - Format type of biometric verification data                    2                       0501    (Face Image Format)
    */
    private void parse(byte[] data) {
        int offset;
        
        firf = new FaceImageRecordFormat(Arrays.copyOf(data, 34), Arrays.copyOfRange(data, 34, 48), Arrays.copyOfRange(data, 48, 80));
        if (0x7f == data[0] && 0x61 == data[1] && 0x82 == (int) (data[2] & 0xff)) { // Long form: Application 97 (0x61)
            offset = (int) (data[3] & 0xff) * 256 + (int) (data[4] & 0xff) + 4;     // base 256 + deslocamento            
        } else {
            for (offset = data.length - 1; offset > 80; offset--) {
                if ((byte) 0xff == data[offset - 1] && (byte) 0xd9 == data[offset]) {
                    break;
                }
            }
        }

        photo = Arrays.copyOfRange(data, 0/*80*/, offset + 1); //RUIM: a applet envia os primeiros 80 bytes, logo este componente tem de trabalhar da mesma forma...
        isdataLoaded = true;
    }
}
