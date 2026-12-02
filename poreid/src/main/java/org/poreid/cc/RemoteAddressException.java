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
