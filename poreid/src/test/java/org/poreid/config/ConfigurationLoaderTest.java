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
package org.poreid.config;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * A configuração era lida com JAXB, que não existe no Java 11+.
 */
public class ConfigurationLoaderTest {

    @Test
    public void loadsSupportedSmartCards() {
        assertEquals("org.poreid.cc.gemsafe.GemsafeCard", POReIDConfig.getSmartCardImplementingClassName("3BFF9600008131FE4380318065B085040120120FFF829000D0"));
        assertEquals("org.poreid.cc.ias.IASCard", POReIDConfig.getSmartCardImplementingClassName("3B650000D000540131"));
        assertEquals("org.poreid.cc.ias5.IAS5Card", POReIDConfig.getSmartCardImplementingClassName("3BFF9600008131FE4380318065B085050011120FFF829000E1"));
        assertNull(POReIDConfig.getSmartCardImplementingClassName("3B00"));
        assertTrue(POReIDConfig.getSmartCardCacheStatus("3B650000D000540131").isEnabled());
    }

    @Test
    public void loadsPinPadReaders() {
        assertEquals("org.poreid.pinpad.AcsACR83u", POReIDConfig.getSmartCardReaderImplementingClassName("ACS ACR83U"));
        assertEquals("org.poreid.pinpad.Generic", POReIDConfig.getSmartCardReaderImplementingClassName("Unknown reader"));
        assertFalse(POReIDConfig.getModifyPinSupport("ACS ACR83U", "org.poreid.cc.gemsafe.GemsafeCard"));
        assertTrue(POReIDConfig.getVerifyPinSupport("ACS ACR83U", "org.poreid.cc.ias5.IAS5Card"));
    }

    @Test
    public void loadsGeneralSettings() {
        assertEquals(new Locale("pt", "PT"), POReIDConfig.getDefaultLocale());
        assertFalse(POReIDConfig.isExternalPinCachePermitted());
        assertTrue(POReIDConfig.isTimedInteractionEnabled());
        assertEquals(120, POReIDConfig.timedInteractionPeriod());
        assertEquals(5, POReIDConfig.getCacheThreshold());
    }
}
