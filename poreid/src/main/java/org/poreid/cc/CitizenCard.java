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

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.RSAPublicKeySpec;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.ResourceBundle;
import org.poreid.CacheStatus;
import org.poreid.POReIDException;
import org.poreid.SmartCardFileException;
import org.poreid.dialogs.pindialogs.PinBlockedException;
import org.poreid.dialogs.pindialogs.PinEntryCancelledException;
import org.poreid.dialogs.pindialogs.PinTimeoutException;

/**
 * Fornece a implementação das funcionalidades definidas na interface CitizenData
 * @author POReID
 */
public abstract class CitizenCard extends POReIDCard implements CitizenData{
    private String visibleInfo;
    private String tooltip;
    private String description;
    private final ResourceBundle bundle;
    private CitizenCardIdAttributes ccia = null;
    private CitizenCardPhotoAttributes ccpa = null;
    private CitizenCardAddressAttributes ccaa =  null;
    private byte[] notes = null;
    private byte[] sod = null;
      
    
    protected CitizenCard(CardSpecificReferences csr, CacheStatus cacheStatus) {
        this(csr, cacheStatus, false);
    }
    
    
    /**
     * @param csr referências específicas do cartão
     * @param cacheStatus estado da cache
     * @param cc2 true para o Cartão de Cidadão 2.0 (IAS v5)
     */
    protected CitizenCard(CardSpecificReferences csr, CacheStatus cacheStatus, boolean cc2) {
        super(csr, cacheStatus, cc2);
        bundle = CCConfig.getBundle(CitizenCard.class.getSimpleName(),csr.getLocale());
    }
    
    
    /**
     * Indica se se trata de um Cartão de Cidadão 2.0 (IAS v5, emitido a partir de 2024)
     * @return true se o cartão é um CC 2.0
     */
    public final boolean isCC2(){
        return getFileDescription().cc2;
    }
   
    
    @Override
    public final CitizenCardPhotoAttributes getPhotoData() throws SmartCardFileException {
        try {
            if (null != ccpa){
                return ccpa;
            }
            return ccpa = new CitizenCardPhotoAttributes(readFile(getFileDescription().PHOTO), isCC2());
        } catch (PinTimeoutException | PinEntryCancelledException | PinBlockedException | POReIDException ex) {
            throw new SmartCardFileException("Erro durante a leitura da fotografia. Não foi possivel ler os dados.", ex);
        }
    }

    
    @Override
    public final CitizenCardIdAttributes getID() throws SmartCardFileException {
        try {
            if (null != ccia){
                return ccia;
            }
            if (isCC2()) {
                return ccia = new CitizenCardIdAttributes(readFile(getFileDescription().ID), readMRZ(readFile(getFileDescription().MRZ)));
            }
            return ccia = new CitizenCardIdAttributes(readFile(getFileDescription().ID));
        } catch (PinTimeoutException | PinEntryCancelledException | PinBlockedException | POReIDException ex) {
            throw new SmartCardFileException("Erro durante a leitura da identificação. Não foi possivel ler os dados.", ex);
        }
    }

    
    @Override
    public final CitizenCardAddressAttributes getAddress() throws PinTimeoutException, PinEntryCancelledException, PinBlockedException, POReIDException {
        return getAddress(null);
    }


    /**
     * Obtém a morada do cidadão através do serviço de leitura remota do Estado (tal como o middleware oficial).
     * Requer o PIN de morada e ligação à Internet ({@code morada.cartaodecidadao.pt} / {@code morada2.cartaodecidadao.pt}).
     * Nos cartões IAS 1.01 (anteriores a 2014), que não suportam o protocolo, é lido o ficheiro de morada do chip.
     * @param addressPinCode PIN de morada (apenas utilizado se a cache externa de PIN estiver permitida; caso contrário é pedido ao utilizador)
     * @return morada
     * @throws RemoteAddressException erro na leitura remota (ver {@link RemoteAddressException#getReason()})
     */
    @Override
    public final CitizenCardAddressAttributes getAddress(byte[] addressPinCode) throws PinBlockedException, POReIDException, PinEntryCancelledException, PinTimeoutException {
        if (null != ccaa) {
            return ccaa;
        }
        
        if (!supportsRemoteAddress()) {
            return ccaa = getAddressFromChip(addressPinCode);
        }
        
        RemoteAddressReader reader = new RemoteAddressReader(this);
        return ccaa = isCC2() ? reader.readCC2(addressPinCode) : reader.readCC1(addressPinCode);
    }
    
    
    /**
     * Lê a morada armazenada no chip (apenas Cartão de Cidadão 1.0). Desde 2023 as alterações de morada deixaram de ser
     * gravadas no chip, pelo que esta morada pode estar desatualizada - utilize {@link #getAddress(byte[])}.
     * @param addressPinCode PIN de morada (ver {@link #getAddress(byte[])})
     * @return morada lida do chip
     * @throws POReIDException se o cartão não tiver morada no chip (Cartão de Cidadão 2.0) ou erro na leitura
     */
    public final CitizenCardAddressAttributes getAddressFromChip(byte[] addressPinCode) throws PinBlockedException, POReIDException, PinEntryCancelledException, PinTimeoutException {
        if (isCC2()) {
            throw new POReIDException("No Cartão de Cidadão 2.0 a morada não está armazenada no cartão, apenas pode ser obtida online - utilize getAddress().");
        }
        return new CitizenCardAddressAttributes(readFile(getFileDescription().ADDRESS, addressPinCode));
    }
    
    
    /**
     * Indica se o cartão suporta o protocolo de leitura remota da morada.
     * @return true se suporta
     */
    protected boolean supportsRemoteAddress(){
        return false;
    }

    
    @Override
    public final byte[] readPersonalNotes() throws SmartCardFileException {
        try {
            if (null != notes){
                return notes;
            }
            if (isCC2()) {
                throw new SmartCardFileException("O Cartão de Cidadão 2.0 não dispõe de notas pessoais.");
            }
            return notes = readFile(getFileDescription().NOTES);
        } catch (PinTimeoutException | PinEntryCancelledException | PinBlockedException | POReIDException ex) {
            throw new SmartCardFileException("Erro durante a leitura das notas pessoais. Não foi possivel ler os dados.", ex);
        }
    }
    
    
    @Override
    public final byte[] getSOD() throws SmartCardFileException {
        try {
            if (null != sod){
                return sod;
            }
            return sod = readFile(getFileDescription().SOD);
        } catch (PinTimeoutException | PinEntryCancelledException | PinBlockedException | POReIDException ex) {
            throw new SmartCardFileException("Erro durante a leitura do SOD. Não foi possivel ler os dados.", ex);
        }
    }
    
    
    @Override
    public final String getUIVisibleInfo(){
        if (visibleInfo == null){
            try {
                getID();
            } catch (SmartCardFileException ex) {
                throw new RuntimeException("Erro não é possivel exibir os dados do cartão.", ex);
            }
            visibleInfo = ccia.getCitizenFullName();
        }
        
        return visibleInfo;
    }
    
    
    @Override 
    public final String getTooltip(){
        if (tooltip == null){
            try {
                getID();
            } catch (SmartCardFileException ex) {
                return bundle.getString("tooltip.error");
            }
            tooltip = bundle.getString("name")+": " + ccia.getCitizenFullName()+" * "+bundle.getString("nic")+": "+ccia.getDocumentNumber();
        }
        
        return tooltip;
    }
    
    
    @Override
    public final String getDescription() {
        if (null == description) {
            try {
                getID();
            } catch (SmartCardFileException ex) {
                return bundle.getString("description.error");
            }
            description = MessageFormat.format(bundle.getString("description"), ccia.getCitizenFullName(), ccia.getDocumentNumber());
        }
        
        return description;
    }

    
    @Override
    public final void savePersonalNotes(String notes) throws SmartCardFileException, PinTimeoutException, POReIDException, PinEntryCancelledException, PinBlockedException {
        if (isCC2()) {
            throw new SmartCardFileException("O Cartão de Cidadão 2.0 não dispõe de notas pessoais.");
        }
        byte[] tmp = notes.getBytes(StandardCharsets.UTF_8);
        byte[] notesBytes;
        
        if (tmp.length+1 > getFileDescription().NOTES.getMaximumSize()){
            throw new SmartCardFileException("O tamanho dos dados excede a capacidade das notas pessoais. Tamanho máximo = "+getFileDescription().NOTES.getMaximumSize()+" bytes");
        }
        
        notesBytes = new byte[tmp.length+1];
        System.arraycopy(tmp, 0, notesBytes, 0, tmp.length);
        notesBytes[tmp.length] = '\0';
        
        writeFile(getFileDescription().NOTES, notesBytes);        
    }
    
    
    @Override
    public PublicKey getPublicKey() throws SmartCardFileException, InvalidKeySpecException, NoSuchAlgorithmException {
        try {
            PublicKey pubKey;
            byte[] pk;
            
            if (isCC2()) {
                return CC2PublicKey.decode(getID().getCC2PublicKeyTemplate());
            }

            pk = readFile(getFileDescription().PUBLIC_KEY);

            BigInteger modulus = new BigInteger(1, Arrays.copyOf(pk, 128));
            BigInteger exponent = new BigInteger(1, Arrays.copyOfRange(pk, 128, pk.length));
            RSAPublicKeySpec spec = new RSAPublicKeySpec(modulus, exponent);
            KeyFactory factory = KeyFactory.getInstance(CCConfig.RSA);
            pubKey = factory.generatePublic(spec);
            return pubKey;
        } catch (PinEntryCancelledException | PinBlockedException | POReIDException | PinTimeoutException ex) { 
            throw new SmartCardFileException("Erro durante a leitura da chave pública. Não foi possivel ler os dados.", ex);
        }
    }

    
    /* DG1: 61 L 5F1F L <MRZ> */
    private static String readMRZ(byte[] dg1) {
        org.poreid.common.TLV mrz = org.poreid.common.TLV.find(dg1, 0x5F1F);
        if (null == mrz) {
            return "";
        }
        return new String(mrz.getValue(), StandardCharsets.UTF_8).trim();
    }
}
