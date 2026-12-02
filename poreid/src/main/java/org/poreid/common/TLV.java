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
package org.poreid.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Analisador minimalista de estruturas BER-TLV (ISO/IEC 7816-4 / ASN.1 BER).
 * Utilizado para os ficheiros do Cartão de Cidadão 2.0 (estrutura ICAO LDS: DG1, DG2, DG13, SOD).
 * @author POReID
 */
public final class TLV {
    private final int tag;
    private final byte[] value;
    private final int encodedLength;

    private TLV(int tag, byte[] value, int encodedLength) {
        this.tag = tag;
        this.value = value;
        this.encodedLength = encodedLength;
    }

    /**
     * Etiqueta (tag) completa, ex: 0x6D, 0x5F1F, 0x7F49
     * @return etiqueta
     */
    public int getTag() {
        return tag;
    }

    /**
     * Valor do objeto
     * @return cópia do valor
     */
    public byte[] getValue() {
        return Arrays.copyOf(value, value.length);
    }

    /**
     * Número total de bytes ocupados pelo objeto (tag + comprimento + valor)
     * @return comprimento codificado
     */
    public int getEncodedLength() {
        return encodedLength;
    }

    /**
     * Indica se o objeto é construído (contém outros objetos TLV)
     * @return true se construído
     */
    public boolean isConstructed() {
        int firstByte = tag;
        while (firstByte > 0xFF) {
            firstByte >>>= 8;
        }
        return (firstByte & 0x20) != 0;
    }

    /**
     * Lê os objetos filhos de um objeto construído.
     * @return lista de objetos filhos
     */
    public List<TLV> getChildren() {
        return parseAll(value, 0, value.length);
    }

    /**
     * Procura um filho direto com a etiqueta indicada.
     * @param childTag etiqueta a procurar
     * @return objeto encontrado ou null
     */
    public TLV getChild(int childTag) {
        for (TLV t : getChildren()) {
            if (t.getTag() == childTag) {
                return t;
            }
        }
        return null;
    }

    /**
     * Lê um objeto TLV a partir da posição indicada.
     * @param data dados
     * @param offset posição inicial
     * @return objeto TLV
     * @throws IllegalArgumentException se a codificação for inválida
     */
    public static TLV parse(byte[] data, int offset) {
        int start = offset;
        if (offset >= data.length) {
            throw new IllegalArgumentException("Fim inesperado dos dados TLV");
        }
        int t = data[offset++] & 0xFF;
        if ((t & 0x1F) == 0x1F) { // etiqueta multi-byte
            int b;
            do {
                if (offset >= data.length) {
                    throw new IllegalArgumentException("Etiqueta TLV truncada");
                }
                b = data[offset++] & 0xFF;
                t = (t << 8) | b;
            } while ((b & 0x80) != 0);
        }
        if (offset >= data.length) {
            throw new IllegalArgumentException("Comprimento TLV em falta");
        }
        int len = data[offset++] & 0xFF;
        if (len == 0x80) {
            throw new IllegalArgumentException("Comprimento indefinido não suportado");
        }
        if ((len & 0x80) != 0) {
            int n = len & 0x7F;
            if (n > 3 || offset + n > data.length) {
                throw new IllegalArgumentException("Comprimento TLV inválido");
            }
            len = 0;
            for (int i = 0; i < n; i++) {
                len = (len << 8) | (data[offset++] & 0xFF);
            }
        }
        if (offset + len > data.length) {
            throw new IllegalArgumentException("Valor TLV truncado (tag " + Integer.toHexString(t) + ")");
        }
        return new TLV(t, Arrays.copyOfRange(data, offset, offset + len), offset + len - start);
    }

    /**
     * Lê uma sequência de objetos TLV, ignorando bytes de enchimento (0x00 / 0xFF) entre objetos.
     * @param data dados
     * @param offset início
     * @param length comprimento
     * @return lista de objetos
     */
    public static List<TLV> parseAll(byte[] data, int offset, int length) {
        List<TLV> list = new ArrayList<>();
        int end = Math.min(data.length, offset + length);
        while (offset < end) {
            int b = data[offset] & 0xFF;
            if (b == 0x00 || b == 0xFF) { // enchimento
                offset++;
                continue;
            }
            TLV t = parse(data, offset);
            list.add(t);
            offset += t.getEncodedLength();
        }
        return Collections.unmodifiableList(list);
    }

    /**
     * Procura (em profundidade) o primeiro objeto com a etiqueta indicada.
     * @param data dados
     * @param searchTag etiqueta
     * @return objeto ou null
     */
    public static TLV find(byte[] data, int searchTag) {
        for (TLV t : parseAll(data, 0, data.length)) {
            TLV found = t.find(searchTag);
            if (null != found) {
                return found;
            }
        }
        return null;
    }

    private TLV find(int searchTag) {
        if (tag == searchTag) {
            return this;
        }
        if (isConstructed()) {
            try {
                for (TLV t : getChildren()) {
                    TLV found = t.find(searchTag);
                    if (null != found) {
                        return found;
                    }
                }
            } catch (IllegalArgumentException ignore) {
                // valor não é TLV válido
            }
        }
        return null;
    }
}
