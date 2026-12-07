package com.pos.sre.customer.logging;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MascaramentoTest {

    @Test
    void mascaraCpfMantendoDigitosVerificadores() {
        assertEquals("***.***.***-00", Mascaramento.cpf("123.456.789-00"));
    }

    @Test
    void mascaraEmailMantendoTresPrimeirasLetrasEDominio() {
        assertEquals("usu****@empresa.com.br", Mascaramento.email("usuario@empresa.com.br"));
        assertEquals("a****@b.com", Mascaramento.email("ab@b.com"));
    }

    @Test
    void valoresInvalidosNaoVazamDados() {
        assertEquals("***", Mascaramento.cpf(null));
        assertEquals("***", Mascaramento.email("sem-arroba"));
    }
}
