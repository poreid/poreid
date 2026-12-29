package org.poreid.crypto;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import org.junit.Test;
import static org.junit.Assert.*;

public class ECDSASignatureEncodingTest {

    @Test
    public void plainToDerAndBack() throws Exception {
        for (String curve : new String[]{"secp256r1", "secp384r1", "secp521r1"}) {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec(curve));
            KeyPair kp = kpg.generateKeyPair();
            byte[] data = ("dados " + curve).getBytes("UTF-8");

            for (int i = 0; i < 20; i++) { // vários valores (r ou s com bit mais significativo a 1, zeros à esquerda)
                Signature p1363 = Signature.getInstance("SHA256withECDSAinP1363Format");
                p1363.initSign(kp.getPrivate());
                p1363.update(data);
                byte[] plain = p1363.sign();

                byte[] der = ECDSASignatureEncoding.toDER(plain);
                Signature verifier = Signature.getInstance("SHA256withECDSA");
                verifier.initVerify(kp.getPublic());
                verifier.update(data);
                assertTrue(curve, verifier.verify(der));

                assertArrayEquals(plain, ECDSASignatureEncoding.toPlain(der, plain.length / 2));
                assertArrayEquals("DER já codificado não é alterado", der, ECDSASignatureEncoding.toDER(der));
            }
        }
    }

    @Test(expected = java.security.SignatureException.class)
    public void rejectsOddLength() throws Exception {
        ECDSASignatureEncoding.toDER(new byte[63]);
    }
}
