package org.poreid.cc;

import org.poreid.POReIDException;

/**
 * Erro na leitura remota da morada (serviço morada.cartaodecidadao.pt / morada2.cartaodecidadao.pt).
 * @author POReID
 */
public class RemoteAddressException extends POReIDException {
    private static final long serialVersionUID = 1L;

    /**
     * Causa do erro (equivalente aos códigos EIDMW_REMOTEADDR_* do middleware oficial)
     */
    public enum Reason {
        /** não foi possível estabelecer ligação ao serviço */
        CONNECTION_ERROR,
        /** o serviço não respondeu dentro do tempo limite */
        CONNECTION_TIMEOUT,
        /** o certificado do servidor não foi validado */
        CERTIFICATE_ERROR,
        /** erro ou resposta inválida do serviço */
        SERVER_ERROR,
        /** o cartão rejeitou um comando do protocolo */
        SMARTCARD_ERROR,
        /** documento ou certificado expirado */
        EXPIRED,
        /** certificado revogado */
        REVOKED,
        /** o cartão não se encontra num estado que permita a leitura da morada (ex: alteração de morada pendente) */
        INVALID_STATE,
        /** erro desconhecido */
        UNKNOWN_ERROR
    }

    private final Reason reason;

    public RemoteAddressException(Reason reason, String detail) {
        super(detail);
        this.reason = reason;
    }

    public RemoteAddressException(Reason reason, String detail, Throwable cause) {
        super(detail, cause);
        this.reason = reason;
    }

    /**
     * @return causa do erro
     */
    public Reason getReason() {
        return reason;
    }
}
