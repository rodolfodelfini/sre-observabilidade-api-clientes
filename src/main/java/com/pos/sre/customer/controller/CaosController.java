package com.pos.sre.customer.controller;

import com.pos.sre.customer.chaos.InjecaoFalhas;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Controle da injecao de falhas em tempo de execucao.
 * Ex.: PUT /api/caos?taxaFalha=0.10&latenciaExtraMs=300  -> 10% de erros 500 e +150..300ms
 *      PUT /api/caos?taxaFalha=0                          -> desliga
 */
@RestController
@RequestMapping("/api/caos")
public class CaosController {

    private static final Logger log = LoggerFactory.getLogger(CaosController.class);

    private final InjecaoFalhas injecaoFalhas;

    public CaosController(InjecaoFalhas injecaoFalhas) {
        this.injecaoFalhas = injecaoFalhas;
    }

    @GetMapping
    public Map<String, Object> estado() {
        return Map.of("taxaFalha", injecaoFalhas.getTaxaFalha(),
                "latenciaExtraMs", injecaoFalhas.getLatenciaExtraMs());
    }

    @PutMapping
    public Map<String, Object> configurar(@RequestParam(defaultValue = "0") double taxaFalha,
                                          @RequestParam(defaultValue = "0") int latenciaExtraMs) {
        injecaoFalhas.configurar(taxaFalha, latenciaExtraMs);
        log.warn("Injecao de falhas alterada: taxaFalha={} latenciaExtraMs={}", taxaFalha, latenciaExtraMs);
        return estado();
    }
}
