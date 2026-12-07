package com.pos.sre.customer.dto;

import com.pos.sre.customer.logging.Mascaramento;
import com.pos.sre.customer.model.Customer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Resposta da API: CPF e devolvido mascarado (minimizacao de dados - LGPD). */
public class CustomerResponse {
    private final Long id;
    private final String nome;
    private final String cpf;
    private final String email;
    private final String telefone;
    private final LocalDate dataNascimento;
    private final BigDecimal saldo;
    private final LocalDateTime dataCadastro;

    public CustomerResponse(Customer customer) {
        this.id = customer.getId();
        this.nome = customer.getNome();
        this.cpf = Mascaramento.cpf(customer.getCpf());
        this.email = customer.getEmail();
        this.telefone = customer.getTelefone();
        this.dataNascimento = customer.getDataNascimento();
        this.saldo = customer.getSaldo();
        this.dataCadastro = customer.getDataCadastro();
    }

    public Long getId() { return id; }
    public String getNome() { return nome; }
    public String getCpf() { return cpf; }
    public String getEmail() { return email; }
    public String getTelefone() { return telefone; }
    public LocalDate getDataNascimento() { return dataNascimento; }
    public BigDecimal getSaldo() { return saldo; }
    public LocalDateTime getDataCadastro() { return dataCadastro; }
}
