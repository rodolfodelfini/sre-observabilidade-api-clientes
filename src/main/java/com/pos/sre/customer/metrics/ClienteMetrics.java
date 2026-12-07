package com.pos.sre.customer.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Metricas de negocio da API de Clientes (Micrometer -> /actuator/prometheus).
 *
 * Nome Micrometer                    -> nome no Prometheus
 * clientes.cadastrados        Counter -> clientes_cadastrados_total
 * clientes.consultas          Counter -> clientes_consultas_total{resultado}
 * clientes.validacao.falhas   Counter -> clientes_validacao_falhas_total{campo}
 * clientes.erros              Counter -> clientes_erros_total{tipo,operacao}
 * clientes.cadastro.latencia  Timer   -> clientes_cadastro_latencia_seconds_*
 * clientes.busca.latencia     Timer   -> clientes_busca_latencia_seconds_*
 * clientes.ativos             Gauge   -> clientes_ativos
 * clientes.operacoes.em_andamento Gauge -> clientes_operacoes_em_andamento
 */
@Component
public class ClienteMetrics {

    private static final Duration SLO_LATENCIA = Duration.ofMillis(250);

    private final MeterRegistry registry;
    private final Counter cadastrados;
    private final Timer latenciaCadastro;
    private final AtomicLong ativos = new AtomicLong();
    private final AtomicInteger emAndamento = new AtomicInteger();

    public ClienteMetrics(MeterRegistry registry) {
        this.registry = registry;

        this.cadastrados = Counter.builder("clientes.cadastrados")
                .description("Clientes cadastrados com sucesso")
                .register(registry);

        this.latenciaCadastro = Timer.builder("clientes.cadastro.latencia")
                .description("Latencia do cadastro de clientes")
                .publishPercentileHistogram()
                .serviceLevelObjectives(SLO_LATENCIA)
                .register(registry);

        Gauge.builder("clientes.ativos", ativos, AtomicLong::get)
                .description("Clientes atualmente cadastrados na base")
                .register(registry);

        Gauge.builder("clientes.operacoes.em_andamento", emAndamento, AtomicInteger::get)
                .description("Operacoes de negocio em execucao neste instante (saturacao)")
                .register(registry);
    }

    public void cadastroRealizado() {
        cadastrados.increment();
        ativos.incrementAndGet();
    }

    public void clienteRemovido() {
        ativos.decrementAndGet();
    }

    public void definirAtivos(long total) {
        ativos.set(total);
    }

    public void consulta(String resultado) {
        registry.counter("clientes.consultas", "resultado", resultado).increment();
    }

    public void falhaValidacao(String campo) {
        registry.counter("clientes.validacao.falhas", "campo", campo).increment();
    }

    /** tipo = "negocio" (4xx esperados) ou "sistema" (5xx, consomem error budget). */
    public void erro(String tipo, String operacao) {
        registry.counter("clientes.erros", "tipo", tipo, "operacao", operacao).increment();
    }

    public Timer latenciaCadastro() {
        return latenciaCadastro;
    }

    public Timer latenciaBusca(String resultado) {
        return Timer.builder("clientes.busca.latencia")
                .description("Latencia da consulta de cliente por ID")
                .tag("resultado", resultado)
                .publishPercentileHistogram()
                .serviceLevelObjectives(SLO_LATENCIA)
                .register(registry);
    }

    public void inicioOperacao() {
        emAndamento.incrementAndGet();
    }

    public void fimOperacao() {
        emAndamento.decrementAndGet();
    }
}
