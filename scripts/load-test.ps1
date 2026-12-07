# ==============================================================================
# Teste de carga e injecao de falhas - API de Cadastro de Clientes
# Disciplina: Observabilidade, SRE e Engenharia de Confiabilidade de Sistemas
#
# Fases:
#   1. Cadastros (com ~10% de payloads invalidos e alguns CPFs duplicados)
#   2. Consultas por ID (com algumas consultas a IDs inexistentes -> 404)
#   3. Rajada de erros 500 (endpoint /simular-erro) -> queima error budget
#   4. (opcional) Trafego continuo misto com injecao de caos nos endpoints reais
#
# Exemplos:
#   .\scripts\load-test.ps1
#   .\scripts\load-test.ps1 -TotalCadastros 300 -ErrorSpikeCount 50
#   .\scripts\load-test.ps1 -DuracaoContinuaSegundos 300 -TaxaFalhaCaos 0.15 -LatenciaExtraMs 400
# ==============================================================================

param(
    [string]$BaseUrl = "http://localhost:8080",
    [int]$TotalCadastros = 100,
    [int]$PercentualInvalidos = 10,
    [int]$ErrorSpikeCount = 30,
    [int]$DelayMilliseconds = 50,
    [int]$DuracaoContinuaSegundos = 0,
    [double]$TaxaFalhaCaos = 0.10,
    [int]$LatenciaExtraMs = 0
)

$ErrorActionPreference = "Stop"
$api = "$BaseUrl/api/clientes"

$stats = @{ "2xx" = 0; "4xx" = 0; "5xx" = 0; "falha_rede" = 0 }
$latencias = New-Object System.Collections.Generic.List[double]
$createdIds = New-Object System.Collections.Generic.List[long]
$usedCpfs = New-Object System.Collections.Generic.List[string]

function Send-Request {
    param([string]$Method, [string]$Uri, [string]$Body = $null)
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $status = 0
    $content = $null
    try {
        $params = @{ Uri = $Uri; Method = $Method; UseBasicParsing = $true; TimeoutSec = 30 }
        if ($Body) { $params.Body = [System.Text.Encoding]::UTF8.GetBytes($Body); $params.ContentType = "application/json; charset=utf-8" }
        $resp = Invoke-WebRequest @params
        $status = [int]$resp.StatusCode
        $content = $resp.Content
    } catch {
        if ($_.Exception.Response) { $status = [int]$_.Exception.Response.StatusCode } else { $status = -1 }
    }
    $sw.Stop()
    $latencias.Add($sw.Elapsed.TotalMilliseconds)
    if ($status -ge 200 -and $status -lt 300) { $stats["2xx"]++ }
    elseif ($status -ge 400 -and $status -lt 500) { $stats["4xx"]++ }
    elseif ($status -ge 500) { $stats["5xx"]++ }
    else { $stats["falha_rede"]++ }
    return [pscustomobject]@{ Status = $status; Content = $content; Ms = [math]::Round($sw.Elapsed.TotalMilliseconds, 1) }
}

function New-Cpf {
    $d = (Get-Random -Minimum 100000000 -Maximum 999999999).ToString()
    return "{0}.{1}.{2}-{3:D2}" -f $d.Substring(0, 3), $d.Substring(3, 3), $d.Substring(6, 3), (Get-Random -Minimum 0 -Maximum 99)
}

function New-ClienteJson {
    param([int]$i, [bool]$Invalido)
    $nascimento = (Get-Date).AddYears(-(Get-Random -Minimum 18 -Maximum 80)).AddDays(-(Get-Random -Minimum 0 -Maximum 364)).ToString("yyyy-MM-dd")
    $cliente = [ordered]@{
        nome           = "Cliente de Teste $i"
        cpf            = New-Cpf
        email          = "usuario$i." + (Get-Random -Minimum 100 -Maximum 999) + "@empresa.com.br"
        telefone       = "(11) 9" + (Get-Random -Minimum 10000000 -Maximum 99999999)
        dataNascimento = $nascimento
        saldo          = [math]::Round((Get-Random -Minimum 100.0 -Maximum 15000.0), 2)
    }
    if ($Invalido) {
        switch (Get-Random -Minimum 0 -Maximum 4) {
            0 { $cliente.cpf = "123456789" }                                            # CPF fora do formato
            1 { $cliente.email = "email-invalido" }                                     # e-mail invalido
            2 { $cliente.dataNascimento = (Get-Date).AddYears(1).ToString("yyyy-MM-dd") } # nascimento no futuro
            3 { $cliente.nome = "" }                                                    # nome vazio
        }
    } elseif ($usedCpfs.Count -gt 0 -and (Get-Random -Minimum 0 -Maximum 100) -lt 3) {
        $cliente.cpf = $usedCpfs[(Get-Random -Minimum 0 -Maximum $usedCpfs.Count)]       # CPF duplicado -> 409
    }
    return ($cliente | ConvertTo-Json -Compress), $cliente.cpf
}

function Set-Caos {
    param([double]$Taxa, [int]$Latencia)
    $uri = "$BaseUrl/api/caos?taxaFalha=$($Taxa.ToString([System.Globalization.CultureInfo]::InvariantCulture))&latenciaExtraMs=$Latencia"
    Invoke-RestMethod -Uri $uri -Method PUT | Out-Null
}

# ------------------------------------------------------------------------------
try {
    Invoke-RestMethod -Uri "$BaseUrl/actuator/health" -Method GET | Out-Null
} catch {
    Write-Host "A API nao respondeu em $BaseUrl. Inicie a aplicacao antes (.\mvnw.cmd spring-boot:run)." -ForegroundColor Red
    exit 1
}

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host " TESTE DE CARGA - API DE CADASTRO DE CLIENTES" -ForegroundColor Cyan
Write-Host " Alvo: $BaseUrl" -ForegroundColor Yellow
Write-Host " Cadastros: $TotalCadastros (invalidos: ~$PercentualInvalidos%) | Rajada 500: $ErrorSpikeCount" -ForegroundColor Yellow
if ($DuracaoContinuaSegundos -gt 0) {
    Write-Host " Trafego continuo: $DuracaoContinuaSegundos s com caos (falha=$TaxaFalhaCaos, latencia extra=$LatenciaExtraMs ms)" -ForegroundColor Yellow
}
Write-Host "=================================================================" -ForegroundColor Cyan

$total = [System.Diagnostics.Stopwatch]::StartNew()

# FASE 1 ------------------------------------------------------------------------
Write-Host "`n[FASE 1] Cadastrando clientes..." -ForegroundColor Green
for ($i = 1; $i -le $TotalCadastros; $i++) {
    $invalido = (Get-Random -Minimum 0 -Maximum 100) -lt $PercentualInvalidos
    $json, $cpf = New-ClienteJson -i $i -Invalido $invalido
    $r = Send-Request -Method POST -Uri $api -Body $json
    switch ($r.Status) {
        201 {
            $id = ($r.Content | ConvertFrom-Json).id
            $createdIds.Add([long]$id); $usedCpfs.Add($cpf)
            Write-Host ("  [201] cliente {0} criado ({1} ms)" -f $id, $r.Ms) -ForegroundColor Gray
        }
        400 { Write-Host ("  [400] falha de validacao ({0} ms)" -f $r.Ms) -ForegroundColor DarkYellow }
        409 { Write-Host ("  [409] CPF duplicado ({0} ms)" -f $r.Ms) -ForegroundColor DarkYellow }
        default { Write-Host ("  [{0}] erro no cadastro ({1} ms)" -f $r.Status, $r.Ms) -ForegroundColor Red }
    }
    Start-Sleep -Milliseconds $DelayMilliseconds
}

# FASE 2 ------------------------------------------------------------------------
Write-Host "`n[FASE 2] Consultando clientes por ID..." -ForegroundColor Green
foreach ($id in $createdIds) {
    $r = Send-Request -Method GET -Uri "$api/$id"
    Write-Host ("  [{0}] consulta ID {1} ({2} ms)" -f $r.Status, $id, $r.Ms) -ForegroundColor Gray
    if ((Get-Random -Minimum 0 -Maximum 100) -lt 5) {
        $r = Send-Request -Method GET -Uri "$api/999999"
        Write-Host ("  [{0}] consulta ID inexistente ({1} ms)" -f $r.Status, $r.Ms) -ForegroundColor DarkYellow
    }
    Start-Sleep -Milliseconds $DelayMilliseconds
}

# FASE 3 ------------------------------------------------------------------------
Write-Host "`n[FASE 3] Rajada de $ErrorSpikeCount erros 500 (queima de error budget)..." -ForegroundColor Magenta
for ($e = 1; $e -le $ErrorSpikeCount; $e++) {
    $r = Send-Request -Method POST -Uri "$api/simular-erro"
    Write-Host ("  [{0}] falha induzida #{1}" -f $r.Status, $e) -ForegroundColor Yellow
    Start-Sleep -Milliseconds 50
}

# FASE 4 (opcional) -------------------------------------------------------------
if ($DuracaoContinuaSegundos -gt 0) {
    Write-Host "`n[FASE 4] Trafego continuo por $DuracaoContinuaSegundos s com injecao de caos..." -ForegroundColor Magenta
    Set-Caos -Taxa $TaxaFalhaCaos -Latencia $LatenciaExtraMs
    try {
        $fim = (Get-Date).AddSeconds($DuracaoContinuaSegundos)
        $n = $TotalCadastros
        while ((Get-Date) -lt $fim) {
            $n++
            if ((Get-Random -Minimum 0 -Maximum 100) -lt 30 -or $createdIds.Count -eq 0) {
                $json, $cpf = New-ClienteJson -i $n -Invalido ((Get-Random -Minimum 0 -Maximum 100) -lt $PercentualInvalidos)
                $r = Send-Request -Method POST -Uri $api -Body $json
                if ($r.Status -eq 201) { $createdIds.Add([long](($r.Content | ConvertFrom-Json).id)); $usedCpfs.Add($cpf) }
                $op = "POST"
            } else {
                $id = $createdIds[(Get-Random -Minimum 0 -Maximum $createdIds.Count)]
                $r = Send-Request -Method GET -Uri "$api/$id"
                $op = "GET "
            }
            $restante = [math]::Max(0, [int]($fim - (Get-Date)).TotalSeconds)
            $cor = if ($r.Status -ge 500) { "Yellow" } else { "Gray" }
            Write-Host ("  [{0}] {1} ({2} ms) - faltam {3} s" -f $r.Status, $op, $r.Ms, $restante) -ForegroundColor $cor
            Start-Sleep -Milliseconds $DelayMilliseconds
        }
    } finally {
        Set-Caos -Taxa 0 -Latencia 0
        Write-Host "  Injecao de caos desligada." -ForegroundColor Cyan
    }
}

$total.Stop()

# RESUMO ------------------------------------------------------------------------
$n = $latencias.Count
$ordenadas = $latencias | Sort-Object
function Get-Percentil([double]$p) { if ($n -eq 0) { return 0 }; return [math]::Round($ordenadas[[math]::Min($n - 1, [math]::Ceiling($p * $n) - 1)], 1) }
$taxa5xx = if ($n -gt 0) { [math]::Round(($stats["5xx"] / $n) * 100, 2) } else { 0 }
$disponibilidade = [math]::Round(100 - $taxa5xx, 2)

Write-Host "`n=================================================================" -ForegroundColor Cyan
Write-Host " RESULTADO DO TESTE DE CARGA" -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host (" Duracao total ............: {0} s" -f [math]::Round($total.Elapsed.TotalSeconds, 1))
Write-Host (" Requisicoes enviadas .....: {0}  ({1} req/s)" -f $n, [math]::Round($n / $total.Elapsed.TotalSeconds, 1))
Write-Host (" 2xx sucesso ..............: {0}" -f $stats["2xx"]) -ForegroundColor Green
Write-Host (" 4xx erro do cliente ......: {0}  (validacao, 404, CPF duplicado - nao consomem budget)" -f $stats["4xx"]) -ForegroundColor DarkYellow
Write-Host (" 5xx erro do servico ......: {0}" -f $stats["5xx"]) -ForegroundColor Red
if ($stats["falha_rede"] -gt 0) { Write-Host (" Falhas de rede ...........: {0}" -f $stats["falha_rede"]) -ForegroundColor Red }
Write-Host (" Latencia P50 / P95 / P99 .: {0} / {1} / {2} ms (medida no cliente)" -f (Get-Percentil 0.50), (Get-Percentil 0.95), (Get-Percentil 0.99))
$corDisp = if ($taxa5xx -gt 0.5) { "Red" } else { "Green" }
Write-Host (" Taxa de erro 5xx .........: {0}%   (SLO: < 0,5%)" -f $taxa5xx) -ForegroundColor $corDisp
Write-Host (" Disponibilidade ..........: {0}%   (SLO: >= 99,5%)" -f $disponibilidade) -ForegroundColor $corDisp
Write-Host "=================================================================" -ForegroundColor Cyan
