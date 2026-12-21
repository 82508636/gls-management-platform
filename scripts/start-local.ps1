[CmdletBinding()]
param(
    [switch]$SkipBuild,
    [switch]$LowMemory
)

$ErrorActionPreference = "Stop"
$repositoryRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$runtimeDirectory = Join-Path $repositoryRoot "work\runtime"
$composeArguments = @(
    "compose",
    "--file", (Join-Path $repositoryRoot "compose.yaml"),
    "--file", (Join-Path $repositoryRoot "compose.dev.yaml")
)
New-Item -ItemType Directory -Path $runtimeDirectory -Force | Out-Null
Set-Location -LiteralPath $repositoryRoot

function Import-LocalEnvironment {
    $envFile = Join-Path $repositoryRoot ".env"
    if (-not (Test-Path -LiteralPath $envFile)) {
        return
    }
    foreach ($line in Get-Content -LiteralPath $envFile) {
        $trimmed = ([string]$line).Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith("#")) {
            continue
        }
        $parts = $trimmed.Split("=", 2)
        if ($parts.Count -eq 2 -and -not [string]::IsNullOrWhiteSpace($parts[0])) {
            [Environment]::SetEnvironmentVariable($parts[0], $parts[1], "Process")
        }
    }
}

function Wait-Http([string]$Name, [string]$Url, [int]$TimeoutSeconds = 180) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    do {
        try {
            $response = Invoke-WebRequest -Uri $Url -TimeoutSec 3 -UseBasicParsing
            if ($response.StatusCode -ge 200 -and $response.StatusCode -lt 500) {
                Write-Host "$Name disponível: $Url" -ForegroundColor Green
                return
            }
        } catch {
            Start-Sleep -Seconds 2
        }
    } while ((Get-Date) -lt $deadline)
    throw "$Name não ficou disponível. Consulte os logs em $runtimeDirectory."
}

function Test-Http([string]$Url) {
    try {
        $null = Invoke-WebRequest -Uri $Url -TimeoutSec 2 -UseBasicParsing
        return $true
    } catch {
        return $false
    }
}

function Build-LocalServices {
    for ($attempt = 1; $attempt -le 2; $attempt++) {
        Write-Host "A construir os serviços (tentativa $attempt de 2)..." -ForegroundColor Cyan
        & docker @composeArguments build --with-dependencies api-gateway
        if ($LASTEXITCODE -eq 0) {
            return
        }
        if ($attempt -lt 2) {
            Write-Host "O build falhou, possivelmente por uma interrupção transitória de rede. A repetir com a cache Maven preservada..." -ForegroundColor Yellow
            Start-Sleep -Seconds 3
        }
    }
    throw "Não foi possível construir os microserviços após duas tentativas. Confirme a ligação do Docker a repo.maven.apache.org."
}

if (-not (Test-Path -LiteralPath (Join-Path $repositoryRoot ".env"))) {
    throw "O ficheiro .env não existe. Execute .\scripts\init-local-env.cmd antes do primeiro arranque."
}

Import-LocalEnvironment

if ($env:LTFT_SUPPLIER_CUTOVER_ACTIVE -eq 'true') {
    $composeArguments += @('--file',(Join-Path $repositoryRoot 'compose.supplier.dev.yaml'),
        '--file',(Join-Path $repositoryRoot 'compose.supplier-empty-cutover.dev.yaml'),
        '--profile','supplier-preparation')
} elseif (-not [string]::IsNullOrWhiteSpace($env:LTFT_SUPPLIER_CUTOVER_ACTIVE)) {
    throw 'Estado de corte de fornecedores inválido; arranque bloqueado.'
}

if ($LowMemory) {
    if ($env:LTFT_SUPPLIER_CUTOVER_ACTIVE -ne 'true') {
        throw 'O modo leve requer o corte de fornecedores confirmado; não ativa nem migra dados automaticamente.'
    }
    $composeArguments += @('--file', (Join-Path $repositoryRoot 'compose.low-memory.dev.yaml'))
    $env:COMPOSE_PARALLEL_LIMIT = '1'
    Write-Host 'Modo leve: arranque sequencial e limites de memória reduzidos.' -ForegroundColor Cyan
}

$previousErrorActionPreference = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& docker info *> $null
$dockerInfoExitCode = $LASTEXITCODE
$ErrorActionPreference = $previousErrorActionPreference
if ($dockerInfoExitCode -ne 0) {
    throw "O Docker Engine não está acessível. Execute este script no PowerShell do utilizador Windows com o Docker Desktop ativo."
}

if ($env:LTFT_SUPPLIER_CUTOVER_ACTIVE -ne 'true') {
    $previousErrorActionPreference=$ErrorActionPreference
    $ErrorActionPreference='Continue'
    & docker volume inspect gls-management-platform_supplier-postgres-data *> $null
    $supplierVolumeExists=($LASTEXITCODE -eq 0)
    $ErrorActionPreference=$previousErrorActionPreference
    if ($supplierVolumeExists) { throw 'Existe uma base de fornecedores; o arranque legado foi bloqueado. Verifique a configuração de corte.' }
}

if ([string]::IsNullOrWhiteSpace($env:COMPOSE_PARALLEL_LIMIT)) {
    $env:COMPOSE_PARALLEL_LIMIT = "2"
}
if (-not $SkipBuild) {
    Build-LocalServices
}

Write-Host "A iniciar Keycloak..." -ForegroundColor Cyan
& docker @composeArguments up --detach keycloak
if ($LASTEXITCODE -ne 0) {
    throw "Não foi possível iniciar o Keycloak."
}
$startupTimeout = if ($LowMemory) { 600 } else { 180 }
Wait-Http "Keycloak" "http://127.0.0.1:8180/realms/ltft/.well-known/openid-configuration" $startupTimeout

Write-Host "A iniciar microserviços e API Gateway..." -ForegroundColor Cyan
$waitOptions = if ($LowMemory) { @('--wait-timeout', '900') } else { @() }
& docker @composeArguments up --detach --wait @waitOptions api-gateway
if ($LASTEXITCODE -ne 0) {
    & docker @composeArguments ps --all
    throw "Não foi possível iniciar os microserviços e o API Gateway. Consulte '.\scripts\compose-dev.cmd logs'."
}
Wait-Http "API Gateway" "http://127.0.0.1:8090/readyz" $startupTimeout

if (-not (Test-Http "http://localhost:5173")) {
    $frontendDirectory = Join-Path $repositoryRoot "frontend"
    $npm = (Get-Command npm.cmd -ErrorAction Stop).Source
    if (-not (Test-Path -LiteralPath (Join-Path $frontendDirectory "node_modules"))) {
        Write-Host "A instalar dependências do frontend..." -ForegroundColor Cyan
        Push-Location -LiteralPath $frontendDirectory
        try {
            & $npm install
            $installExitCode = $LASTEXITCODE
        } finally {
            Pop-Location
        }
        if ($installExitCode -ne 0) {
            throw "A instalação das dependências do frontend falhou."
        }
    }

    Write-Host "A iniciar frontend..." -ForegroundColor Cyan
    $frontendProcess = Start-Process -FilePath $npm `
        -ArgumentList @("run", "dev") `
        -WorkingDirectory $frontendDirectory -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $runtimeDirectory "frontend.out.log") `
        -RedirectStandardError (Join-Path $runtimeDirectory "frontend.err.log")
    Set-Content -LiteralPath (Join-Path $runtimeDirectory "frontend.pid") -Value $frontendProcess.Id
}
Wait-Http "Frontend" "http://localhost:5173"

Write-Host "" 
Write-Host "LTFT Comand Center está operacional." -ForegroundColor Green
Write-Host "Frontend:  http://localhost:5173"
Write-Host "Gateway:   http://localhost:8090/readyz"
Write-Host "Keycloak:  http://localhost:8180/admin"
Write-Host "Logs:      $runtimeDirectory"
& docker @composeArguments ps
