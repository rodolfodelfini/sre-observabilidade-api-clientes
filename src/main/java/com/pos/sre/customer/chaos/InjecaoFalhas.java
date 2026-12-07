package com.pos.sre.customer.chaos;

import com.pos.sre.customer.exception.FalhaSimuladaException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Injecao de falhas e de latencia nos endpoints reais, controlada em tempo de execucao
 * por PUT /api/caos. Serve para queimar error budget e disparar os alertas de forma realista.
 */
@Component
public class InjecaoFalhas {

    private volatile double taxaFalha;
    private volatile int latenciaExtraMs;

    public InjecaoFalhas(@Value("${app.caos.taxa-falha:0}") double taxaFalha,
                         @Value("${app.caos.latencia-extra-ms:0}") int latenciaExtraMs) {
        configurar(taxaFalha, latenciaExtraMs);
    }

    public void configurar(double taxaFalha, int latenciaExtraMs) {
        if (taxaFalha < 0 || taxaFalha > 1) {
            throw new IllegalArgumentException("taxaFalha deve estar entre 0 e 1");
        }
        if (latenciaExtraMs < 0 || latenciaExtraMs > 10_000) {
            throw new IllegalArgumentException("latenciaExtraMs deve estar entre 0 e 10000");
        }
        this.taxaFalha = taxaFalha;
        this.latenciaExtraMs = latenciaExtraMs;
    }

    public void aplicar(String operacao) {
        if (latenciaExtraMs > 0) {
            try {
                Thread.sleep(ThreadLocalRandom.current().nextInt(latenciaExtraMs / 2, latenciaExtraMs + 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (taxaFalha > 0 && ThreadLocalRandom.current().nextDouble() < taxaFalha) {
            throw new FalhaSimuladaException(operacao);
        }
    }

    public double getTaxaFalha() {
        return taxaFalha;
    }

    public int getLatenciaExtraMs() {
        return latenciaExtraMs;
    }
}
