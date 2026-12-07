package com.pos.sre.customer.logging;

/**
 * Mascaramento de dados pessoais (LGPD) aplicado ANTES de o dado chegar ao log.
 * O Logstash aplica um segundo mascaramento como defesa em profundidade.
 */
public final class Mascaramento {

    private Mascaramento() {
    }

    /** 123.456.789-00 -> ***.***.***-00 */
    public static String cpf(String cpf) {
        if (cpf == null || cpf.length() < 2) {
            return "***";
        }
        return "***.***.***-" + cpf.substring(cpf.length() - 2);
    }

    /** usuario@empresa.com.br -> usu****@empresa.com.br */
    public static String email(String email) {
        if (email == null) {
            return "***";
        }
        int arroba = email.indexOf('@');
        if (arroba <= 0) {
            return "***";
        }
        String local = email.substring(0, arroba);
        String prefixo = local.length() > 3 ? local.substring(0, 3) : local.substring(0, 1);
        return prefixo + "****" + email.substring(arroba);
    }
}
