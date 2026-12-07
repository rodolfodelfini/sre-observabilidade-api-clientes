package com.pos.sre.customer.exception;

/** CPF ja cadastrado: resulta em HTTP 409 (regra de negocio, nao consome error budget). */
public class CpfDuplicadoException extends RuntimeException {
    public CpfDuplicadoException(String cpfMascarado) {
        super("Ja existe cliente cadastrado com o CPF " + cpfMascarado);
    }
}
