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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;
import org.poreid.CacheStatus;
import org.poreid.PkAlias;
import org.poreid.cc.CitizenCardIdAttributes;
import org.poreid.cc.CitizenCardPhotoAttributes;
import org.poreid.common.Util;
import org.poreid.config.POReIDConfig;
import org.poreid.crypto.POReIDPrivateKey;
import org.poreid.crypto.POReIDProvider;

/**
 * Testes do suporte ao Cartão de Cidadão 2.0 utilizando um cartão simulado.
 */
public class IAS5CardSimulationTest {

    private static boolean previousPinCache;

    @BeforeClass
    public static void enableExternalPinCache() throws Exception {
        // permite fornecer o PIN por programação, evitando as janelas de diálogo durante os testes
        previousPinCache = POReIDConfig.isExternalPinCachePermitted();
        setExternalPinCache(true);
    }

    @AfterClass
    public static void restoreExternalPinCache() throws Exception {
        setExternalPinCache(previousPinCache);
    }

    private static void setExternalPinCache(boolean status) throws Exception {
        Field f = POReIDConfig.class.getDeclaredField("config");
        f.setAccessible(true);
        Object config = f.get(null);
        Method m = config.getClass().getDeclaredMethod("setExternalPinCache", boolean.class);
        m.setAccessible(true);
        m.invoke(config, status);
    }

    private static SimulatedIAS5Card newChip() throws Exception {
        SimulatedIAS5Card chip = new SimulatedIAS5Card(CC2TestData.privateKey(), CC2TestData.privateKey(), Util.hexToBytes(SimulatedIAS5Card.ATR_HEX));
        String nd = IAS5SpecificReferences.NATIONAL_DATA_AID;
        String eid = IAS5SpecificReferences.EID_AID;
        chip.putFile(nd, "0101", CC2TestData.dg1());
        chip.putFile(nd, "0102", CC2TestData.dg2());
        chip.putFile(nd, "010D", CC2TestData.dg13());
        chip.putFile(nd, "011D", CC2TestData.sod());
        chip.putFile(eid, "3F005F00EF02", CC2TestData.certificate().getEncoded());
        chip.putFile(eid, "3F005F00EF04", CC2TestData.certificate().getEncoded());
        return chip;
    }

    private static IAS5Card open(SimulatedIAS5Card chip) {
        return new IAS5Card(chip, chip.terminal(), new Locale("pt", "PT"), new CacheStatus(false), Proxy.NO_PROXY, new Date());
    }

    @Test
    public void configuredAtrMapsToIAS5Card() {
        assertEquals(IAS5Card.class.getName(), POReIDConfig.getSmartCardImplementingClassName(SimulatedIAS5Card.ATR_HEX));
    }

    @Test
    public void unknownAtrIsIdentifiedByApplication() throws Exception {
        SimulatedIAS5Card chip = newChip();
        SimulatedIAS5Card unknownAtr = new SimulatedIAS5Card(CC2TestData.privateKey(), CC2TestData.privateKey(), Util.hexToBytes("3BFF9600008131FE4380318065B085050011120FFF829000E2"));
        Method probe = org.poreid.CardFactory.class.getDeclaredMethod("probeApplications", org.poreid.pcscforjava.Card.class);
        probe.setAccessible(true);
        assertEquals(IAS5Card.class.getName(), probe.invoke(null, unknownAtr));
        assertEquals(IAS5Card.class.getName(), probe.invoke(null, chip));
    }

    @Test
    public void readsIdentificationData() throws Exception {
        try (IAS5Card card = open(newChip())) {
            assertTrue(card.isCC2());
            CitizenCardIdAttributes id = card.getID();
            assertTrue(id.isCC2());
            assertEquals("Cidadão", id.getName());
            assertEquals("Fictício Teste", id.getSurname());
            assertEquals("Cidadão Fictício Teste", id.getCitizenFullName());
            assertEquals("000000000 0 ZZ0", id.getDocumentNumber());
            assertEquals("00000000", id.getCivilianIdNumber());
            assertEquals("999999990", id.getTaxNo());
            assertEquals("11111111111", id.getSocialSecurityNo());
            assertEquals("222222222", id.getHealthNo());
            assertEquals("01 01 1990", id.getDateOfBirth());
            assertEquals("01 01 2035", id.getValidityEndDate());
            assertEquals("01 01 2025", id.getValidityBeginDate());
            assertEquals("Lisboa", id.getLocalofRequest());
            assertEquals("PRT", id.getCountry());
            assertEquals("Mãe", id.getGivenNameMother());
            assertEquals("Pai", id.getGivenNameFather());
            assertEquals("M", id.getGender());
            assertEquals("1,80", id.getHeigh());
            assertEquals("", id.getAccidentalIndications());
            assertEquals("", id.getDocumentNumberPAN());
            assertEquals(CC2TestData.MRZ.substring(0, 30).trim(), id.getMrz1());
            assertEquals(CC2TestData.MRZ.substring(30, 60).trim(), id.getMrz2());
            assertEquals(CC2TestData.MRZ.substring(60, 90).trim(), id.getMrz3());
            assertEquals(32, id.generateDigest().length);
            assertTrue(card.getTooltip().contains("Cidadão Fictício Teste"));
        }
    }

    @Test
    public void readsPhoto() throws Exception {
        try (IAS5Card card = open(newChip())) {
            CitizenCardPhotoAttributes photo = card.getPhotoData();
            assertArrayEquals(CC2TestData.JP2_IMAGE, photo.getPhoto());
            assertEquals(14, photo.getFaceImageRecordFormat().getFacialRecordHeader().length);
            assertEquals('F', photo.getFaceImageRecordFormat().getFacialRecordHeader()[0]);
            assertEquals(32, photo.getFaceImageRecordFormat().getFacialRecordData().length);
            assertEquals(32, photo.generateDigest().length);
        }
    }

    @Test
    public void readsCardPublicKeyAndSod() throws Exception {
        try (IAS5Card card = open(newChip())) {
            PublicKey pk = card.getPublicKey();
            assertTrue(pk instanceof ECPublicKey);
            assertEquals(((ECPublicKey) CC2TestData.certificate().getPublicKey()).getW(), ((ECPublicKey) pk).getW());
            assertArrayEquals(CC2TestData.sod(), card.getSOD());
        }
    }

    @Test
    public void readsCertificates() throws Exception {
        try (IAS5Card card = open(newChip())) {
            X509Certificate auth = card.getAuthenticationCertificate();
            X509Certificate sign = card.getQualifiedSignatureCertificate();
            assertEquals(CC2TestData.certificate(), auth);
            assertEquals(CC2TestData.certificate(), sign);
        }
    }

    @Test(expected = org.poreid.POReIDException.class)
    public void addressIsNotOnTheChip() throws Exception {
        try (IAS5Card card = open(newChip())) {
            card.getAddress("1234".getBytes(StandardCharsets.US_ASCII));
        }
    }

    @Test(expected = org.poreid.SmartCardFileException.class)
    public void noPersonalNotes() throws Exception {
        try (IAS5Card card = open(newChip())) {
            card.readPersonalNotes();
        }
    }

    @Test
    public void signsWithQualifiedSignatureKeyThroughJcaProvider() throws Exception {
        SimulatedIAS5Card chip = newChip();
        try (IAS5Card card = open(chip)) {
            POReIDPrivateKey key = new POReIDPrivateKey(card, PkAlias.ASSINATURA, SimulatedIAS5Card.PIN.getBytes(StandardCharsets.US_ASCII));
            assertEquals("EC", key.getAlgorithm());

            byte[] document = "Documento a assinar".getBytes(StandardCharsets.UTF_8);
            Signature signer = Signature.getInstance("SHA256withECDSA", new POReIDProvider());
            signer.initSign(key);
            signer.update(document);
            byte[] signature = signer.sign();

            assertEquals(0x44, chip.getMseAlgorithm()); // ECDSA com SHA-256
            assertEquals(0x08, chip.getMseKey());       // chave de assinatura qualificada
            assertTrue("sessão do PIN deve ser terminada", chip.getLog().contains("0020FF82"));

            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(CC2TestData.certificate().getPublicKey());
            verifier.update(document);
            assertTrue(verifier.verify(signature));
        }
    }

    @Test(expected = java.security.InvalidKeyException.class)
    public void rsaAlgorithmIsRejectedForCC2Key() throws Exception {
        try (IAS5Card card = open(newChip())) {
            Signature signer = Signature.getInstance("SHA256withRSA", new POReIDProvider());
            signer.initSign(new POReIDPrivateKey(card, PkAlias.ASSINATURA, null));
        }
    }

    @Test
    public void signsHashWithAuthenticationKey() throws Exception {
        SimulatedIAS5Card chip = newChip();
        try (IAS5Card card = open(chip)) {
            byte[] hash = MessageDigest.getInstance("SHA-384").digest("abc".getBytes(StandardCharsets.UTF_8));
            byte[] raw = card.sign(hash, SimulatedIAS5Card.PIN.getBytes(StandardCharsets.US_ASCII), "NONE", PkAlias.AUTENTICACAO);
            assertEquals(0x54, chip.getMseAlgorithm()); // ECDSA com resumo de 48 bytes
            assertEquals(0x06, chip.getMseKey());       // chave de autenticação
            assertEquals(64, raw.length);               // r||s em P-256

            Signature verifier = Signature.getInstance("NONEwithECDSAinP1363Format");
            verifier.initVerify(CC2TestData.certificate().getPublicKey());
            verifier.update(hash);
            assertTrue(verifier.verify(raw));
        }
    }

    @Test
    public void pinApdusUseCC2References() throws Exception {
        SimulatedIAS5Card chip = newChip();
        try (IAS5Card card = open(chip)) {
            assertTrue(card.verifyPin(card.getCardSpecificReferences().getCryptoReferences(PkAlias.AUTENTICACAO), SimulatedIAS5Card.PIN.getBytes(StandardCharsets.US_ASCII)));
            assertEquals(3, card.getPinStatus(card.getCardSpecificReferences().getCryptoReferences(PkAlias.ASSINATURA)).availableTries());
            assertTrue(chip.getLog().contains("00A4040C07604632FF000004")); // seleção da aplicação eID antes do PIN
            assertTrue(chip.getLog().contains("00200081 <pin>"));
        }
    }

    @Test
    public void wrongApplicationOrderStillReadsFiles() throws Exception {
        // ler certificado (aplicação eID) e depois dados (aplicação de dados nacionais) e de novo certificado
        try (IAS5Card card = open(newChip())) {
            assertNotNull(card.getAuthenticationCertificate());
            assertNotNull(card.getID().getName());
            assertNotNull(card.getQualifiedSignatureCertificate());
            assertTrue(Arrays.equals(CC2TestData.JP2_IMAGE, card.getPhotoData().getPhoto()));
        }
    }
}
