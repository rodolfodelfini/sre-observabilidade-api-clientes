# Sobe ou derruba a stack de observabilidade (Prometheus, Grafana e ELK) no Docker.
#
#   .\scripts\subir-observabilidade.ps1           sobe tudo
#   .\scripts\subir-observabilidade.ps1 -SemElk   sobe so Prometheus e Grafana (mais leve)
#   .\scripts\subir-observabilidade.ps1 -Parar    derruba a stack

param(
    [switch]$Parar,
    [switch]$SemElk
)

# o docker escreve progresso no stderr; com "Stop" o PowerShell 5.1 trataria isso como erro
$ErrorActionPreference = "Continue"

$pasta = Join-Path (Split-Path $PSScriptRoot -Parent) "observabilidade"
$servicos = if ($SemElk) { @("prometheus", "grafana") } else { @() }

Push-Location $pasta
try {
    if ($Parar) {
        docker compose down
    } else {
        docker compose up -d @servicos
        docker compose ps
        Write-Host ""
        Write-Host "Grafana:    http://localhost:3000  (admin / admin)"
        Write-Host "Prometheus: http://localhost:9090/targets"
    }
} finally {
    Pop-Location
}
