package com.pos.sre.customer.exception;

/** Falha injetada (chaos engineering): resulta em HTTP 500 e consome error budget. */
public class FalhaSimuladaException extends RuntimeException {
    public FalhaSimuladaException(String operacao) {
        super("Falha simulada na operacao " + operacao);
    }
}
