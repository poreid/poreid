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

import java.awt.Image;
import org.poreid.CertificateChainNotFound;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.security.InvalidKeyException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.SignatureException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.ImageIcon;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import org.poreid.config.POReIDConfig;

/**
 *
 * @author POReID
 */
public class Util {
    
    
    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();
    
    
    public static byte[] hexToBytes(String hexString) {
        final int len = hexString.length();
        if (len % 2 != 0) {
            throw new IllegalArgumentException("hexBinary needs to be even-length: " + hexString);
        }
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int h = Character.digit(hexString.charAt(i), 16);
            int l = Character.digit(hexString.charAt(i + 1), 16);
            if (h < 0 || l < 0) {
                throw new IllegalArgumentException("contains illegal character for hexBinary: " + hexString);
            }
            out[i / 2] = (byte) ((h << 4) | l);
        }
        return out;
    }

    
    public static String bytesToHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(HEX_DIGITS[(x >> 4) & 0xF]).append(HEX_DIGITS[x & 0xF]);
        }
        return sb.toString();
    }

    
    public static String prettyBytesToHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte _b : b) {
            sb.append(String.format("%02x", _b));
            sb.append(" ");
        }

        return sb.toString().toUpperCase().trim();
    }

    
    public static void prettyPrintBytesToHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte _b : b) {
            sb.append(String.format("%02x", _b));
            sb.append(" ");
        }

        System.out.println(sb.toString().toUpperCase());
    }

    
    public static void prettyPrintBytesToHex(String msg, byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte _b : b) {
            sb.append(String.format("%02x", _b));
            sb.append(" ");
        }

        System.out.println(msg + sb.toString().toUpperCase().trim());
    }

    
    public static void prettyPrintBytesToHex(String startMsg, byte[] b, String endMsg) {
        StringBuilder sb = new StringBuilder();
        for (byte _b : b) {
            sb.append(String.format("%02x", _b));
            sb.append(" ");
        }

        System.out.println(startMsg + sb.toString().toUpperCase().trim() + endMsg);
    }

    
    public static X509Certificate readCertificate(File f) throws CertificateException, FileNotFoundException, IOException {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate cert = null;
        try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(f))) {
            if (in.available() > 0) {
                cert = (X509Certificate) cf.generateCertificate(in);
            }
        }
        return cert;
    }

    
    public static byte[] toByteArray(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int reads = is.read();

        while (reads != -1) {
            baos.write(reads);
            reads = is.read();
        }

        return baos.toByteArray();
    }

    
    public static boolean isCertificateSelfSigned(X509Certificate cert) throws CertificateException, NoSuchAlgorithmException, NoSuchProviderException {  
        try {
            cert.verify(cert.getPublicKey());
            return true;
        } catch (SignatureException | InvalidKeyException ex) {
            return false;
        }
    }
    
    
    /**
     * Constrói a cadeia de certificação de um certificado a partir dos certificados existentes no keystore.
     * A cadeia é construída pelo nome do emissor e verificação da assinatura, sem considerar as datas de validade
     * (as ECs intermédias podem ter expirado entretanto). A âncora de confiança (certificado auto-assinado) não é incluída.
     * @param client certificado
     * @param ks keystore com as ECs intermédias e de raiz
     * @return cadeia de certificação, começando no certificado indicado
     * @throws CertificateChainNotFound se não for possível chegar a um certificado de raiz do keystore
     */
    public static List<? extends X509Certificate> getCertificateChain(X509Certificate client, KeyStore ks) throws CertificateChainNotFound{ 
        try {
            List<X509Certificate> candidates = new ArrayList<>();
            Enumeration<String> enumeration = ks.aliases();
            while (enumeration.hasMoreElements()) {
                Certificate c = ks.getCertificate(enumeration.nextElement());
                if (c instanceof X509Certificate) {
                    candidates.add((X509Certificate) c);
                }
            }
            
            List<X509Certificate> chain = new ArrayList<>();
            chain.add(client);
            if (buildChain(chain, candidates)) {
                return chain;
            }
        } catch (KeyStoreException ex) {
            throw new CertificateChainNotFound("Não foi possivel gerar a cadeia de certificação", ex);
        }
        throw new CertificateChainNotFound("Não foi gerada a cadeia de certificação para o certificado com o subject: "+client.getSubjectX500Principal().getName());
    }
    
    
    private static boolean buildChain(List<X509Certificate> chain, List<X509Certificate> candidates) {
        X509Certificate current = chain.get(chain.size() - 1);
        if (chain.size() > 10) {
            return false;
        }
        for (X509Certificate issuer : candidates) {
            if (!issuer.getSubjectX500Principal().equals(current.getIssuerX500Principal()) || chain.contains(issuer)) {
                continue;
            }
            try {
                current.verify(issuer.getPublicKey());
            } catch (GeneralSecurityException ex) {
                continue;
            }
            boolean selfSigned;
            try {
                selfSigned = issuer.getSubjectX500Principal().equals(issuer.getIssuerX500Principal()) && isCertificateSelfSigned(issuer);
            } catch (GeneralSecurityException ex) {
                selfSigned = false;
            }
            if (selfSigned) {
                return true; // âncora de confiança - não incluída na cadeia
            }
            chain.add(issuer);
            if (buildChain(chain, candidates)) {
                return true;
            }
            chain.remove(chain.size() - 1);
        }
        return false;
    }
    
    
    /* martelada para não fazer parse de asn1 e incluir um porradão de tralha */     
    public static String extractFromASN1(byte[] asn1, int offset, int length) {
        StringBuilder sb = new StringBuilder(length * 2);
        for (int i = offset; i < offset + length; i++) {
            sb.append(String.format("%02x", asn1[i]));
        }
        return sb.toString();
    }
    
    
    /* ideia em http://stackoverflow.com/a/10650881/82609 */
    public static long getDateDiff(Date initialDate, Date finalDate, TimeUnit timeUnit) {        
        return timeUnit.convert(finalDate.getTime() - initialDate.getTime(), TimeUnit.MILLISECONDS);
    }
    
    
    public static void setLookAndFeel() throws ClassNotFoundException, InstantiationException, IllegalAccessException, UnsupportedLookAndFeelException {
        LookAndFeel lnf = UIManager.getLookAndFeel();
        if (null == lnf || lnf.getName().equalsIgnoreCase(POReIDConfig.LAF_SHORT_NAME)) {
            UIManager.setLookAndFeel(POReIDConfig.LAF);
        }
    }
    
    
    public static Image getImage(String path) {

        try (InputStream is = Util.class.getResourceAsStream(path)){
            ImageIcon icon = new ImageIcon(toByteArray(is));
            return icon.getImage();
        } catch (IOException ex) {
            Logger.getLogger(Util.class.getName()).log(Level.SEVERE, null, ex);
        }
        return null;
    }
    
    
    public static List<Image> getIconImages(){
        return Arrays.asList(
                Util.getImage("/org/poreid/images/icone_16x16.png"),
                Util.getImage("/org/poreid/images/icone_32x32.png"),
                Util.getImage("/org/poreid/images/icone_48x48.png"),
                Util.getImage("/org/poreid/images/icone_64x64.png"),
                Util.getImage("/org/poreid/images/icone_128x128.png"));
    }
}
