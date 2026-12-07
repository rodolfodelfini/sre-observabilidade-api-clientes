package com.pos.sre.customer.service;

import com.pos.sre.customer.chaos.InjecaoFalhas;
import com.pos.sre.customer.dto.CustomerRequest;
import com.pos.sre.customer.dto.CustomerResponse;
import com.pos.sre.customer.exception.ClienteNaoEncontradoException;
import com.pos.sre.customer.exception.CpfDuplicadoException;
import com.pos.sre.customer.exception.FalhaSimuladaException;
import com.pos.sre.customer.logging.Mascaramento;
import com.pos.sre.customer.metrics.ClienteMetrics;
import com.pos.sre.customer.model.Customer;
import com.pos.sre.customer.repository.CustomerRepository;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Regras de negocio da API de Clientes.
 * Logs: nunca recebem CPF/e-mail em claro - apenas valores mascarados (LGPD).
 */
@Service
public class CustomerService {

    private static final Logger log = LoggerFactory.getLogger(CustomerService.class);

    private final CustomerRepository repository;
    private final ClienteMetrics metrics;
    private final InjecaoFalhas injecaoFalhas;

    public CustomerService(CustomerRepository repository, ClienteMetrics metrics, InjecaoFalhas injecaoFalhas) {
        this.repository = repository;
        this.metrics = metrics;
        this.injecaoFalhas = injecaoFalhas;
    }

    @PostConstruct
    void inicializarGauge() {
        metrics.definirAtivos(repository.count());
    }

    @Transactional
    public CustomerResponse create(CustomerRequest request) {
        final String operacao = "CADASTRAR_CLIENTE";
        MDC.put("operacao", operacao);
        MDC.put("cpf", Mascaramento.cpf(request.getCpf()));
        MDC.put("email", Mascaramento.email(request.getEmail()));
        metrics.inicioOperacao();
        Timer.Sample sample = Timer.start();
        try {
            log.info("Iniciando cadastro de cliente");
            injecaoFalhas.aplicar(operacao);

            if (repository.existsByCpf(request.getCpf())) {
                metrics.erro("negocio", operacao);
                log.warn("Cadastro recusado: CPF ja cadastrado");
                throw new CpfDuplicadoException(Mascaramento.cpf(request.getCpf()));
            }

            Customer saved = repository.save(new Customer(
                    request.getNome(),
                    request.getCpf(),
                    request.getEmail(),
                    request.getTelefone(),
                    request.getDataNascimento(),
                    request.getSaldo()));

            metrics.cadastroRealizado();
            MDC.put("user_id", saved.getId().toString());
            log.info("Cliente cadastrado com sucesso");
            return new CustomerResponse(saved);
        } catch (CpfDuplicadoException e) {
            throw e;
        } catch (RuntimeException e) {
            metrics.erro("sistema", operacao);
            log.error("Falha ao cadastrar cliente: {}", e.getMessage());
            throw e;
        } finally {
            sample.stop(metrics.latenciaCadastro());
            metrics.fimOperacao();
            limparMdcNegocio();
        }
    }

    @Transactional(readOnly = true)
    public CustomerResponse findById(Long id) {
        final String operacao = "BUSCAR_CLIENTE_POR_ID";
        MDC.put("operacao", operacao);
        MDC.put("user_id", String.valueOf(id));
        metrics.inicioOperacao();
        Timer.Sample sample = Timer.start();
        String resultado = "erro";
        try {
            injecaoFalhas.aplicar(operacao);
            Customer customer = repository.findById(id).orElse(null);
            if (customer == null) {
                resultado = "nao_encontrado";
                log.warn("Cliente nao encontrado");
                throw new ClienteNaoEncontradoException(id);
            }
            resultado = "encontrado";
            log.info("Cliente consultado com sucesso");
            return new CustomerResponse(customer);
        } catch (ClienteNaoEncontradoException e) {
            throw e;
        } catch (RuntimeException e) {
            metrics.erro("sistema", operacao);
            log.error("Falha ao consultar cliente: {}", e.getMessage());
            throw e;
        } finally {
            metrics.consulta(resultado);
            sample.stop(metrics.latenciaBusca(resultado));
            metrics.fimOperacao();
            limparMdcNegocio();
        }
    }

    @Transactional(readOnly = true)
    public List<CustomerResponse> findAll() {
        MDC.put("operacao", "LISTAR_CLIENTES");
        try {
            List<CustomerResponse> lista = repository.findAll().stream().map(CustomerResponse::new).toList();
            log.info("Clientes listados: {}", lista.size());
            return lista;
        } finally {
            limparMdcNegocio();
        }
    }

    @Transactional
    public void delete(Long id) {
        MDC.put("operacao", "REMOVER_CLIENTE");
        MDC.put("user_id", String.valueOf(id));
        try {
            Customer customer = repository.findById(id).orElseThrow(() -> new ClienteNaoEncontradoException(id));
            repository.delete(customer);
            metrics.clienteRemovido();
            log.info("Cliente removido com sucesso");
        } finally {
            limparMdcNegocio();
        }
    }

    /** Erro 500 sob demanda (mantido para o script de carga). */
    public void simulateError() {
        final String operacao = "SIMULACAO_ERRO_500";
        MDC.put("operacao", operacao);
        try {
            metrics.erro("sistema", operacao);
            log.error("Falha simulada: erro 500 injetado para teste de alerta e burn rate");
            throw new FalhaSimuladaException(operacao);
        } finally {
            limparMdcNegocio();
        }
    }

    private void limparMdcNegocio() {
        MDC.remove("operacao");
        MDC.remove("user_id");
        MDC.remove("cpf");
        MDC.remove("email");
    }
}
