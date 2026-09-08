[CmdletBinding()]
param(
    [switch]$SkipFrontendBuild
)

$ErrorActionPreference = "Stop"
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location -LiteralPath $repositoryRoot

function Import-LocalEnvironment {
    $envFile = Join-Path $repositoryRoot ".env"
    if (-not (Test-Path -LiteralPath $envFile)) { return }
    foreach ($line in Get-Content -LiteralPath $envFile) {
        $trimmed = ([string]$line).Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith("#")) { continue }
        $parts = $trimmed.Split("=", 2)
        if ($parts.Count -eq 2 -and -not [string]::IsNullOrWhiteSpace($parts[0])) {
            [Environment]::SetEnvironmentVariable($parts[0], $parts[1], "Process")
        }
    }
}

Import-LocalEnvironment

if ($SkipFrontendBuild) {
    Write-Host "[1/4] Build do frontend já validado; etapa ignorada" -ForegroundColor DarkGray
} else {
    Write-Host "[1/4] Build do frontend" -ForegroundColor Cyan
    Push-Location -LiteralPath (Join-Path $repositoryRoot "frontend")
    try { & npm.cmd run build } finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { throw "O build do frontend falhou." }
}

Write-Host "[2/4] Testes do API Gateway" -ForegroundColor Cyan
& (Join-Path $PSScriptRoot "mvn-docker.cmd") -pl services/api-gateway test
if ($LASTEXITCODE -ne 0) { throw "Os testes Maven do API Gateway falharam." }

Write-Host "[3/4] Reconstrução da aplicação" -ForegroundColor Cyan
& (Join-Path $PSScriptRoot "start-local.ps1")
if ($LASTEXITCODE -ne 0) { throw "A aplicação não arrancou com o novo gateway." }

if ([string]::IsNullOrWhiteSpace($env:KEYCLOAK_ADMIN) -or
    [string]::IsNullOrWhiteSpace($env:KEYCLOAK_ADMIN_PASSWORD)) {
    throw "Defina KEYCLOAK_ADMIN e KEYCLOAK_ADMIN_PASSWORD no ficheiro .env para executar o E2E."
}

Write-Host "[4/4] E2E de segurança e gateway" -ForegroundColor Cyan
& node scripts/security-e2e.mjs
if ($LASTEXITCODE -ne 0) { throw "O E2E P1 falhou." }

Write-Host "P1 validado com sucesso." -ForegroundColor Green
