package com.pos.sre.customer.exception;

/** Cliente inexistente: resulta em HTTP 404 (erro do cliente, nao consome error budget). */
public class ClienteNaoEncontradoException extends RuntimeException {
    public ClienteNaoEncontradoException(Long id) {
        super("Cliente nao encontrado com ID: " + id);
    }
}
