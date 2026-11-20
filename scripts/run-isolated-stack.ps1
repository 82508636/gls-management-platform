[CmdletBinding()]
param([switch]$Execute)

$ErrorActionPreference = 'Stop'
$workspaceRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Set-Location -LiteralPath $workspaceRoot
$docker = (Get-Command docker -ErrorAction Stop).Source
$node = (Get-Command node -ErrorAction Stop).Source
$workProject = @('compose','-p','gls-management-platform','-f','compose.yaml','-f','compose.dev.yaml')
$testProject = @('compose','-p','gls-management-platform-test','-f','compose.yaml','-f','compose.test.yaml')
function Invoke-Docker([string[]]$Arguments) {
    & $docker @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Docker falhou (código $LASTEXITCODE)." }
}

$memoryBytes = (& $docker info --format '{{.MemTotal}}')
if ($LASTEXITCODE -ne 0 -or [long]$memoryBytes -lt 3758096384) { throw 'O Docker precisa de pelo menos 3,5 GiB de memória para esta bateria completa.' }
$testRunning = @(& $docker @testProject ps --status running --services | Where-Object { $_ })
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar os serviços de teste.' }
if ($testRunning.Count -gt 0) { throw 'Já existe um ambiente de teste em execução. Não será alterado por este comando.' }
$runningIds = @(& $docker ps --quiet | Where-Object { $_ })
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar os contentores em execução.' }
foreach ($containerId in $runningIds) {
    $labelsJson = & $docker inspect --format '{{json .Config.Labels}}' $containerId
    if ($LASTEXITCODE -ne 0) { throw 'Não foi possível identificar todos os contentores em execução.' }
    $labels = $labelsJson | ConvertFrom-Json
    if ($labels.'com.docker.compose.project' -ne 'gls-management-platform') { throw 'Existem outros contentores em execução. Para não os afetar, esta bateria não arrancará.' }
}
$workRunning = @(& $docker @workProject ps --status running --services | Where-Object { $_ })
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível verificar a aplicação de trabalho.' }
$workConfigured = @(& $docker @workProject config --services | Where-Object { $_ })
if ($LASTEXITCODE -ne 0) { throw 'Não foi possível identificar os serviços configurados da aplicação.' }
$dataServices = @('pickup-postgres','customer-postgres','workforce-postgres','identity-postgres','catalog-postgres','pricing-postgres','shipment-postgres','redis')
$toPause = @($workRunning | Where-Object { $_ -in $workConfigured -and $_ -notin $dataServices })
Write-Host 'A base de trabalho e os volumes serão preservados.'
Write-Host "Serviços de trabalho a pausar e repor: $($toPause -join ', ')"
Write-Host 'O ambiente de teste usa bases temporárias e será parado no fim.'
if (-not $Execute) { Write-Host 'Pré-verificação concluída. Para executar, use: .\scripts\run-isolated-stack.ps1 -Execute'; exit 0 }

$testStarted = $false
$paused = $false
$testExit = 1
$previousParallelLimit = $env:COMPOSE_PARALLEL_LIMIT
try {
    $env:COMPOSE_PARALLEL_LIMIT = '1'
    if ($toPause.Count -gt 0) {
        $paused = $true
        Invoke-Docker ($workProject + @('stop') + $toPause)
    }
    # Build serially after pausing application processes; do not start a duplicate production stack.
    Invoke-Docker ($testProject + @('build','api-gateway','identity-service','pickup-service','customer-service','workforce-service','catalog-service','pricing-service','shipment-service'))
    $testStarted = $true
    Invoke-Docker ($testProject + @('up','-d','--no-build','--wait','--wait-timeout','600','api-gateway'))
    & $node 'scripts/run-isolated-tests.mjs'
    $testExit = $LASTEXITCODE
} finally {
    if ($testStarted) {
        Write-Host 'A parar apenas os contentores de teste; as bases temporárias de teste serão descartadas.'
        & $docker @testProject stop
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Não foi possível parar todos os contentores de teste. Verifique o Docker antes de repetir.' }
    }
    if ($paused -and $toPause.Count -gt 0) {
        Write-Host 'A repor os serviços de trabalho que estavam ligados.'
        & $docker @workProject start @toPause
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Não foi possível repor todos os serviços. Verifique o Docker e o estado da aplicação.'; $testExit = 1 }
    }
    $env:COMPOSE_PARALLEL_LIMIT = $previousParallelLimit
}
exit $testExit
