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

import org.junit.Test;
import static org.junit.Assert.*;

public class TLVTest {

    @Test
    public void parsesMultiByteTagsAndLongLengths() {
        // 7F61 82 0131 { 5F2E 82 012C <300 bytes> }
        byte[] header = {0x7F, 0x61, (byte) 0x82, 0x01, 0x31, 0x5F, 0x2E, (byte) 0x82, 0x01, 0x2C};
        byte[] data = new byte[header.length + 300];
        System.arraycopy(header, 0, data, 0, header.length);

        TLV outer = TLV.parse(data, 0);
        assertEquals(0x7F61, outer.getTag());
        assertTrue(outer.isConstructed());
        assertEquals(data.length, outer.getEncodedLength());
        TLV inner = outer.getChild(0x5F2E);
        assertNotNull(inner);
        assertFalse(inner.isConstructed());
        assertEquals(300, inner.getValue().length);
        assertNull(outer.getChild(0x99));
        assertEquals(0x5F2E, TLV.find(data, 0x5F2E).getTag());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsTruncatedData() {
        TLV.parse(new byte[]{0x04, 0x05, 0x01}, 0);
    }
}
