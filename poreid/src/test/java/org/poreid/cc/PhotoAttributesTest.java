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

import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoAttributesTest {

    /* CC 1.0: sem cabeçalho 7F61 longo, a imagem termina no marcador FFD9 (antes falhava com ArrayIndexOutOfBounds) */
    @Test
    public void legacyPhotoWithoutLengthHeader() {
        byte[] data = new byte[200];
        for (int i = 80; i < 150; i++) {
            data[i] = (byte) i;
        }
        data[150] = (byte) 0xFF;
        data[151] = (byte) 0xD9;
        CitizenCardPhotoAttributes p = new CitizenCardPhotoAttributes(data);
        byte[] photo = p.getPhoto();
        assertEquals(72, photo.length);
        assertEquals((byte) 0xD9, photo[photo.length - 1]);
    }

    @Test
    public void cc2Photo() throws Exception {
        CitizenCardPhotoAttributes p = new CitizenCardPhotoAttributes(org.poreid.cc.ias5.CC2TestData.dg2(), true);
        assertArrayEquals(org.poreid.cc.ias5.CC2TestData.JP2_IMAGE, p.getPhoto());
    }
}
