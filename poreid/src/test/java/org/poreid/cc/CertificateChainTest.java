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

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Enumeration;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import org.poreid.common.Util;

/**
 * Cadeias de certificação a partir do keystore incluído na biblioteca.
 */
public class CertificateChainTest {

    private static KeyStore keystore() throws Exception {
        KeyStore ks = KeyStore.getInstance("JKS");
        try (InputStream in = CertificateChainTest.class.getResourceAsStream("/org/poreid/cc/keystores/poreid.cc.ks")) {
            ks.load(in, null);
        }
        return ks;
    }

    private static X509Certificate find(KeyStore ks, String cnPart) throws Exception {
        Enumeration<String> aliases = ks.aliases();
        while (aliases.hasMoreElements()) {
            X509Certificate c = (X509Certificate) ks.getCertificate(aliases.nextElement());
            if (c.getSubjectX500Principal().getName().contains(cnPart)) {
                return c;
            }
        }
        fail("Certificado não encontrado: " + cnPart);
        return null;
    }

    @Test
    public void cc2SubCAsChainToECRaizEstado002() throws Exception {
        KeyStore ks = keystore();
        for (String subCA : new String[]{"Autenticação do Cartão de Cidadão 0019", "Autenticação do Cartão de Cidadão 0020",
            "Assinatura Digital Qualificada do Cartão de Cidadão 0019", "Assinatura Digital Qualificada do Cartão de Cidadão 0020"}) {
            X509Certificate c = find(ks, subCA);
            assertEquals("EC", c.getPublicKey().getAlgorithm());
            List<? extends X509Certificate> chain = Util.getCertificateChain(c, ks);
            assertTrue(subCA, chain.size() >= 2);
            assertTrue(chain.get(chain.size() - 1).getIssuerX500Principal().getName().contains("ECRaizEstado 002"));
        }
    }

    @Test
    public void chainIsBuiltEvenIfIntermediateCAExpired() throws Exception {
        // "Cartão de Cidadão 003" expirou em abril de 2026; os certificados emitidos durante a sua validade continuam a ter cadeia
        KeyStore ks = keystore();
        X509Certificate subCA = find(ks, "Autenticação do Cartão de Cidadão 0009");
        List<? extends X509Certificate> chain = Util.getCertificateChain(subCA, ks);
        assertTrue(chain.size() >= 2);
    }
}
