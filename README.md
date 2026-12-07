# API de Cadastro de Clientes — Observabilidade e SRE

Trabalho prático da disciplina **Observabilidade, SRE e Engenharia de Confiabilidade de Sistemas**
(Pós-Graduação em Arquitetura de Sistemas Escaláveis).

**Tema escolhido:** 6.2 — API de Cadastro de Clientes.

Uma API REST em **Java 21 + Spring Boot 3** (CRUD de clientes com validação de CPF, e-mail e data de
nascimento) instrumentada com **Micrometer**, coletada pelo **Prometheus** e visualizada no
**Grafana**, com **SLOs, error budget, burn rate e alertas**. Como complemento, os logs são
estruturados em JSON, com **mascaramento de dados pessoais (LGPD)**, e centralizados no **ELK**.

---

## 1. Domínio e justificativa

Cadastro de clientes é a porta de entrada de praticamente qualquer sistema de negócio (e-commerce,
banco, CRM). Ele precisa ser **rápido** — o usuário está esperando no formulário —, **disponível** —
se o cadastro cai, a empresa deixa de captar clientes — e **seguro** com dados pessoais (CPF e e-mail
são dados protegidos pela LGPD). Esses três aspectos viram, respectivamente, o SLO de latência, o SLO
de disponibilidade e o requisito de mascaramento dos logs.

## 2. SLIs e SLOs

| SLI | Como é medido (PromQL sobre `http_server_requests_seconds`) | SLO |
|---|---|---|
| **Disponibilidade** | `1 - (requisições 5xx / total de requisições)` em `/api/clientes/**` | **≥ 99,5%** |
| **Latência** | P95 de `/api/clientes/**` (histograma) e % de requisições abaixo de 250 ms | **P95 < 250 ms** (≥ 95% das requisições < 250 ms) |
| **Proteção de dados** | logs indexados contendo CPF ou e-mail em claro | **0 ocorrências** |

**Decisões:**

- **Somente 5xx consomem o error budget.** 4xx (validação, 404, CPF duplicado) são erros do cliente,
  não do serviço; eles são monitorados à parte, mas não violam o SLO.
- Os endpoints do Actuator (`/actuator/**`) ficam **fora** dos SLIs. Senão, as coletas do próprio
  Prometheus a cada 5 s seriam contadas como requisições bem-sucedidas e "diluiriam" a taxa de erro.
- **Error budget:** 0,5% das requisições podem falhar.
  `budget restante = 1 - (taxa de erro observada / 0,005)`.
- **Burn rate:** `taxa de erro / 0,005`. 1x consome o budget exatamente no prazo do SLO; **14,4x**
  é o limiar clássico de *fast burn* (consumiria 2% do budget mensal em 1 hora), usado no alerta crítico.

## 3. Arquitetura

```text
 scripts\load-test.ps1 ──HTTP──►  Spring Boot (host Windows :8080)
                                  │  /api/clientes   /api/caos   /actuator/prometheus
                                  │
          ┌──── scrape 5s ────────┘                └──── logs JSON via TCP :5000 ────┐
          ▼                                                                         ▼
 ┌──────────────── Docker Compose (observabilidade\docker-compose.yml) ─────────────────────┐
 │  Prometheus :9090  ──►  Grafana :3000                Logstash :5000 ─► Elasticsearch :9200 │
 │                         (dashboard + 3 alertas,       (mascaramento)        │              │
 │                          provisionados por arquivo)                         ▼              │
 │                                                                       Kibana :5601         │
 └────────────────────────────────────────────────────────────────────────────────────────────┘
```

## 4. Instrumentação

### Métricas customizadas (Micrometer → `/actuator/prometheus`)

Definidas em `src/main/java/com/pos/sre/customer/metrics/ClienteMetrics.java`:

| Métrica (Prometheus) | Tipo | Descrição |
|---|---|---|
| `clientes_cadastrados_total` | Counter | clientes cadastrados com sucesso |
| `clientes_consultas_total{resultado}` | Counter | consultas por ID (`encontrado`, `nao_encontrado`, `erro`) |
| `clientes_validacao_falhas_total{campo}` | Counter | falhas de validação por campo (`cpf`, `email`, `dataNascimento`...) |
| `clientes_erros_total{tipo,operacao}` | Counter | erros de `sistema` (5xx) e de `negocio` (ex.: CPF duplicado) |
| `clientes_cadastro_latencia_seconds` | Timer (histograma) | latência do cadastro, com bucket no SLO de 250 ms |
| `clientes_busca_latencia_seconds{resultado}` | Timer (histograma) | latência da consulta por ID |
| `clientes_ativos` | Gauge | clientes cadastrados na base agora |
| `clientes_operacoes_em_andamento` | Gauge | operações de negócio em execução (saturação) |

Também são usadas as métricas automáticas do Spring Boot: `http_server_requests_seconds` (com
histograma e buckets nos limites dos SLOs), JVM (heap, CPU) e pool de conexões (HikariCP).

### Logs estruturados e mascaramento (LGPD)

- Logs em **JSON** (`logstash-logback-encoder`) com `trace_id` (também devolvido no header
  `X-Trace-Id`), `operacao`, `user_id`, `cpf` e `email` — esses dois sempre mascarados.
- Mascaramento em **três camadas**:
  1. a aplicação nunca escreve CPF/e-mail em claro na mensagem do log e só coloca no MDC os
     valores mascarados (`logging/Mascaramento.java`);
  2. o encoder do Logback mascara qualquer CPF/e-mail que escape, em qualquer campo do JSON;
  3. o Logstash (`observabilidade/logstash.conf`) mascara de novo os campos `cpf`, `email` e
     `message` antes de indexar no Elasticsearch.
- Exemplo: `123.456.789-00` → `***.***.***-00`; `usuario@empresa.com.br` → `usu****@empresa.com.br`.
- A resposta da API também devolve o CPF mascarado (minimização de dados).

### Injeção de falhas (chaos engineering)

`PUT /api/caos?taxaFalha=0.10&latenciaExtraMs=400` passa a fazer 10% das requisições reais de
cadastro e consulta falharem com 500 e acrescenta latência artificial. `PUT /api/caos?taxaFalha=0`
desliga. Assim é possível queimar error budget e disparar os alertas de forma realista. Também existe
`POST /api/clientes/simular-erro`, que sempre devolve 500.

## 5. Endpoints

| Método | Caminho | Respostas |
|---|---|---|
| POST | `/api/clientes` | 201 criado · 400 validação · 409 CPF duplicado |
| GET | `/api/clientes` | 200 |
| GET | `/api/clientes/{id}` | 200 · 404 |
| DELETE | `/api/clientes/{id}` | 204 · 404 |
| POST | `/api/clientes/simular-erro` | 500 (sempre) |
| GET / PUT | `/api/caos` | consulta / altera a injeção de falhas |
| GET | `/actuator/prometheus` | métricas para o Prometheus |

Exemplo de corpo do `POST /api/clientes`:

```json
{ "nome": "Maria Silva", "cpf": "123.456.789-00", "email": "maria@empresa.com.br",
  "telefone": "(11) 99999-0000", "dataNascimento": "1990-05-01", "saldo": 1500.00 }
```

## 6. Como executar (Windows + PowerShell)

**Pré-requisitos:** Java 21+, Docker Desktop e PowerShell 5.1 ou superior. O Maven não precisa estar
instalado, porque o projeto inclui o Maven Wrapper.

**0. Permitir os scripts `.ps1`** (vale apenas para o terminal aberto e não altera nada no sistema)

```powershell
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass
```

**1. Subir a stack de observabilidade**

```powershell
.\scripts\subir-observabilidade.ps1            # Prometheus, Grafana e ELK
# ou, mais leve, sem ELK:
.\scripts\subir-observabilidade.ps1 -SemElk
```

O script equivale a `cd observabilidade; docker compose up -d`.

| Serviço | URL |
|---|---|
| Grafana | http://localhost:3000 (admin / admin) |
| Prometheus | http://localhost:9090 (alvos em `/targets`) |
| Kibana | http://localhost:5601 |

O datasource, o dashboard **"API de Clientes - Golden Signals, SLO e Error Budget"** e as 3 regras de
alerta (pasta **"SRE - API de Clientes"**) são **provisionados automaticamente** — nada precisa ser
criado à mão.

**2. Executar a aplicação no host** (em outro terminal, na raiz do projeto)

```powershell
.\mvnw.cmd spring-boot:run
```

Para conferir, abra http://localhost:8080/actuator/prometheus e
http://localhost:9090/targets: o job `customer-service` deve estar **UP**.

**3. Gerar carga** (em outro terminal)

```powershell
# carga básica: cadastros (com ~10% inválidos), consultas e uma rajada de erros 500
.\scripts\load-test.ps1

# carga contínua de 5 minutos com 15% de falhas e +400 ms de latência -> dispara os alertas
.\scripts\load-test.ps1 -DuracaoContinuaSegundos 300 -TaxaFalhaCaos 0.15 -LatenciaExtraMs 400
```

**4. Derrubar a stack:** `.\scripts\subir-observabilidade.ps1 -Parar`


## 7. Dashboard e alertas

**Dashboard** (`observabilidade/provisioning/dashboards/golden-signals.json`):

1. **Golden Signals:** tráfego (RPS por endpoint), latência P50/P95/P99 com a linha do SLO, taxa de
   erro 5xx × 4xx com a linha do SLO e saturação (heap, CPU e pool de conexões).
2. **SLO e error budget:** disponibilidade no período, error budget restante, SLI de latência
   (% abaixo de 250 ms), burn rate atual e burn rate em duas janelas (5 min e 1 h).
3. **Negócio:** clientes ativos, cadastros, consultas por resultado, latência P95 dos timers, falhas
   de validação por campo e erros por tipo.

**Alertas** (`observabilidade/provisioning/alerting/alertas-slo.yml`), avaliados a cada 10 s:

| Alerta | Condição | Severidade |
|---|---|---|
| Burn rate alto | burn rate (5 min) > 14,4x por 1 min | critical |
| Taxa de erro acima do SLO | 5xx > 0,5% (5 min) por 1 min | warning |
| Latência P95 acima do SLO | P95 > 250 ms (5 min) por 1 min | warning |

Para ver um alerta em **Firing**, rode a carga contínua com caos (passo 3) e acompanhe em
*Grafana → Alerting → Alert rules*.

## 8. Estrutura do repositório

```text
├── README.md
├── pom.xml, mvnw, mvnw.cmd, .mvn/
├── src/main/java/com/pos/sre/customer/
│   ├── controller/   CustomerController, CaosController, GlobalExceptionHandler
│   ├── service/      CustomerService (regras + instrumentação)
│   ├── metrics/      ClienteMetrics (Counters, Timers, Gauges)
│   ├── logging/      Mascaramento (LGPD), TraceIdFilter
│   ├── chaos/        InjecaoFalhas
│   ├── exception/    exceções de domínio (404, 409, 500)
│   ├── dto/, model/, repository/
├── src/main/resources/  application.yml, logback-spring.xml
├── observabilidade/
│   ├── docker-compose.yml, prometheus.yml, logstash.conf
│   └── provisioning/  datasources/, dashboards/, alerting/
├── scripts/  load-test.ps1, subir-observabilidade.ps1
└── docs/     relatorio-tecnico.pdf
```

## 9. Referências

- Beyer, B. et al. *Site Reliability Engineering* e *The Site Reliability Workbook* (Google) —
  capítulos sobre SLOs, Golden Signals e alertas por burn rate.
- Documentação do Micrometer, Spring Boot Actuator, Prometheus, Grafana Alerting e logstash-logback-encoder.
- Guia da disciplina `trabalho.exercicio.guia.windows` (modelo de arquitetura).
